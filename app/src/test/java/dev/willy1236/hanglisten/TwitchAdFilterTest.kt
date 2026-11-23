package dev.willy1236.hanglisten

/** Runs on the JVM without starting Android or depending on the Twitch network. */
object TwitchAdFilterTest {
    @JvmStatic
    fun main(args: Array<String>) {
        marksDatedAndTitledAdsAsGaps()
        handlesAllAdWindowAndRepeatedFiltering()
        leavesNormalAndMasterPlaylistsIntact()
        println("3 Twitch HLS unit tests passed")
    }

    private fun marksDatedAndTitledAdsAsGaps() {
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
        expect(expected, TwitchAdFilter.filter(playlist))
    }

    private fun handlesAllAdWindowAndRepeatedFiltering() {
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
        expect(expected, TwitchAdFilter.filter(playlist))
        expect(expected, TwitchAdFilter.filter(expected))
    }

    private fun leavesNormalAndMasterPlaylistsIntact() {
        val live = "#EXTM3U\r\n#EXTINF:2.000,\r\ncontent.ts\r\n"
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=128000\naudio.m3u8\n"
        expect(live, TwitchAdFilter.filter(live))
        expect(master, TwitchAdFilter.filter(master))
    }

    private fun expect(expected: String, actual: String) {
        check(expected == actual) { "Expected:\n$expected\nActual:\n$actual" }
    }
}
