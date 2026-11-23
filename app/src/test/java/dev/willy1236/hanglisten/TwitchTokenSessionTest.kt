package dev.willy1236.hanglisten

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TwitchTokenSessionTest {
    @Test
    fun handlesUnknownPermanentShortAndLongExpiry() {
        assertEquals(3_600_000, TwitchTokenSession.nextValidationDelay(0))
        assertEquals(3_600_000, TwitchTokenSession.nextValidationDelay(-1))
        assertEquals(10_000, TwitchTokenSession.nextValidationDelay(30))
        assertEquals(3_600_000, TwitchTokenSession.nextValidationDelay(99_999))
        assertNull(TwitchTokenSession.expiry(0, 0))
        assertNull(TwitchTokenSession.expiry(0, -1))
        assertEquals(30_000L, TwitchTokenSession.expiry(0, 30))
    }

    @Test
    fun concurrentUnauthorizedCallsRotateAndPersistOnePair() = runTest {
        val unblock = CompletableDeferred<Unit>()
        val saved = mutableListOf<TwitchTokenSession.Tokens>()
        val refreshRequests = mutableListOf<String>()
        val session = TwitchTokenSession(backgroundScope, tokens(), testScheduler::currentTime, rotate = {
            refreshRequests += it
            unblock.await()
            tokens("new-access", "replacement-refresh")
        }, persist = saved::add, invalidated = { error("Should stay signed in") })
        suspend fun action(access: String): String {
            if (access == "old-access") throw TwitchTokenSession.AuthRejected()
            return access
        }
        val first = async { session.authenticated(::action) }
        val second = async { session.authenticated(::action) }
        runCurrent()
        assertEquals(listOf("old-refresh"), refreshRequests)
        unblock.complete(Unit)
        assertEquals("new-access", first.await())
        assertEquals("new-access", second.await())
        assertEquals("new-access", saved.single().access)
        assertEquals("replacement-refresh", saved.single().refresh)
    }

    @Test
    fun expiryReusesValidTokenOnTransientFailureAndRecovers() = runTest {
        var now = 20_000L
        var requests = 0
        var invalidated = false
        val session = TwitchTokenSession(backgroundScope, tokens(expiry = 30_000), { now }, rotate = {
            if (++requests == 1) throw IOException("offline")
            tokens("recovered", "replacement", 130_000)
        }, persist = {}, invalidated = { invalidated = true })
        assertEquals("old-access", session.authenticated { it })
        now = 25_000
        assertEquals("old-access", session.authenticated { it })
        assertEquals(1, requests)
        now = 51_000
        assertEquals("recovered", session.authenticated { it })
        assertEquals(2, requests)
        assertFalse(invalidated)
    }

    @Test
    fun revokedRefreshClearsSessionAndDoesNotRepeat() = runTest {
        var rotations = 0
        var invalidated = false
        val session = TwitchTokenSession(backgroundScope, tokens(), testScheduler::currentTime, rotate = {
            rotations++
            null
        }, persist = { error("No pair to save") }, invalidated = { invalidated = true })
        assertNull(session.authenticated { throw TwitchTokenSession.AuthRejected() })
        assertNull(session.authenticated { error("No further unauthorized requests") })
        assertEquals(1, rotations)
        assertTrue(invalidated)
    }

    @Test
    fun permanentRefreshRefusalKeepsTheAccessTokenUntilTwitchRejectsIt() = runTest {
        var rotations = 0
        var invalidated = false
        val session = TwitchTokenSession(backgroundScope, tokens(expiry = 15_000), testScheduler::currentTime, rotate = {
            rotations++
            null
        }, persist = { error("No pair to save") }, invalidated = { invalidated = true })
        assertEquals("old-access", session.authenticated { it })
        assertFalse(invalidated)
        assertEquals("old-access", session.authenticated { it })
        assertEquals(1, rotations)
        assertNull(session.authenticated { throw TwitchTokenSession.AuthRejected() })
        assertTrue(invalidated)
        assertEquals(1, rotations)
    }

    @Test
    fun cancellingARequestStillSavesSingleUseRotationButLogoutDoesNotRestoreIt() = runTest {
        suspend fun rotateOnce(logout: Boolean): Int {
            val release = CompletableDeferred<Unit>()
            var writes = 0
            val session = TwitchTokenSession(backgroundScope, tokens(), testScheduler::currentTime, rotate = {
                release.await()
                tokens("new", "new-refresh")
            }, persist = { writes++ }, invalidated = {})
            val request = async { session.authenticated { throw TwitchTokenSession.AuthRejected() } }
            runCurrent()
            request.cancel()
            if (logout) session.close()
            release.complete(Unit)
            runCurrent()
            return writes
        }
        assertEquals(1, rotateOnce(logout = false))
        assertEquals(0, rotateOnce(logout = true))
    }

    private fun tokens(access: String = "old-access", refresh: String = "old-refresh", expiry: Long? = null) =
        TwitchTokenSession.Tokens(access, refresh, expiry)
}
