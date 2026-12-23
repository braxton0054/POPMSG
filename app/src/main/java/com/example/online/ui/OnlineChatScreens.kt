package com.example.online.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.online.data.PeerConnectionStatus
import com.example.ui.state.OnlineHubEvents
import com.example.ui.state.OnlineHubUiState
import com.example.ui.state.OnlinePrivateChatEvents
import com.example.ui.state.OnlinePrivateChatUiState
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

@Composable
fun OnlineChatRoot(
    viewModel: OnlineChatViewModel,
    bottomPadding: Dp,
    showExpandedSplit: Boolean = false,
    renderDialogs: Boolean = true
) {
    val context = LocalContext.current
    val credentialManager = remember { CredentialManager.create(context) }
    val session by viewModel.session.collectAsStateWithLifecycle()
    val hubSection by viewModel.hubSection.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val isUpdatingPhone by viewModel.isUpdatingPhone.collectAsStateWithLifecycle()
    val activeConversation by viewModel.activeConversation.collectAsStateWithLifecycle()
    val activeMessages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val activeTransfers by viewModel.activeTransfers.collectAsStateWithLifecycle()
    val peerStatuses by viewModel.peerStatuses.collectAsStateWithLifecycle()
    val signalingConnected by viewModel.signalingConnected.collectAsStateWithLifecycle()
    val isNetworkOnline by viewModel.isNetworkOnline.collectAsStateWithLifecycle()
    val networkTypeLabel by viewModel.networkTypeLabel.collectAsStateWithLifecycle()
    val isBackgroundOnlineEnabled by viewModel.isBackgroundOnlineEnabled.collectAsStateWithLifecycle()
    val isCallNotificationsEnabled by viewModel.isCallNotificationsEnabled.collectAsStateWithLifecycle()
    val callLogs by viewModel.callLogs.collectAsStateWithLifecycle()
    val unseenMissedCallCount by viewModel.unseenMissedCallCount.collectAsStateWithLifecycle()

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
            if (auth.currentUser != null) {
                viewModel.onGoogleSignInCompleted()
            }
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val currentSession = session
    if (currentUser == null || currentSession == null) {
        OnlineAuthScreen(
            isSyncingProfile = currentUser != null && currentSession == null,
            bottomPadding = bottomPadding,
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
                viewModel.onGoogleSignInCompleted()
            }
        )
    } else {
        key(currentSession.userId) {
            val conv = activeConversation
            if (conv != null && !showExpandedSplit) {
                val isVerified = contacts.firstOrNull { it.userId == conv.peerUserId }?.keyVerified == true
                OnlinePrivateChatScreen(
                    state = OnlinePrivateChatUiState(
                        conversation = conv,
                        messages = activeMessages,
                        activeTransfers = activeTransfers,
                        peerStatus = peerStatuses[conv.peerUserId] ?: PeerConnectionStatus.OFFLINE,
                        isKeyVerified = isVerified,
                        showBackButton = true
                    ),
                    events = OnlinePrivateChatEvents(
                        onBack = { viewModel.closeConversation() },
                        onConnectP2P = { viewModel.connectDirectP2P(conv) },
                        onOpenManualPairing = { viewModel.openManualPairing(conv) },
                        onOpenKeyVerification = { viewModel.openKeyVerification(conv) },
                        onDeleteConversation = { viewModel.deleteConversation(conv.peerUserId) },
                        onSendText = { text, replyId, replyPreview ->
                            viewModel.sendTextMessage(text, replyId, replyPreview)
                        },
                        onSendVoiceNote = { file, dur -> viewModel.sendVoiceNote(file, dur) },
                        onSetDisappearTimer = { secs -> viewModel.setDisappearTimer(secs) },
                        onDeleteMessage = { msg -> viewModel.deleteOnlineMessage(msg) },
                        onSendFile = { viewModel.sendFile(it) },
                        onRetryMessage = { viewModel.retryMessage(it) },
                        onCancelTransfer = { fid, mid -> viewModel.cancelTransfer(fid, mid) },
                        onStartCall = {
                            viewModel.startOnlineCall(
                                peerUserId = conv.peerUserId,
                                displayName = conv.peerDisplayName,
                                phoneNumber = conv.peerUsername
                            )
                        }
                    )
                )
            } else {
                OnlineHubScreen(
                    state = OnlineHubUiState(
                        session = currentSession,
                        section = hubSection,
                        conversations = conversations,
                        contacts = contacts,
                        callLogs = callLogs,
                        unseenMissedCallCount = unseenMissedCallCount,
                        peerStatuses = peerStatuses,
                        searchQuery = searchQuery,
                        searchResults = searchResults,
                        isSearching = isSearching,
                        isUpdatingPhone = isUpdatingPhone,
                        isSignalingConfigured = viewModel.isSignalingConfigured,
                        signalingConnected = signalingConnected,
                        isNetworkOnline = isNetworkOnline,
                        networkTypeLabel = networkTypeLabel,
                        isBackgroundOnlineEnabled = isBackgroundOnlineEnabled,
                        isCallNotificationsEnabled = isCallNotificationsEnabled
                    ),
                    events = OnlineHubEvents(
                        onSelectSection = { viewModel.selectHubSection(it) },
                        onSearchQueryChange = { viewModel.updateSearchQuery(it) },
                        onSearchSubmit = { viewModel.runUserSearch() },
                        onUpdatePhoneUsername = { viewModel.updatePhoneUsername(it) },
                        onAddContact = { viewModel.addContact(it) },
                        onRemoveContact = { viewModel.removeContact(it) },
                        onRefreshPresence = { viewModel.refreshPresence() },
                        onStartChatUser = { viewModel.startChatWithUser(it) },
                        onStartChatContact = { viewModel.startChatWithContact(it) },
                        onOpenConversation = { viewModel.openConversation(it) },
                        onDeleteConversation = { viewModel.deleteConversation(it) },
                        onCallBack = { uid, name, phone -> viewModel.startOnlineCall(uid, name, phone) },
                        onDeleteCallLog = { viewModel.deleteCallLog(it) },
                        onClearCallLogs = { viewModel.clearCallLogs() },
                        onToggleBackgroundOnline = { viewModel.setBackgroundOnlineEnabled(it) },
                        onToggleCallNotifications = { viewModel.setCallNotificationsEnabled(it) },
                        onLogout = { viewModel.logout(credentialManager) }
                    ),
                    bottomPadding = bottomPadding
                )
            }
        }
    }

    if (renderDialogs) {
        OnlineDialogsHost(viewModel = viewModel)
    }
}

@Composable
fun OnlineDialogsHost(viewModel: OnlineChatViewModel) {
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val manualPairing by viewModel.manualPairing.collectAsStateWithLifecycle()
    val verifyKeyConv by viewModel.showVerifyKeyFor.collectAsStateWithLifecycle()

    manualPairing?.let { pairing ->
        ManualPairingDialog(
            state = pairing,
            onGenerateOffer = { viewModel.generateManualOffer() },
            onAcceptOffer = { viewModel.acceptManualOffer(it) },
            onApplyAnswer = { viewModel.applyManualAnswer(it) },
            onDismiss = { viewModel.dismissManualPairing() }
        )
    }

    verifyKeyConv?.let { target ->
        val isVerified = contacts.firstOrNull { it.userId == target.peerUserId }?.keyVerified == true
        KeyVerificationDialog(
            conversation = target,
            safetyNumber = viewModel.safetyNumberFor(target),
            isVerified = isVerified,
            onSetVerified = { viewModel.setContactKeyVerified(target.peerUserId, it) },
            onDismiss = { viewModel.dismissKeyVerification() }
        )
    }
}

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder().addCredentialOption(googleIdOption).build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context")
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(signInOption).build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Sign in failed")
        }
    }
}

@Composable
private fun OnlineAuthScreen(
    isSyncingProfile: Boolean,
    bottomPadding: Dp,
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val popColors = PopThemeTokens.colors
    val credentialManager = remember { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(isSyncingProfile) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
                isLoading = false
                onAuthSuccess()
            },
            onUnauthenticated = { isLoading = isSyncingProfile },
            scope = scope
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.lg)
            .padding(bottom = bottomPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(PopRadius.card))
                .background(popColors.accentContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Public,
                contentDescription = stringResource(R.string.mode_online),
                tint = popColors.onAccentContainer,
                modifier = Modifier.size(32.dp)
            )
        }

        Spacer(Modifier.height(PopSpacing.md))
        Text(
            text = stringResource(R.string.online_auth_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(PopSpacing.sm))
        Text(
            text = stringResource(R.string.online_auth_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = popColors.textMuted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(PopSpacing.xl))

        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
        ) {
            Column(
                modifier = Modifier.padding(PopSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.md),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (isSyncingProfile) {
                        stringResource(R.string.online_auth_syncing)
                    } else {
                        stringResource(R.string.online_auth_prompt)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                }
                Button(
                    onClick = {
                        isLoading = true
                        errorMessage = null
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onAuthSuccess = {
                                isLoading = false
                                onAuthSuccess()
                            },
                            onAuthError = { msg ->
                                isLoading = false
                                errorMessage = msg
                            },
                            scope = scope,
                            onAuthCancelled = { isLoading = false }
                        )
                    },
                    enabled = !isLoading && !isSyncingProfile,
                    shape = RoundedCornerShape(PopRadius.field),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("google_sign_in_button")
                ) {
                    if (isLoading || isSyncingProfile) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(stringResource(R.string.settings_online_sign_in))
                    }
                }
            }
        }
    }
}
