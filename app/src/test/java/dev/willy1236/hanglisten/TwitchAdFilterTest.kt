package dev.willy1236.hanglisten

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TwitchAdFilterTest {
    private val filter = TwitchAdFilter()

    @Test
    fun marksDatedAndTitledAdsAsGaps() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-TARGETDURATION:2
            #EXT-X-MEDIA-SEQUENCE:4412
            #EXT-X-DISCONTINUITY-SEQUENCE:3
            #EXT-X-PROGRAM-DATE-TIME:2026-06-27T13:10:20.000Z
            #EXTINF:2.000,live
            4412.ts
            #EXT-X-DISCONTINUITY
            #EXT-X-DATERANGE:ID="stitched-ad-541",CLASS="twitch-stitched-ad",START-DATE="2026-06-27T13:10:22.000Z",DURATION=4.0,X-TV-TWITCH-AD-ROLL-TYPE="MIDROLL"
            #EXTINF:2.000,Amazon
            4413.ts
            #EXTINF:2.000,live
            4414.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:2.000,live
            4415.ts
            #EXTINF:2.000,Amazon
            4416.ts
            #EXT-X-TWITCH-PREFETCH:4417.ts
        """.trimIndent()
        val expected = listOf("4413.ts", "4414.ts", "4416.ts").fold(playlist) { text, uri ->
            text.replace("\n$uri", "\n#EXT-X-GAP\n$uri")
        }
        assertEquals(expected, filter.filter(playlist))
    }

    @Test
    fun handlesAllAdWindowAndRepeatedFiltering() {
        val playlist = """
            #EXTM3U
            #EXT-X-TARGETDURATION:2
            #EXT-X-MEDIA-SEQUENCE:0
            #EXT-X-SERVER-CONTROL:CAN-SKIP-UNTIL=12.0,CAN-BLOCK-RELOAD=YES
            #EXT-X-PART-INF:PART-TARGET=0.5
            #EXT-X-DATERANGE:ID="stitched-ad-569",START-DATE="2026-06-27T13:10:22Z",PLANNED-DURATION=30.0
            #EXTINF:2.000,
            ad1.ts
            #EXT-X-GAP
            #EXTINF:2.000,Amazon
            ad2.ts
            #EXT-X-PART:DURATION=0.5,URI="ad3.part"
            #EXT-X-PRELOAD-HINT:TYPE=PART,URI="ad4.part"
        """.trimIndent()
        val expected = """
            #EXTM3U
            #EXT-X-TARGETDURATION:2
            #EXT-X-MEDIA-SEQUENCE:0
            #EXT-X-DATERANGE:ID="stitched-ad-569",START-DATE="2026-06-27T13:10:22Z",PLANNED-DURATION=30.0
            #EXTINF:2.000,
            #EXT-X-GAP
            ad1.ts
            #EXT-X-GAP
            #EXTINF:2.000,Amazon
            ad2.ts
        """.trimIndent()
        assertEquals(expected, filter.filter(playlist))
        assertEquals(expected, filter.filter(expected))
    }

    @Test
    fun leavesNormalAndMasterPlaylistsIntact() {
        val live = "#EXTM3U\r\n#EXTINF:2.000,\r\ncontent.ts\r\n"
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=128000\naudio.m3u8\n"
        assertEquals(live, filter.filter(live))
        assertEquals(master, filter.filter(master))
    }

    @Test
    fun plannedDurationDoesNotEndAnOverrunOrExtendAShortFill() {
        val window = playlist(4, """
            #EXT-X-PROGRAM-DATE-TIME:2026-06-27T13:10:22Z
            #EXT-X-DATERANGE:ID="stitched-ad-overrun",START-DATE="2026-06-27T13:10:22Z",PLANNED-DURATION=2
            #EXTINF:2.0,
            ad-one.ts
            #EXTINF:2.0,
            ad-two.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:2.0,live
            live.ts
            #EXT-X-DATERANGE:ID="stitched-ad-short",CLASS="twitch-stitched-ad",START-DATE="2026-06-27T13:10:28Z",PLANNED-DURATION=90
            #EXTINF:2.0,
            ad-three.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:2.0,live
            live-again.ts
        """)
        assertEquals(listOf("ad-one.ts", "ad-two.ts", "ad-three.ts"), gapUris(filter.filter(window)))
    }

    @Test
    fun carriesAnOpenAdAndAppliesAClosedRangeUpdateAcrossReloads() {
        val first = playlist(9, """
            #EXT-X-DATERANGE:ID="stitched-ad-update",START-DATE="2026-06-27T13:10:20Z",PLANNED-DURATION=2
            #EXT-X-PROGRAM-DATE-TIME:2026-06-27T13:10:20Z
            #EXTINF:2.0,
            a.ts
        """)
        val continued = playlist(10, """
            #EXTINF:2.0,
            b.ts
            #EXTINF:2.0,
            c.ts
        """)
        val closed = playlist(11, """
            #EXT-X-DATERANGE:ID="stitched-ad-update",END-DATE="2026-06-27T13:10:26Z"
            #EXT-X-PROGRAM-DATE-TIME:2026-06-27T13:10:24Z
            #EXTINF:2.0,
            c.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:2.0,
            d.ts
        """)
        assertEquals(listOf("a.ts"), gapUris(filter.filter(first)))
        assertEquals(listOf("b.ts", "c.ts"), gapUris(filter.filter(continued)))
        val output = filter.filter(closed)
        assertEquals(listOf("c.ts"), gapUris(output))
        assertTrue("#EXT-X-DISCONTINUITY" in output)
        assertTrue("#EXT-X-MEDIA-SEQUENCE:11" in output)
    }

    @Test
    fun replaysCapturedTwitchPrerollMixedAndLiveWindows() {
        val shapes = mutableSetOf<Pair<Boolean, Boolean>>()
        for (capture in 10..24) {
            val resource = requireNotNull(javaClass.getResource("/twitch/capture-$capture.m3u8")).readText()
            val expected = resource.lines().zipWithNext().filter { (line, next) ->
                line.startsWith("#EXTINF:") && ",Amazon|" in line && next.endsWith(".ts")
            }.map { it.second }
            shapes += expected.isNotEmpty() to (",live\n" in resource)
            assertEquals("capture $capture", expected, gapUris(filter.filter(resource)))
        }
        assertTrue(true to false in shapes)
        assertTrue(true to true in shapes)
        assertTrue(false to true in shapes)
    }

    @Test
    fun staleOpenMarkerDoesNotReopenAfterTheObservedLiveBoundaryRollsOff() {
        val marker = "#EXT-X-DATERANGE:ID=\"stitched-ad-stale\",START-DATE=\"2026-06-27T13:10:20Z\",PLANNED-DURATION=30"
        val first = playlist(10, """
            $marker
            #EXTINF:2.0,Amazon|1
            ad.ts
            #EXTINF:2.0,live
            live.ts
        """)
        val later = playlist(12, """
            $marker
            #EXTINF:2.0,
            next-live.ts
        """)
        assertEquals(listOf("ad.ts"), gapUris(filter.filter(first)))
        assertEquals(emptyList<String>(), gapUris(filter.filter(later)))
        assertEquals(emptyList<String>(), gapUris(filter.filter(later)))
    }

    private fun playlist(sequence: Long, media: String) =
        "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:$sequence\n" + media.trimIndent()

    private fun gapUris(value: String) = value.lines().zipWithNext()
        .filter { (line, next) -> line == "#EXT-X-GAP" && !next.startsWith('#') }
        .map { it.second }
}
