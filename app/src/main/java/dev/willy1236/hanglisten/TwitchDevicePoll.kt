package dev.willy1236.hanglisten

internal class TwitchDevicePoll(intervalSeconds: Long, private val expiresAt: Long) {
    enum class Outcome { WAIT, DENIED, EXPIRED, FAILED }

    private var intervalMs = intervalSeconds.coerceIn(1, 60) * 1_000

    fun waitBeforeRequest(now: Long): Long? = intervalMs.takeIf { it < expiresAt - now }

    fun onNetworkFailure() {
        intervalMs = (intervalMs * 2).coerceAtMost(60_000)
    }

    fun onResponse(code: Int, message: String): Outcome {
        if (code == 429 || code >= 500 || message == "slow_down") {
            intervalMs = (intervalMs + 5_000).coerceAtMost(60_000)
            return Outcome.WAIT
        }
        return when (message) {
            "authorization_pending" -> Outcome.WAIT
            "access_denied", "authorization_declined" -> Outcome.DENIED
            "expired_token", "invalid device code", "invalid_device_code" -> Outcome.EXPIRED
            else -> Outcome.FAILED
        }
    }
}
