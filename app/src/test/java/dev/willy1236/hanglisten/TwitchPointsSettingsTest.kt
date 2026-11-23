package dev.willy1236.hanglisten

import dev.willy1236.hanglisten.TwitchWatchScheduler.Channel
import dev.willy1236.hanglisten.TwitchWatchScheduler.Phase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class TwitchPointsSettingsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun restoresOptOutByLoginAfterRestartAndRestoresOptInAfterChangingItBack() {
        val file = folder.root.resolve("settings")
        val settings = TwitchPointsSettings(file)
        assertTrue(settings.isEnabled("first"))
        assertTrue(settings.setEnabled("first", false))
        assertFalse(settings.setEnabled("first", false))
        val restarted = TwitchPointsSettings(file)
        assertFalse(restarted.isEnabled("first"))
        assertTrue(restarted.isEnabled("second"))
        assertTrue(restarted.setEnabled("first", true))
        assertTrue(TwitchPointsSettings(file).isEnabled("first"))
    }

    @Test
    fun disabledChannelCancelsPendingWorkAndFreesItsTrackingSlot() = runTest {
        val settings = TwitchPointsSettings(folder.root.resolve("settings"))
        val selections = mutableListOf<Set<String>>()
        val sent = mutableListOf<String>()
        val scheduler = TwitchWatchScheduler(backgroundScope, testScheduler::currentTime, selections::add) { login, permit ->
            delay(1_000)
            if (permit.spendMinute()) sent += login
        }
        fun applySettings() = scheduler.update(
            listOf("a", "b", "c").map { Channel(it, settings.trackingPhase(it, Phase.PLAYING)) },
        )
        applySettings()
        advanceTimeBy(60_000)
        runCurrent()
        settings.setEnabled("a", false)
        applySettings()
        advanceTimeBy(61_000)
        runCurrent()
        assertEquals(listOf(setOf("a", "b"), setOf("b", "c")), selections)
        assertEquals(listOf("b", "b", "c"), sent)
    }
}
