package dev.willy1236.hanglisten

import java.time.Instant

/** One instance per media source. HLS reloads for the selected media playlist are serialized. */
internal class TwitchAdFilter {
    private class Range(val start: Instant, val firstSequence: Long) {
        var end: Instant? = null
        var observedEnd: Long? = null
    }

    private data class Segment(
        val index: Int,
        val sequence: Long,
        val offsetNanos: Long,
        val date: Instant?,
        val title: String,
        val gap: Boolean,
    )

    private val ranges = LinkedHashMap<String, Range>()

    fun filter(playlist: String): String {
        val lines = playlist.lines()
        if (lines.none { it.startsWith("#EXTINF:") || it.startsWith("#EXT-X-PART:") }) return playlist

        var sequence = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }
            ?.substringAfter(':')?.toLongOrNull() ?: 0L
        var date: Instant? = null
        var anchor: Pair<Instant, Long>? = null
        var title: String? = null
        var duration = 0L
        var offset = 0L
        var gap = false
        val segments = mutableListOf<Segment>()
        lines.forEachIndexed { index, line ->
            when {
                line.startsWith("#EXT-X-DATERANGE:") -> updateRange(line, sequence)
                line.startsWith("#EXT-X-PROGRAM-DATE-TIME:") -> {
                    date = parseDate(line.substringAfter(':'))
                    if (anchor == null) date?.let { anchor = it to offset }
                }
                line.startsWith("#EXTINF:") -> {
                    duration = durationNanos(line.substringAfter(':').substringBefore(',')) ?: 0L
                    title = line.substringAfter(',', "").trim()
                }
                line == GAP -> gap = true
                !line.startsWith('#') && line.isNotBlank() -> title?.let { value ->
                    segments += Segment(index, sequence++, offset, date, value, gap)
                    date = date?.plusNanos(duration)
                    offset += duration
                    title = null
                    gap = false
                }
            }
        }

        val hasLiveTitle = segments.any { it.title.equals("live", ignoreCase = true) }
        val gaps = mutableSetOf<Int>()
        segments.forEach { segment ->
            val segmentDate = segment.date ?: anchor?.let { (time, start) ->
                time.plusNanos(segment.offsetNanos - start)
            }
            val live = segment.title.equals("live", ignoreCase = true)
            val adTitle = segment.title.startsWith("Amazon", ignoreCase = true) ||
                (hasLiveTitle && segment.title.isNotEmpty() && !live)
            var ad = adTitle
            for (range in ranges.values) {
                if (segmentDate != null && segmentDate < range.start ||
                    segmentDate == null && segment.sequence < range.firstSequence
                ) continue
                val end = range.end
                if (end != null && segmentDate != null) {
                    ad = ad || segmentDate < end
                } else if (range.observedEnd?.let { segment.sequence >= it } != true) {
                    if (live) range.observedEnd = segment.sequence
                    else ad = true
                }
            }
            if (ad && !segment.gap) gaps += segment.index
        }
        val hasLowLatency = lines.any { it.substringBefore(':') in lowLatencyTags }
        if (gaps.isEmpty() && !hasLowLatency) return playlist
        return buildList {
            lines.forEachIndexed { index, line ->
                if (line.substringBefore(':') in lowLatencyTags) return@forEachIndexed
                if (index in gaps) add(GAP)
                add(line)
            }
        }.joinToString(if ("\r\n" in playlist) "\r\n" else "\n")
    }

    private fun updateRange(line: String, sequence: Long) {
        val values = attribute.findAll(line.substringAfter(':')).associate {
            it.groupValues[1] to it.groupValues[2].removeSurrounding("\"")
        }
        val id = values["ID"] ?: return
        val range = ranges[id] ?: run {
            if (!id.startsWith("stitched-ad-") && values["CLASS"] !in adClasses) return
            val start = values["START-DATE"]?.let(::parseDate) ?: return
            Range(start, sequence).also {
                // A rolling window can keep an old open-range marker after the live
                // boundary fell out. Retain recent observed endings across those reloads.
                if (ranges.size == MAX_RANGES) ranges.remove(ranges.keys.first())
                ranges[id] = it
            }
        }
        // A planned duration is only an estimate. A later reload may provide the actual end.
        val end = values["END-DATE"]?.let(::parseDate)
            ?: durationNanos(values["DURATION"])?.let(range.start::plusNanos)
        if (end != null) range.end = end
    }

    private companion object {
        const val GAP = "#EXT-X-GAP"
        const val MAX_RANGES = 64
        val attribute = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")
        val adClasses = setOf("twitch-stitched-ad", "stitched-ad")
        val lowLatencyTags = setOf(
            "#EXT-X-PART", "#EXT-X-PART-INF", "#EXT-X-PRELOAD-HINT",
            "#EXT-X-RENDITION-REPORT", "#EXT-X-SERVER-CONTROL",
        )
        fun durationNanos(seconds: String?): Long? = seconds?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it in 0.0..86_400.0 }
            ?.let { (it * 1_000_000_000).toLong() }

        fun parseDate(value: String): Instant? = runCatching { Instant.parse(value) }.getOrNull()
    }
}
