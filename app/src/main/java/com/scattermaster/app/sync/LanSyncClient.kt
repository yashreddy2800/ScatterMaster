package com.scattermaster.app.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Zero-OAuth optional Wi-Fi / LAN Peer Auto-Sync client for syncing encrypted/local
 * `SyncEnvelope` snapshots directly with a companion peer on the same Wi-Fi network.
 */
object LanSyncClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun syncWithPeer(
        peerEndpoint: String,
        localEnvelope: SyncEnvelope,
    ): Result<SyncEnvelope> = withContext(Dispatchers.IO) {
        runCatching {
            val base = peerEndpoint.trim().trimEnd('/')
            require(base.startsWith("http://") || base.startsWith("https://")) {
                "Enter full LAN URL e.g. http://192.168.1.42:8765"
            }
            val payload = json.encodeToString(localEnvelope)
            val req = Request.Builder()
                .url("$base/sync")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            val remote = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("LAN Peer HTTP ${resp.code}")
                json.decodeFromString<SyncEnvelope>(resp.body.string())
            }
            ScatterSyncEngine.merge(localEnvelope, remote, deviceName = "Android")
        }
    }
}
