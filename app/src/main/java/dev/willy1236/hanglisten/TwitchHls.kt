package dev.willy1236.hanglisten

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable

@OptIn(UnstableApi::class)
internal object TwitchHls {
    fun mediaSource(context: Context, item: MediaItem, channel: String): HlsMediaSource =
        HlsMediaSource.Factory(DefaultDataSource.Factory(context))
            .setPlaylistParserFactory(AdSkippingParserFactory(channel))
            .createMediaSource(item)

    private class AdSkippingParserFactory(private val channel: String) : HlsPlaylistParserFactory {
        private val delegate = DefaultHlsPlaylistParserFactory()
        private var sawAds = false

        override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
            filter(delegate.createPlaylistParser())

        override fun createPlaylistParser(
            multivariantPlaylist: HlsMultivariantPlaylist,
            previousMediaPlaylist: HlsMediaPlaylist?,
        ): ParsingLoadable.Parser<HlsPlaylist> =
            filter(delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))

        private fun filter(parser: ParsingLoadable.Parser<HlsPlaylist>) =
            ParsingLoadable.Parser<HlsPlaylist> { uri: Uri, input ->
                val playlist = input.bufferedReader().readText()
                val filtered = TwitchAdFilter.filter(playlist) { count ->
                    if (count > 0 && !sawAds) Log.i("TwitchHls", "$channel: skipping $count ad segments")
                    if (count == 0 && sawAds) Log.i("TwitchHls", "$channel: ad break cleared")
                    sawAds = count > 0
                }
                filtered.byteInputStream().use { parser.parse(uri, it) }
            }
    }
}
