package dev.willy1236.hanglisten

import dev.willy1236.hanglisten.TwitchWatchScheduler.Channel
import dev.willy1236.hanglisten.TwitchWatchScheduler.Phase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TwitchWatchSchedulerTest {
    @Test
    fun publishesSelectionForTheBalanceDisplayIncludingTimedReplacement() = runTest {
        val selection = mutableListOf<Set<String>>()
        val scheduler = TwitchWatchScheduler(backgroundScope, testScheduler::currentTime, selection::add) { _, _ -> }
        fun update(a: Phase, b: Phase) = scheduler.update(
            listOf(Channel("a", a), Channel("b", b), Channel("c", Phase.PLAYING)),
        )

        update(Phase.PLAYING, Phase.PLAYING)
        update(Phase.BUFFERING, Phase.PLAYING)
        tick(14_999)
        assertEquals(listOf(setOf("a", "b")), selection)
        tick(1)
        update(Phase.PLAYING, Phase.HELD)
        scheduler.update(emptyList())
        assertEquals(listOf(setOf("a", "b"), setOf("b", "c"), setOf("a", "c"), emptySet()), selection)
    }

    @Test
    fun repeatedBufferingAndAnAdKeepButDoNotAddWatchTime() = runTest {
        val reported = mutableListOf<String>()
        val scheduler = recorder(reported)
        scheduler.update(listOf(Channel("a", Phase.PLAYING)))
        repeat(5) {
            tick(10_000)
            scheduler.update(listOf(Channel("a", Phase.BUFFERING)))
            tick(2_000)
            scheduler.update(listOf(Channel("a", Phase.PLAYING)))
        }
        scheduler.update(listOf(Channel("a", Phase.AD)))
        tick(90_000)
        assertTrue(reported.isEmpty())
        scheduler.update(listOf(Channel("a", Phase.PLAYING)))
        tick(9_999)
        assertTrue(reported.isEmpty())
        tick(1)
        assertEquals(listOf("a"), reported)
    }

    @Test
    fun disconnectFreezesTimeButOfflineStartsANewBroadcast() = runTest {
        val reported = mutableListOf<String>()
        val scheduler = recorder(reported)
        scheduler.update(listOf(Channel("a", Phase.PLAYING)))
        tick(40_000)
        scheduler.update(listOf(Channel("a", Phase.HELD)))
        tick(90_000)
        assertTrue(reported.isEmpty())
        scheduler.update(listOf(Channel("a", Phase.PLAYING)))
        tick(20_000)
        assertEquals(listOf("a"), reported)

        tick(59_999)
        scheduler.update(listOf(Channel("a", Phase.OFFLINE)))
        scheduler.update(listOf(Channel("a", Phase.PLAYING)))
        tick(1)
        assertEquals(listOf("a"), reported)
        tick(59_999)
        assertEquals(listOf("a", "a"), reported)
    }

    @Test
    fun thirdChannelKeepsPartialTimeWhenHigherRankReturnsAfterBufferGrace() = runTest {
        val reports = mutableListOf<Pair<String, Long>>()
        val scheduler = TwitchWatchScheduler(backgroundScope, testScheduler::currentTime) { login, permit ->
            if (permit.spendMinute()) reports += login to testScheduler.currentTime
        }
        fun update(a: Phase) = scheduler.update(
            listOf(Channel("a", a), Channel("b", Phase.PLAYING), Channel("c", Phase.PLAYING)),
        )
        update(Phase.PLAYING)
        tick(40_000)
        update(Phase.BUFFERING)
        tick(19_000) // c receives four seconds, after the 15-second reservation.
        update(Phase.PLAYING)
        tick(21_000)
        update(Phase.HELD)
        tick(55_999)
        assertEquals(listOf("b" to 60_000L, "a" to 79_000L, "b" to 120_000L), reports)
        tick(1)
        assertEquals("c" to 136_000L, reports.last())
    }

    @Test
    fun pauseRemovalAndLogoutCancelPendingWorkBeforeClaim() = runTest {
        val sends = mutableListOf<String>()
        val claims = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        val scheduler = TwitchWatchScheduler(backgroundScope, testScheduler::currentTime) { login, permit ->
            try {
                if (permit.spendMinute()) sends += login
                delay(20_000)
                if (permit.active()) claims += login
            } finally {
                if (!permit.active()) cancelled += login
            }
        }
        fun play(login: String) = scheduler.update(listOf(Channel(login, Phase.PLAYING)))
        play("a")
        tick(60_000)
        assertEquals(listOf("a"), sends)
        scheduler.update(listOf(Channel("a", Phase.HELD)))
        tick(60_000)
        assertEquals(listOf("a"), cancelled)
        assertTrue(claims.isEmpty())

        play("a")
        tick(60_000)
        scheduler.update(emptyList())
        runCurrent()
        assertEquals(listOf("a", "a"), cancelled)
        play("b")
        tick(60_000)
        scheduler.update(emptyList())
        tick(60_000)
        assertEquals(listOf("a", "a", "b"), cancelled)
        assertTrue(claims.isEmpty())
    }

    @Test
    fun resumesDueMinuteIfInterruptedBeforeSendAndNeverSpendsItTwice() = runTest {
        var attempts = 0
        var sends = 0
        val scheduler = TwitchWatchScheduler(backgroundScope, testScheduler::currentTime) { _, permit ->
            attempts++
            delay(1_000)
            if (permit.spendMinute()) sends++
            assertFalse(permit.spendMinute())
        }
        val active = listOf(Channel("a", Phase.PLAYING))
        scheduler.update(active)
        tick(60_000)
        scheduler.update(listOf(Channel("a", Phase.BUFFERING)))
        tick(3_000)
        scheduler.update(active)
        tick(8_000)
        assertEquals(2, attempts)
        assertEquals(1, sends)
    }

    private fun TestScope.recorder(reported: MutableList<String>) =
        TwitchWatchScheduler(backgroundScope, testScheduler::currentTime) { login, permit ->
            if (permit.spendMinute()) reported += login
        }

    private fun TestScope.tick(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }
}
