package dev.willy1236.hanglisten

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwitchPointsLedgerTest {
    private val ledger = TwitchPointsLedger()
    private val channel = "summit1g"

    @Test
    fun usesChannelNameAndFallsBackForNullOrBlankNames() {
        ledger.startBroadcast(channel, "first")
        ledger.setName(channel, " Kappa幣 ")
        ledger.observe(channel, 120)
        assertEquals("Kappa幣", balance()?.name)
        for (missing in listOf(null, "", "   ")) {
            ledger.setName(channel, "Kappa幣")
            ledger.setName(channel, missing)
            assertEquals("忠誠點數", balance()?.name)
        }
    }

    @Test
    fun readsIntegralBalancesAndLeavesMissingOrInvalidBalancesAlone() {
        ledger.startBroadcast(channel, "first")
        for (value in listOf(null, "60", 12.5, true, -10, Long.MAX_VALUE)) {
            assertNull(ledger.observe(channel, value))
            assertEquals(emptyMap<String, ChannelPoints>(), ledger.selectedBalances(setOf(channel)))
        }
        assertNull(ledger.observe(channel, 0))
        assertEquals(ChannelPoints(0, 0), balance())
        assertEquals(60L, ledger.observe(channel, 60L)?.delta)
    }

    @Test
    fun totalsObservedIncreasesAndLogsWatchChangesIncludingRedemptions() {
        ledger.startBroadcast(channel, "first")
        assertNull(ledger.observe(channel, 12_280))
        assertNull(ledger.observe(channel, 12_280))
        assertEquals(TwitchPointsLedger.Change(12_280, 12_340, TwitchPointsLedger.Reason.WATCH), ledger.observe(channel, 12_340))
        assertEquals(-50L, ledger.observe(channel, 12_290)?.delta)
        assertEquals(TwitchPointsLedger.Reason.WATCH, ledger.observe(channel, 12_310)?.reason)
        assertEquals(ChannelPoints(12_310, 80), balance())
    }

    @Test
    fun reportsTheNextObservedIncreaseAfterASuccessfulClaimAsBonus() {
        ledger.startBroadcast(channel, "first")
        ledger.observe(channel, 100)
        ledger.recordClaim(channel, "chest")
        assertTrue(ledger.wasClaimed(channel, "chest"))
        assertNull(ledger.observe(channel, 100))
        assertEquals(TwitchPointsLedger.Reason.WATCH, ledger.observe(channel, 90)?.reason)
        assertEquals(TwitchPointsLedger.Change(90, 140, TwitchPointsLedger.Reason.BONUS), ledger.observe(channel, 140))
        assertEquals(TwitchPointsLedger.Reason.WATCH, ledger.observe(channel, 150)?.reason)
        assertEquals(ChannelPoints(150, 60), balance())
    }

    @Test
    fun acceptsTheFirstBalanceAsBaselineEvenWithAPreviousClaim() {
        ledger.startBroadcast(channel, "first")
        ledger.recordClaim(channel, "chest")
        assertNull(ledger.observe(channel, 1_000))
        assertEquals(TwitchPointsLedger.Reason.WATCH, ledger.observe(channel, 1_020)?.reason)
    }

    @Test
    fun hidesAnUnselectedChannelAndResetsWhenBroadcastOrPlaybackSessionChanges() {
        ledger.startBroadcast(channel, "first")
        ledger.observe(channel, 100)
        ledger.observe(channel, 120)
        ledger.recordClaim(channel, "previous")
        assertEquals(emptyMap<String, ChannelPoints>(), ledger.selectedBalances(emptySet()))
        assertFalse(ledger.startBroadcast(channel, "first"))
        assertEquals(ChannelPoints(120, 20), balance())

        assertTrue(ledger.startBroadcast(channel, "second"))
        assertNull(balance())
        assertFalse(ledger.wasClaimed(channel, "previous"))
        assertNull(ledger.observe(channel, 300))
        assertEquals(ChannelPoints(300, 0), balance())

        ledger.observe(channel, 350)
        ledger.retain(emptySet())
        assertFalse(ledger.startBroadcast(channel, "second"))
        assertNull(ledger.observe(channel, 350))
        assertEquals(ChannelPoints(350, 0), balance())
    }

    private fun balance() = ledger.selectedBalances(setOf(channel))[channel]
}
