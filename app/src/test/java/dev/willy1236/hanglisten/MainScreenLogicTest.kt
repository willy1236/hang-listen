package dev.willy1236.hanglisten

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class MainScreenLogicTest {
    private fun stream(id: Long, status: PlaybackService.Status) = PlaybackService.StreamState(
        id = id, channel = "c$id", label = "c$id", status = status, volume = 1f,
        message = null, pointsBalance = null, pointsEnabled = null,
    )

    @Test
    fun errorsComeFirstAndOthersKeepServiceOrder() {
        val streams = listOf(
            stream(1, PlaybackService.Status.PLAYING),
            stream(2, PlaybackService.Status.ERROR),
            stream(3, PlaybackService.Status.OFFLINE),
            stream(4, PlaybackService.Status.ERROR),
        )
        assertEquals(listOf(2L, 4L, 1L, 3L), listeningOrder(streams).map { it.id })
    }

    @Test
    fun dayLabelsUseRelativeNamesThenDates() {
        val today = LocalDate.of(2026, 12, 7)
        assertEquals("今天", dayLabel(today, today))
        assertEquals("昨天", dayLabel(today.minusDays(1), today))
        assertEquals("12月5日 星期六", dayLabel(LocalDate.of(2026, 12, 5), today))
        assertEquals("2025年12月31日", dayLabel(LocalDate.of(2025, 12, 31), today))
    }

    @Test
    fun recordsGroupByLocalDayInOrder() {
        val zone = ZoneId.of("Asia/Taipei")
        fun at(day: Int, hour: Int) = TwitchPointRecord(
            ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli(),
            "lolesports", "忠誠點數", TwitchPointEvent.BonusClaimed,
        )
        val groups = groupByDay(listOf(at(7, 9), at(7, 1), at(6, 23)), zone)
        assertEquals(listOf(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 6)), groups.map { it.first })
        assertEquals(listOf(2, 1), groups.map { it.second.size })
    }

    @Test
    fun signboardColorIsStablePerChannel() {
        assertEquals(signboardColor("lolesports"), signboardColor("lolesports"))
    }
}
