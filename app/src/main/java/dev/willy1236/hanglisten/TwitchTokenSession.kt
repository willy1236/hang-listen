package dev.willy1236.hanglisten

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.io.IOException

/** The access/refresh pair is persisted together, and requests share one rotation per session. */
internal class TwitchTokenSession(
    private val scope: CoroutineScope,
    initial: Tokens,
    private val clock: () -> Long,
    private val rotate: suspend (String) -> Tokens?,
    private val persist: (Tokens) -> Unit,
    private val invalidated: () -> Unit,
) {
    class Tokens(val access: String, val refresh: String?, var expiresAt: Long?)
    class AuthRejected : IOException("Twitch 登入已失效")

    private var current: Tokens? = initial
    private var rotating: Deferred<Result<Tokens?>>? = null
    private var retryAt = 0L
    private var rotationDisabled = false

    suspend fun <T> authenticated(action: suspend (String) -> T): T? =
        withTokens { action(it.access) }

    suspend fun validate(check: suspend (String) -> Long): Long? = withTokens { tokens ->
        val expiresIn = check(tokens.access)
        if (current === tokens && expiresIn >= 0) {
            tokens.expiresAt = expiry(clock(), expiresIn)
        }
        delayUntilCheck(clock(), tokens.expiresAt)
    }

    fun close() {
        current = null
    }

    private suspend fun <T> withTokens(action: suspend (Tokens) -> T): T? {
        var tokens = current ?: return null
        if (!rotationDisabled && tokens.refresh != null &&
            tokens.expiresAt?.let { it <= clock() + REFRESH_LEAD_MS } == true
        ) {
            val previous = tokens
            tokens = try {
                // A refused exchange does not prove the current access token is unusable.
                replace(previous) ?: current ?: return null
            } catch (e: IOException) {
                // During a transient refresh failure, an unexpired token can still work.
                if (previous.expiresAt?.let { it > clock() } != true || current !== previous) throw e
                previous
            }
        }
        return try {
            action(tokens)
        } catch (_: AuthRejected) {
            val fresh = replace(tokens)
            if (fresh == null) {
                if (current === tokens) invalidate()
                return null
            }
            try {
                action(fresh)
            } catch (_: AuthRejected) {
                if (current === fresh) invalidate()
                null
            }
        }
    }

    private suspend fun replace(observed: Tokens): Tokens? {
        if (current !== observed) return current
        if (rotationDisabled) return null
        if (retryAt > clock()) throw IOException("Twitch token refresh cooling down")
        val exchange = rotating ?: scope.async(start = CoroutineStart.LAZY) {
            try {
                val fresh = observed.refresh?.let { rotate(it) }
                if (current !== observed) return@async Result.success(current)
                if (fresh == null) {
                    rotationDisabled = true
                } else {
                    try {
                        persist(fresh)
                    } catch (e: IOException) {
                        // The previous refresh token was consumed. Keep the new pair in
                        // memory so a storage error never triggers a second exchange.
                        current = fresh
                        throw e
                    }
                    current = fresh
                    retryAt = 0L
                }
                Result.success(fresh)
            } catch (e: IOException) {
                retryAt = clock() + RETRY_MS
                Result.failure(e)
            } finally {
                rotating = null
            }
        }.also { rotating = it }
        return exchange.await().getOrThrow()
    }

    private fun invalidate() {
        close()
        invalidated()
    }

    companion object {
        const val RETRY_MS = 30_000L
        private const val HOUR_MS = 3_600_000L
        private const val REFRESH_LEAD_MS = 20_000L

        fun nextValidationDelay(expiresIn: Long): Long = if (expiresIn <= 0 || expiresIn >= 3_620) {
            HOUR_MS
        } else {
            (expiresIn * 1_000 - REFRESH_LEAD_MS).coerceIn(5_000, HOUR_MS)
        }

        fun expiry(now: Long, expiresIn: Long): Long? =
            if (expiresIn <= 0) null else now + expiresIn.coerceAtMost(Int.MAX_VALUE.toLong()) * 1_000

        fun delayUntilCheck(now: Long, expiresAt: Long?): Long =
            nextValidationDelay(expiresAt?.let { ((it - now) / 1_000).coerceAtLeast(1) } ?: 0)
    }
}
