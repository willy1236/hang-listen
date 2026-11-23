package dev.willy1236.hanglisten

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TwitchDevicePollTest {
    @Test
    fun pendingSlowDownAndTransientFailuresRespectExpiry() {
        val poll = TwitchDevicePoll(5, expiresAt = 50_000)
        assertEquals(5_000L, poll.waitBeforeRequest(0))
        assertEquals(TwitchDevicePoll.Outcome.WAIT, poll.onResponse(400, "authorization_pending"))
        assertEquals(5_000L, poll.waitBeforeRequest(5_000))
        assertEquals(TwitchDevicePoll.Outcome.WAIT, poll.onResponse(400, "slow_down"))
        assertEquals(10_000L, poll.waitBeforeRequest(10_000))
        assertEquals(TwitchDevicePoll.Outcome.WAIT, poll.onResponse(429, ""))
        assertEquals(15_000L, poll.waitBeforeRequest(15_000))
        poll.onNetworkFailure()
        assertNull(poll.waitBeforeRequest(20_000))
    }

    @Test
    fun denialExpiryAndOtherPermanentResponsesStopPolling() {
        val poll = TwitchDevicePoll(5, expiresAt = 100_000)
        assertEquals(TwitchDevicePoll.Outcome.DENIED, poll.onResponse(400, "access_denied"))
        assertEquals(TwitchDevicePoll.Outcome.EXPIRED, poll.onResponse(400, "expired_token"))
        assertEquals(TwitchDevicePoll.Outcome.FAILED, poll.onResponse(401, "unknown"))
    }
}
