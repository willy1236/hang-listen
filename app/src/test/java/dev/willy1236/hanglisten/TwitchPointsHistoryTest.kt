package dev.willy1236.hanglisten

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TwitchPointsHistoryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun writesAllThreeKindsAndSortsByMostRecentlyRecorded() {
        val history = history()
        val change = TwitchPointEvent.BalanceChanged(TwitchPointsLedger.Change(10, 70, TwitchPointsLedger.Reason.BONUS))
        history.record("first", "Kappa幣", change)
        history.record("second", "忠誠點數", TwitchPointEvent.BonusClaimed)
        history.record("first", "Kappa幣", TwitchPointEvent.WatchFailed(503))
        assertEquals(
            listOf(
                TwitchPointRecord(3, "first", "Kappa幣", TwitchPointEvent.WatchFailed(503)),
                TwitchPointRecord(2, "second", "忠誠點數", TwitchPointEvent.BonusClaimed),
                TwitchPointRecord(1, "first", "Kappa幣", change),
            ),
            history.records.value,
        )
        assertEquals(history.records.value, history().records.value)
    }

    @Test
    fun keepsTheLatestFiveHundredInMemoryAndOnDisk() {
        val history = history()
        repeat(502) { history.record("channel", "忠誠點數", TwitchPointEvent.BonusClaimed) }
        val restarted = history().records.value
        assertEquals(500, restarted.size)
        assertEquals(502L, restarted.first().timeMillis)
        assertEquals(3L, restarted.last().timeMillis)
        assertEquals(history.records.value, restarted)
    }

    @Test
    fun signOutRemovesHistoryAndIgnoresRecordsWithoutAnAccount() {
        val history = history()
        history.record("channel", "忠誠點數", TwitchPointEvent.BonusClaimed)
        history.signOut()
        history.record("channel", "忠誠點數", TwitchPointEvent.BonusClaimed)
        assertEquals(emptyList<TwitchPointRecord>(), history.records.value)
        assertFalse(folder.root.resolve("points").exists())
        assertEquals(emptyList<TwitchPointRecord>(), history().records.value)
    }

    @Test
    fun clearingAllowsNewRecordsButAnotherAccountCannotReadThem() {
        val history = history()
        history.record("channel", "忠誠點數", TwitchPointEvent.BonusClaimed)
        history.clear()
        assertEquals(emptyList<TwitchPointRecord>(), history().records.value)
        history.record("channel", "忠誠點數", TwitchPointEvent.WatchFailed(401))
        assertEquals(TwitchPointEvent.WatchFailed(401), history().records.value.single().event)
        history.open("other-account")
        assertEquals(emptyList<TwitchPointRecord>(), history.records.value)
    }

    private fun history(): TwitchPointsHistory {
        var milliseconds = 0L
        return TwitchPointsHistory(folder.root.resolve("points")) { ++milliseconds }.also { it.open("account") }
    }
}
