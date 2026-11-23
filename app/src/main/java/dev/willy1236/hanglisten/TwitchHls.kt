package dev.willy1236.hanglisten

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable

@OptIn(UnstableApi::class)
internal object TwitchHls {
    fun mediaSource(dataSource: DataSource.Factory, item: MediaItem, channel: String): HlsMediaSource =
        HlsMediaSource.Factory(dataSource)
            .setPlaylistParserFactory(AdSkippingParserFactory(channel))
            .createMediaSource(item.buildUpon().setTag(marker).build())

    class Recovery(private val channel: String, private val changed: (Boolean) -> Unit) {
        private var inAd = false

        fun reset() {
            inAd = false
            changed(false)
        }

        fun update(player: Player, timeline: Timeline) {
            if (timeline.isEmpty) return
            val window = timeline.getWindow(0, Timeline.Window())
            if (window.mediaItem.localConfiguration?.tag !== marker) return
            val playlist = (window.manifest as? HlsManifest)?.mediaPlaylist ?: return
            val segments = playlist.segments
            val latest = segments.lastOrNull() ?: return
            val ad = latest.hasGapTag
            if (inAd == ad) return
            inAd = ad
            changed(ad)
            if (!ad && window.isLive) {
                val firstLive = segments[segments.indexOfLast { it.hasGapTag } + 1]
                // A gap advances buffered position without supplying samples. Jump into the
                // playable tail when it appears, even if LoadControl stopped loading chunks.
                val playablePositionMs = firstLive.relativeStartTimeUs / 1_000
                player.seekTo(maxOf(playablePositionMs, window.defaultPositionMs))
                Log.i(TAG, "$channel: ad break cleared; seeking to playable live edge")
            }
        }
    }

    private class AdSkippingParserFactory(private val channel: String) : HlsPlaylistParserFactory {
        private val delegate = DefaultHlsPlaylistParserFactory()
        // Both the filter and ad flag are updated by serialized loads of the media playlist.
        private val ads = TwitchAdFilter()
        private var sawAds = false

        override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
            filter(delegate.createPlaylistParser())

        override fun createPlaylistParser(
            multivariantPlaylist: HlsMultivariantPlaylist,
            previousMediaPlaylist: HlsMediaPlaylist?,
        ): ParsingLoadable.Parser<HlsPlaylist> =
            filter(delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))

        private fun filter(parser: ParsingLoadable.Parser<HlsPlaylist>) =
            ParsingLoadable.Parser<HlsPlaylist> { uri, input ->
                val filtered = ads.filter(input.bufferedReader().readText())
                val parsed = filtered.byteInputStream().use { parser.parse(uri, it) }
                if (parsed is HlsMediaPlaylist) {
                    val ad = parsed.segments.lastOrNull()?.hasGapTag == true
                    if (ad && !sawAds) {
                        Log.i(TAG, "$channel: skipping ${parsed.segments.count { it.hasGapTag }} ad segments")
                    }
                    sawAds = ad
                }
                parsed
            }
    }

    private val marker = Any()
    private const val TAG = "TwitchHls"
}
