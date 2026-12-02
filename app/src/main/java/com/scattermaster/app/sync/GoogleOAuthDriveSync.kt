package com.scattermaster.app.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.scattermaster.app.data.prefs.AppSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

object GoogleOAuthState {
    @Volatile
    var pendingVerifier: String? = null
    @Volatile
    var pendingClientId: String? = null
}

class GoogleOAuthDriveSync(
    private val context: Context,
    private val settingsStore: AppSettingsStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    @Serializable
    private data class TokenResponse(
        val access_token: String = "",
        val refresh_token: String? = null,
        val expires_in: Long = 3600L,
    )

    @Serializable
    private data class UserInfoResponse(
        val email: String = "",
        val name: String = "",
    )

    @Serializable
    private data class DriveFileList(
        val files: List<DriveFileItem> = emptyList(),
    )

    @Serializable
    private data class DriveFileItem(
        val id: String = "",
        val name: String = "",
    )

    fun launchOAuthSignIn(clientId: String): Result<Unit> = runCatching {
        val cleanClientId = clientId.trim()
        require(cleanClientId.isNotEmpty()) { "Enter your Google OAuth Android Client ID first." }

        val verifier = generateCodeVerifier()
        val challenge = generateCodeChallenge(verifier)
        GoogleOAuthState.pendingVerifier = verifier
        GoogleOAuthState.pendingClientId = cleanClientId

        val authUri = Uri.Builder()
            .scheme("https")
            .authority("accounts.google.com")
            .path("/o/oauth2/v2/auth")
            .appendQueryParameter("client_id", cleanClientId)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", OAUTH_SCOPES)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .build()

        val intent = Intent(Intent.ACTION_VIEW, authUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    suspend fun completeNativeAuth(accessToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanToken = accessToken.trim()
            require(cleanToken.isNotEmpty()) { "Google authorization returned an empty access token." }

            val userReq = Request.Builder()
                .url("https://www.googleapis.com/oauth2/v3/userinfo")
                .header("Authorization", "Bearer $cleanToken")
                .build()
            val userInfo = client.newCall(userReq).execute().use { resp ->
                if (!resp.isSuccessful) UserInfoResponse()
                else json.decodeFromString<UserInfoResponse>(resp.body.string())
            }

            val expiryMs = System.currentTimeMillis() + 50L * 60L * 1000L
            settingsStore.update { s ->
                s.copy(
                    googleAccountEmail = userInfo.email.ifBlank { s.googleAccountEmail },
                    googleAccountName = userInfo.name.ifBlank { s.googleAccountName },
                    googleAccessToken = cleanToken,
                    googleRefreshToken = PLAY_SERVICES_NATIVE,
                    googleAccessTokenExpiryMs = expiryMs,
                    lastSyncStatus = "Connected as ${userInfo.email.ifBlank { "Google Account" }}",
                )
            }
            userInfo.email.ifBlank { "Connected" }
        }
    }

    suspend fun handleAuthRedirect(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val error = uri.getQueryParameter("error")
            if (!error.isNullOrBlank()) {
                error("Google sign-in cancelled or failed: $error")
            }
            val code = uri.getQueryParameter("code") ?: error("No OAuth authorization code returned")
            val verifier = GoogleOAuthState.pendingVerifier ?: error("Missing PKCE verifier; please start sign-in again")
            val clientId = GoogleOAuthState.pendingClientId
                ?: settingsStore.settings.value.googleClientId.trim()

            val form = FormBody.Builder()
                .add("code", code)
                .add("client_id", clientId)
                .add("redirect_uri", REDIRECT_URI)
                .add("grant_type", "authorization_code")
                .add("code_verifier", verifier)
                .build()

            val req = Request.Builder()
                .url("https://oauth2.googleapis.com/token")
                .post(form)
                .build()

            val tokenRes = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Token exchange failed (${resp.code})")
                json.decodeFromString<TokenResponse>(resp.body.string())
            }

            val userReq = Request.Builder()
                .url("https://www.googleapis.com/oauth2/v3/userinfo")
                .header("Authorization", "Bearer ${tokenRes.access_token}")
                .build()

            val userInfo = client.newCall(userReq).execute().use { resp ->
                if (!resp.isSuccessful) UserInfoResponse()
                else json.decodeFromString<UserInfoResponse>(resp.body.string())
            }

            val expiryMs = System.currentTimeMillis() + (tokenRes.expires_in - 60L).coerceAtLeast(60L) * 1000L
            settingsStore.update { s ->
                s.copy(
                    googleClientId = clientId,
                    googleAccountEmail = userInfo.email.ifBlank { s.googleAccountEmail },
                    googleAccountName = userInfo.name.ifBlank { s.googleAccountName },
                    googleAccessToken = tokenRes.access_token,
                    googleRefreshToken = tokenRes.refresh_token ?: s.googleRefreshToken,
                    googleAccessTokenExpiryMs = expiryMs,
                    lastSyncStatus = "Connected as ${userInfo.email.ifBlank { "Google Account" }}",
                )
            }
            GoogleOAuthState.pendingVerifier = null
            userInfo.email.ifBlank { "Connected" }
        }
    }

    suspend fun syncEnvelope(localEnvelope: SyncEnvelope): Result<SyncEnvelope> = withContext(Dispatchers.IO) {
        runCatching {
            val accessToken = ensureValidAccessToken()
            val existingFileId = findSyncFileId(accessToken)
            val remoteEnvelope = if (existingFileId != null) {
                downloadEnvelope(accessToken, existingFileId)
            } else {
                null
            }

            val merged = if (remoteEnvelope != null) {
                ScatterSyncEngine.merge(localEnvelope, remoteEnvelope, deviceName = "Android")
            } else {
                localEnvelope.copy(syncedAtEpochMs = System.currentTimeMillis())
            }

            uploadEnvelope(accessToken, existingFileId, merged)

            val now = System.currentTimeMillis()
            settingsStore.update {
                it.copy(
                    lastCloudSyncEpochMs = now,
                    lastSyncStatus = "Synced ${merged.entries.size} thoughts with Google Drive",
                )
            }
            merged
        }.onFailure { err ->
            settingsStore.update {
                it.copy(lastSyncStatus = "Sync error: ${err.message ?: "unknown"}")
            }
        }
    }

    fun signOut() {
        settingsStore.update {
            it.copy(
                googleAccountEmail = "",
                googleAccountName = "",
                googleRefreshToken = "",
                googleAccessToken = "",
                googleAccessTokenExpiryMs = 0L,
                lastSyncStatus = "Signed out",
            )
        }
    }

    private suspend fun ensureValidAccessToken(): String {
        val settings = settingsStore.settings.value
        val now = System.currentTimeMillis()
        if (settings.googleAccessToken.isNotBlank() && now < settings.googleAccessTokenExpiryMs) {
            return settings.googleAccessToken
        }
        val refreshToken = settings.googleRefreshToken
        if (refreshToken == PLAY_SERVICES_NATIVE) {
            val authRes = Identity.getAuthorizationClient(context)
                .authorize(nativeAuthorizationRequest())
                .await()
            if (authRes.hasResolution()) {
                error("Google Drive permission expired — tap Continue with Google once to re-authorize.")
            }
            val freshToken = authRes.accessToken?.trim().orEmpty()
            require(freshToken.isNotEmpty()) { "Google returned empty access token" }
            val expiryMs = now + 50L * 60L * 1000L
            settingsStore.update {
                it.copy(
                    googleAccessToken = freshToken,
                    googleAccessTokenExpiryMs = expiryMs,
                )
            }
            return freshToken
        }

        val clientId = settings.googleClientId.trim()
        require(refreshToken.isNotBlank() && clientId.isNotBlank()) {
            "Connect your Google account first"
        }

        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("refresh_token", refreshToken)
            .add("grant_type", "refresh_token")
            .build()

        val req = Request.Builder()
            .url("https://oauth2.googleapis.com/token")
            .post(form)
            .build()

        val tokenRes = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Refresh token failed (${resp.code})")
            json.decodeFromString<TokenResponse>(resp.body.string())
        }
        val expiryMs = now + (tokenRes.expires_in - 60L).coerceAtLeast(60L) * 1000L
        settingsStore.update {
            it.copy(
                googleAccessToken = tokenRes.access_token,
                googleAccessTokenExpiryMs = expiryMs,
            )
        }
        return tokenRes.access_token
    }

    private fun findSyncFileId(accessToken: String): String? {
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=name%3D%27$SYNC_FILE_NAME%27&fields=files(id,name)")
            .header("Authorization", "Bearer $accessToken")
            .build()

        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Drive query failed (${resp.code})")
            val list = json.decodeFromString<DriveFileList>(resp.body.string())
            list.files.firstOrNull()?.id
        }
    }

    private fun downloadEnvelope(accessToken: String, fileId: String): SyncEnvelope? {
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .build()

        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            runCatching { json.decodeFromString<SyncEnvelope>(resp.body.string()) }.getOrNull()
        }
    }

    private fun uploadEnvelope(accessToken: String, existingFileId: String?, envelope: SyncEnvelope) {
        val contentJson = json.encodeToString(envelope)
        if (existingFileId != null) {
            val req = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files/$existingFileId?uploadType=media")
                .header("Authorization", "Bearer $accessToken")
                .patch(contentJson.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Drive update failed (${resp.code})")
            }
        } else {
            val metadata = """{"name":"$SYNC_FILE_NAME","parents":["appDataFolder"]}"""
            val multipart = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .addPart(contentJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            val req = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
                .header("Authorization", "Bearer $accessToken")
                .post(multipart)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Drive create failed (${resp.code})")
            }
        }
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    companion object {
        const val PLAY_SERVICES_NATIVE = "PLAY_SERVICES_NATIVE"
        const val REDIRECT_URI = "com.scattermaster.app://oauth2redirect"
        private const val OAUTH_SCOPES =
            "https://www.googleapis.com/auth/drive.appdata openid email profile"
        private const val SYNC_FILE_NAME = "scattermaster_sync_v1.json"

        fun nativeAuthorizationRequest(): AuthorizationRequest =
            AuthorizationRequest.Builder()
                .setRequestedScopes(
                    listOf(
                        Scope("https://www.googleapis.com/auth/drive.appdata"),
                        Scope("https://www.googleapis.com/auth/userinfo.email"),
                        Scope("https://www.googleapis.com/auth/userinfo.profile"),
                    ),
                )
                .build()
    }
}
