package com.example.online.webrtc

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.PeerConnection
import java.util.concurrent.TimeUnit

data class IceServerConfig(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
    val expiresAtMs: Long = Long.MAX_VALUE
)

/**
 * Provides STUN + dynamic short-lived TURN ICE server configurations for WebRTC calls
 * and P2P connections across mobile data (carrier NAT / CGNAT).
 *
 * Security design:
 * - Never embeds long-lived TURN usernames or passwords in APK source code.
 * - Fetches short-lived credentials from `BuildConfig.TURN_CREDENTIAL_ENDPOINT`
 *   (configured via AI Studio Secrets / `.env`), which should return JSON shaped as either:
 *     { "iceServers": [{ "urls": ["turn:..."], "username": "...", "credential": "..." }], "ttlSeconds": 3600 }
 *   or:
 *     { "urls": ["turn:..."], "username": "...", "credential": "...", "ttl": 3600 }
 * - Optional `BuildConfig.TURN_SERVER_URLS` comma-separated list is included only when paired
 *   with endpoint-issued credentials or custom STUN URLs.
 * - Falls back gracefully to STUN-only when no TURN credential endpoint is configured or reachable.
 */
class TurnCredentialProvider(
    private val credentialEndpoint: String = readBuildConfigField("TURN_CREDENTIAL_ENDPOINT"),
    private val extraServerUrls: String = readBuildConfigField("TURN_SERVER_URLS"),
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build(),
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        val DEFAULT_STUN_URLS = listOf(
            "stun:stun.l.google.com:19302",
            "stun:stun1.l.google.com:19302",
            "stun:stun2.l.google.com:19302"
        )
        private const val REFRESH_BUFFER_MS = 60_000L
        private const val DEFAULT_TTL_SECONDS = 3600L

        private fun readBuildConfigField(name: String): String = try {
            val field = BuildConfig::class.java.getField(name)
            (field.get(null) as? String)?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }

        /**
         * Parses a short-lived TURN credential JSON response into [IceServerConfig] items.
         * Supports standard WebRTC `iceServers` array or flat `{urls, username, credential, ttl}` object.
         */
        fun parseTurnResponse(jsonBody: String, nowMs: Long): List<IceServerConfig> {
            val root = JSONObject(jsonBody)
            val rootTtlSec = when {
                root.has("ttlSeconds") -> root.optLong("ttlSeconds", DEFAULT_TTL_SECONDS)
                root.has("ttl") -> root.optLong("ttl", DEFAULT_TTL_SECONDS)
                else -> DEFAULT_TTL_SECONDS
            }.coerceIn(60L, 24 * 3600L)
            val expiresAt = nowMs + (rootTtlSec * 1000L)

            val result = mutableListOf<IceServerConfig>()
            val iceArray: JSONArray? = root.optJSONArray("iceServers")
            if (iceArray != null) {
                for (i in 0 until iceArray.length()) {
                    val obj = iceArray.optJSONObject(i) ?: continue
                    val urls = extractUrls(obj)
                    if (urls.isEmpty()) continue
                    val username = obj.optString("username", "").ifBlank { null }
                    val credential = obj.optString("credential", "").ifBlank { null }
                    result.add(
                        IceServerConfig(
                            urls = urls,
                            username = username,
                            credential = credential,
                            expiresAtMs = expiresAt
                        )
                    )
                }
            } else {
                val urls = extractUrls(root)
                if (urls.isNotEmpty()) {
                    val username = root.optString("username", "").ifBlank { null }
                    val credential = root.optString("credential", "").ifBlank { null }
                    result.add(
                        IceServerConfig(
                            urls = urls,
                            username = username,
                            credential = credential,
                            expiresAtMs = expiresAt
                        )
                    )
                }
            }
            return result
        }

        private fun extractUrls(obj: JSONObject): List<String> {
            val list = mutableListOf<String>()
            val array = obj.optJSONArray("urls")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val u = array.optString(i, "").trim()
                    if (u.startsWith("turn:") || u.startsWith("turns:") || u.startsWith("stun:")) {
                        list.add(u)
                    }
                }
            } else {
                val single = obj.optString("urls", obj.optString("url", "")).trim()
                if (single.startsWith("turn:") || single.startsWith("turns:") || single.startsWith("stun:")) {
                    list.add(single)
                }
            }
            return list
        }
    }

    private val cacheMutex = Mutex()
    private var cachedTurnServers: List<IceServerConfig> = emptyList()
    private var cacheExpiresAtMs: Long = 0L

    fun isTurnEndpointConfigured(): Boolean =
        credentialEndpoint.startsWith("https://") ||
            (BuildConfig.DEBUG && credentialEndpoint.startsWith("http://"))

    suspend fun getIceServerConfigs(authBearerToken: String? = null): List<IceServerConfig> {
        val baseStun = DEFAULT_STUN_URLS.map { IceServerConfig(urls = listOf(it)) }
        val extraStun = extraServerUrls
            .split(",")
            .map { it.trim() }
            .filter { it.startsWith("stun:") }
            .map { IceServerConfig(urls = listOf(it)) }

        val dynamicTurn = fetchTurnIfConfigured(authBearerToken)
        return baseStun + extraStun + dynamicTurn
    }

    suspend fun getWebRtcIceServers(authBearerToken: String? = null): List<PeerConnection.IceServer> {
        return getIceServerConfigs(authBearerToken).mapNotNull { cfg ->
            if (cfg.urls.isEmpty()) return@mapNotNull null
            val builder = PeerConnection.IceServer.builder(cfg.urls)
            if (!cfg.username.isNullOrBlank()) {
                builder.setUsername(cfg.username)
            }
            if (!cfg.credential.isNullOrBlank()) {
                builder.setPassword(cfg.credential)
            }
            builder.createIceServer()
        }
    }

    private suspend fun fetchTurnIfConfigured(authBearerToken: String?): List<IceServerConfig> {
        if (!isTurnEndpointConfigured()) return emptyList()
        val now = clockMs()
        return cacheMutex.withLock {
            if (cachedTurnServers.isNotEmpty() && now + REFRESH_BUFFER_MS < cacheExpiresAtMs) {
                return@withLock cachedTurnServers
            }
            val fetched = withContext(Dispatchers.IO) {
                runCatching {
                    val reqBuilder = Request.Builder()
                        .url(credentialEndpoint)
                        .get()
                    if (!authBearerToken.isNullOrBlank()) {
                        reqBuilder.header("Authorization", "Bearer $authBearerToken")
                    }
                    httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList()
                        val body = resp.body?.string().orEmpty()
                        if (body.isBlank()) return@use emptyList()
                        parseTurnResponse(body, now)
                    }
                }.getOrDefault(emptyList())
            }
            if (fetched.isNotEmpty()) {
                cachedTurnServers = fetched
                cacheExpiresAtMs = fetched.minOf { it.expiresAtMs }
            }
            fetched
        }
    }
}
