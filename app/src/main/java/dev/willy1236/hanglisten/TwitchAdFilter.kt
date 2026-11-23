package dev.willy1236.hanglisten

import java.time.Duration
import java.time.Instant

internal object TwitchAdFilter {
    private const val GAP = "#EXT-X-GAP"
    private const val DATE_RANGE = "#EXT-X-DATERANGE:"
    private const val PROGRAM_DATE = "#EXT-X-PROGRAM-DATE-TIME:"
    private const val SEGMENT = "#EXTINF:"
    private val attribute = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")
    private val adClasses = setOf("twitch-stitched-ad", "stitched-ad")
    private val lowLatencyTags = setOf(
        "#EXT-X-PART", "#EXT-X-PART-INF", "#EXT-X-PRELOAD-HINT",
        "#EXT-X-RENDITION-REPORT", "#EXT-X-SERVER-CONTROL",
    )

    private data class AdRange(val start: Instant, val end: Instant?, val tagIndex: Int)

    /**
     * Media3 skips downloading HLS gaps and still refreshes the playlist. Keep sequence
     * numbers, duration and discontinuities intact even if the entire window is an ad.
     */
    fun filter(playlist: String, onAdSegments: (Int) -> Unit = {}): String {
        val lines = playlist.lines()
        if (lines.none { it.startsWith(SEGMENT) || it.startsWith("#EXT-X-PART:") }) return playlist

        val ranges = adRanges(lines)
        val rangesByLine = ranges.associateBy(AdRange::tagIndex)
        val hasLiveTitle = lines.any {
            it.startsWith(SEGMENT) && it.substringAfter(',').trim().equals("live", ignoreCase = true)
        }
        var date: Instant? = null
        var duration = 0L
        var untimedAdRemaining = 0L
        var title: String? = null
        var hasGap = false
        var adSegments = 0
        var changed = false
        val filtered = buildList {
            lines.forEachIndexed { index, line ->
                rangesByLine[index]?.let {
                    untimedAdRemaining = it.end?.let { end ->
                        Duration.between(it.start, end).coerceIn(Duration.ZERO, Duration.ofDays(1)).toNanos()
                    }
                        ?: Long.MAX_VALUE
                }
                when {
                    line.substringBefore(':') in lowLatencyTags -> {
                        // Use complete segments so unidentified partials or preload hints cannot play.
                        changed = true
                        return@forEachIndexed
                    }
                    line.startsWith(PROGRAM_DATE) ->
                        date = parseDate(line.removePrefix(PROGRAM_DATE))
                    line.startsWith(SEGMENT) -> {
                        val entry = line.removePrefix(SEGMENT)
                        duration = durationNanos(entry.substringBefore(',')) ?: 0
                        title = entry.substringAfter(',', "").trim()
                    }
                    line == GAP -> hasGap = true
                    line.isNotBlank() && !line.startsWith('#') && title != null -> {
                        val segmentDate = date
                        val liveTitle = title.equals("live", ignoreCase = true)
                        val knownAdTitle = title.orEmpty().contains("Amazon", ignoreCase = true) ||
                            (hasLiveTitle && !title.isNullOrBlank() && !liveTitle)
                        val insideAdRange = if (segmentDate == null) {
                            untimedAdRemaining > 0 && !liveTitle
                        } else {
                            ranges.any { range ->
                                segmentDate >= range.start && when (val end = range.end) {
                                    null -> index > range.tagIndex && untimedAdRemaining > 0 && !liveTitle
                                    else -> segmentDate < end
                                }
                            }
                        }
                        val ad = knownAdTitle || insideAdRange
                        if (ad) {
                            adSegments++
                            if (!hasGap) {
                                add(GAP)
                                changed = true
                            }
                        }
                        untimedAdRemaining = if (liveTitle && segmentDate == null) 0 else
                            (untimedAdRemaining - duration).coerceAtLeast(0)
                        date = segmentDate?.plusNanos(duration)
                        title = null
                        hasGap = false
                    }
                }
                add(line)
            }
        }
        onAdSegments(adSegments)
        if (!changed) return playlist
        return filtered.joinToString(if ("\r\n" in playlist) "\r\n" else "\n")
    }

    private fun adRanges(lines: List<String>): List<AdRange> {
        val byId = linkedMapOf<String, Pair<Int, Map<String, String>>>()
        lines.forEachIndexed { index, line ->
            if (!line.startsWith(DATE_RANGE)) return@forEachIndexed
            val attributes = attribute.findAll(line.substringAfter(':')).associate {
                it.groupValues[1] to it.groupValues[2].removeSurrounding("\"")
            }
            val id = attributes["ID"] ?: return@forEachIndexed
            val old = byId[id]
            byId[id] = (old?.first ?: index) to (old?.second.orEmpty() + attributes)
        }
        return byId.mapNotNull { (id, entry) ->
            val (index, values) = entry
            if (!id.startsWith("stitched-ad-") && values["CLASS"] !in adClasses) return@mapNotNull null
            val start = values["START-DATE"]?.let(::parseDate) ?: return@mapNotNull null
            val length = durationNanos(values["DURATION"] ?: values["PLANNED-DURATION"])
            val end = values["END-DATE"]?.let(::parseDate) ?: length?.let(start::plusNanos)
            AdRange(start, end, index)
        }
    }

    private fun durationNanos(seconds: String?): Long? = seconds?.toDoubleOrNull()
        ?.takeIf { it.isFinite() && it >= 0 }
        ?.let { (it * 1_000_000_000).toLong() }

    private fun parseDate(value: String): Instant? = runCatching { Instant.parse(value) }.getOrNull()
}
