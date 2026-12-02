package com.scattermaster.app.ai

import com.scattermaster.app.data.model.DetectedApiProvider

data class KeyFailoverResult<T>(
    val value: T,
    val usedKeyIndex: Int,
    val provider: DetectedApiProvider,
)

/**
 * Rotates through a list of user-configured API keys (Primary #1 -> Backup #2 -> Backup #3 ...)
 * whenever a key fails due to HTTP 401/403, 429 rate-limit/quota exhaustion, timeout, or transient error.
 */
object ApiKeyFailoverExecutor {

    suspend fun <T> execute(
        keys: List<String>,
        verifiedPrimaryProvider: DetectedApiProvider = DetectedApiProvider.UNKNOWN,
        detectProvider: (String) -> DetectedApiProvider = DetectedApiProvider::detectForAi,
        block: suspend (key: String, provider: DetectedApiProvider, index: Int) -> T,
    ): Result<KeyFailoverResult<T>> {
        val cleanKeys = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanKeys.isEmpty()) {
            return Result.failure(IllegalStateException("No API keys configured"))
        }

        var lastError: Throwable? = null
        cleanKeys.forEachIndexed { idx, key ->
            val detected = detectProvider(key).let { guessed ->
                if (guessed != DetectedApiProvider.UNKNOWN) guessed
                else if (idx == 0 && verifiedPrimaryProvider != DetectedApiProvider.UNKNOWN) verifiedPrimaryProvider
                else DetectedApiProvider.GROQ
            }
            val attempt = runCatching {
                block(key, detected, idx)
            }
            if (attempt.isSuccess) {
                return Result.success(
                    KeyFailoverResult(
                        value = attempt.getOrThrow(),
                        usedKeyIndex = idx,
                        provider = detected,
                    ),
                )
            }
            lastError = attempt.exceptionOrNull()
        }
        return Result.failure(lastError ?: IllegalStateException("All configured API keys failed"))
    }
}
