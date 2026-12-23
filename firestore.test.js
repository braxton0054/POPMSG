const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "aliceUid123456";
const BOB_UID = "bobUid654321";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfilePayload(uid, username, handleKey, createdAt, updatedAt) {
  return {
    userId: uid,
    username,
    handleKey,
    displayName: "Test User",
    bio: "",
    publicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestkey",
    publicKeyFingerprint: "AB12:CD34:EF56",
    avatarGradientStart: 4294917518,
    avatarGradientEnd: 4286263295,
    isOnline: true,
    lastSeenAt: Date.now(),
    createdAt,
    updatedAt,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write users, profiles, directory, or signals", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("profiles").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("directory").doc("15551234567").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("signals").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, "+15551234567", "5551234567", now, now))
  );
});

test("Owner can create, read, and partially update own /users/{uid} and /profiles/{uid}; cross-user /users read/write denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const payload = validProfilePayload(ALICE_UID, "+15551234567", "5551234567", created, created);

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(payload));
  await assertSucceeds(aliceDb.collection("profiles").doc(ALICE_UID).set(payload));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Cross-user read on private /users/{uid} fails, while exact /profiles/{uid} get succeeds
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(bobDb.collection("profiles").doc(ALICE_UID).get());
  // Unfiltered list on /profiles fails
  await assertFails(bobDb.collection("profiles").get());
  // Filtered own list on /profiles succeeds
  await assertSucceeds(aliceDb.collection("profiles").where("userId", "==", ALICE_UID).get());

  // Partial update on mutable fields succeeds while preserving createdAt
  const updated = new Date(Date.now() - 1000);
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      username: "+15557654321",
      handleKey: "5557654321",
      isOnline: true,
      lastSeenAt: Date.now(),
      updatedAt: updated,
    })
  );
  await assertSucceeds(
    aliceDb.collection("profiles").doc(ALICE_UID).update({
      username: "+15557654321",
      handleKey: "5557654321",
      isOnline: true,
      lastSeenAt: Date.now(),
      updatedAt: updated,
    })
  );

  // Reject immutable createdAt mutation, future timestamps, and cross-user updates
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: updated,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc("alice_future").set(
      validProfilePayload(ALICE_UID, "alice", "alice", new Date(Date.now() + 60000), updated)
    )
  );
  await assertFails(
    bobDb.collection("profiles").doc(ALICE_UID).update({ isOnline: false, updatedAt: updated })
  );
});

test("Directory supports exact-match get, blocks enumeration, and prevents hijacking", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const entry = validProfilePayload(ALICE_UID, "+15551234567", "5551234567", created, created);

  await assertSucceeds(aliceDb.collection("directory").doc("5551234567").set(entry));

  // Signed-in peer can perform exact-match lookup
  await assertSucceeds(bobDb.collection("directory").doc("5551234567").get());
  // Enumeration / list is strictly forbidden
  await assertFails(bobDb.collection("directory").get());
  // Mismatched handleKey != doc ID fails
  await assertFails(aliceDb.collection("directory").doc("wrong_key").set(entry));
  // Hijacking existing phone number by another user fails
  await assertFails(
    bobDb.collection("directory").doc("5551234567").set(
      validProfilePayload(BOB_UID, "+15551234567", "5551234567", created, created)
    )
  );
  await assertFails(bobDb.collection("directory").doc("5551234567").delete());
  // Owner can delete their old handle when changing numbers
  await assertSucceeds(aliceDb.collection("directory").doc("5551234567").delete());
});

test("WebRTC signals subcollection enforces sender UID, recipient existence, no updates, and recipient-only reads/deletes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  // Seed Bob's /users/{bobUid} document first (required by exists(...) rule on signals)
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).set(
      validProfilePayload(BOB_UID, "+15550009999", "5550009999", now, now)
    )
  );

  const signalRef = bobDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_offer_1");
  // Sender Alice sends offer to Bob
  await assertSucceeds(
    aliceDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_offer_1").set({
      fromUserId: ALICE_UID,
      type: "offer",
      sdp: "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n",
      fromPublicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestkey",
      createdAt: now,
    })
  );

  // Spoofed sender UID fails
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_spoof").set({
      fromUserId: BOB_UID,
      type: "offer",
      sdp: "v=0",
      createdAt: now,
    })
  );

  // Unknown recipient UID without /users/{uid} doc fails
  await assertFails(
    aliceDb.collection("users").doc("nonexistentUid").collection("signals").doc("sig_2").set({
      fromUserId: ALICE_UID,
      type: "ice",
      sdpMid: "0",
      sdpMLineIndex: 0,
      candidate: "candidate:1 1 UDP 2122252543 192.0.2.1 54400 typ host",
      createdAt: now,
    })
  );

  // Alice cannot read or update signals inside Bob's inbox
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("signals").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_offer_1").update({ type: "answer" })
  );

  // Bob can list, read, and delete consumed signals from his own inbox
  await assertSucceeds(bobDb.collection("users").doc(BOB_UID).collection("signals").get());
  await assertSucceeds(signalRef.delete());
});

test("Online Voice Call signaling allows call_offer/call_answer/call_ice/call_end/call_decline with phone metadata and enforces caps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).set(
      validProfilePayload(BOB_UID, "+15550009999", "5550009999", now, now)
    )
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(
      validProfilePayload(ALICE_UID, "+15551234567", "5551234567", now, now)
    )
  );

  // Alice places an Online Call to Bob including her real phone number
  await assertSucceeds(
    aliceDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_call_1").set({
      fromUserId: ALICE_UID,
      type: "call_offer",
      callId: "call_abc123",
      sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n",
      fromPublicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestkey",
      fromPhoneNumber: "+15551234567",
      fromDisplayName: "Alice",
      createdAt: now,
    })
  );

  // Bob responds with call_answer and call_end
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID).collection("signals").doc("sig_call_ans_1").set({
      fromUserId: BOB_UID,
      type: "call_answer",
      callId: "call_abc123",
      sdp: "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n",
      createdAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_call_rec_start").set({
      fromUserId: ALICE_UID,
      type: "call_rec_start",
      callId: "call_abc123",
      createdAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_call_rec_stop").set({
      fromUserId: ALICE_UID,
      type: "call_rec_stop",
      callId: "call_abc123",
      createdAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_call_end_1").set({
      fromUserId: ALICE_UID,
      type: "call_end",
      callId: "call_abc123",
      createdAt: now,
    })
  );

  // Reject invalid signal types or oversized phone numbers
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_bad_type").set({
      fromUserId: ALICE_UID,
      type: "unknown_call_type",
      createdAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("signals").doc("sig_bad_phone").set({
      fromUserId: ALICE_UID,
      type: "call_offer",
      callId: "call_abc123",
      fromPhoneNumber: "1".repeat(65),
      createdAt: now,
    })
  );
});

