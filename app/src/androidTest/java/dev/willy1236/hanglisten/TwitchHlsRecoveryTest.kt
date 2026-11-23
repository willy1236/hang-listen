package dev.willy1236.hanglisten

import android.app.Activity
import android.app.Instrumentation
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Real Media3 player against an in-memory rolling live HLS source. */
@OptIn(UnstableApi::class)
class TwitchHlsRecoveryTest : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val status = Bundle()
        var player: ExoPlayer? = null
        val audio = context.assets.open("hls-tone.ts").use { it.readBytes() }
        val fixture = LiveFixture(audio)
        val initialPlayback = CountDownLatch(1)
        val resumedPlayback = CountDownLatch(1)
        val enteredAd = CountDownLatch(1)
        val bufferedDuringAd = CountDownLatch(1)
        var cleared = false

        try {
            runOnMainSync {
                val exo = ExoPlayer.Builder(targetContext).build().also { player = it }
                val recovery = TwitchHls.Recovery { ad ->
                    if (ad) enteredAd.countDown() else cleared = true
                }
                exo.addListener(object : Player.Listener {
                    override fun onTimelineChanged(timeline: Timeline, reason: Int) =
                        recovery.update(exo, timeline)

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_BUFFERING && enteredAd.count == 0L && !cleared) {
                            bufferedDuringAd.countDown()
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (!isPlaying) return
                        if (enteredAd.count > 0) initialPlayback.countDown()
                        else if (cleared) resumedPlayback.countDown()
                    }
                })
                val item = MediaItem.fromUri("https://fixture.invalid/live.m3u8")
                exo.setMediaSource(TwitchHls.mediaSource(fixture.factory, item, "fixture"))
                exo.prepare()
                exo.play()
            }
            check(initialPlayback.await(16, TimeUnit.SECONDS)) { "Initial content did not play" }
            fixture.adStarted.set(SystemClock.elapsedRealtime())
            check(enteredAd.await(12, TimeUnit.SECONDS)) { "The fixture did not enter the ad break" }
            check(bufferedDuringAd.await(24, TimeUnit.SECONDS)) { "The player did not buffer during the ad" }
            check(resumedPlayback.await(24, TimeUnit.SECONDS)) { "The player did not resume after the 72-second gap" }
            check(fixture.adRequests.get() == 0) { "An ad segment was fetched" }
            check(fixture.gapsPublished.get() == GAP_SEGMENTS)
            status.putString("stream", "\nPASS: 72 seconds of consecutive gaps, BUFFERING -> READY/playback, 0 ad requests\n")
            finish(Activity.RESULT_OK, status)
        } catch (e: Exception) {
            status.putString("stream", "\nFAIL: ${e.message}\n")
            finish(Activity.RESULT_CANCELED, status)
        } finally {
            runOnMainSync { player?.release() }
        }
    }

    private class LiveFixture(private val audio: ByteArray) {
        val adStarted = AtomicLong(0)
        val adRequests = AtomicInteger(0)
        val gapsPublished = AtomicInteger(0)

        val factory = DataSource.Factory {
            object : DataSource {
                private var delegate: ByteArrayDataSource? = null

                override fun open(dataSpec: DataSpec): Long {
                    val path = dataSpec.uri.lastPathSegment.orEmpty()
                    val bytes = when {
                        path == "live.m3u8" -> playlist().toByteArray()
                        path.startsWith("ad-") -> {
                            adRequests.incrementAndGet()
                            throw IOException("Unexpected ad segment load")
                        }
                        else -> audio
                    }
                    return ByteArrayDataSource(bytes).also { delegate = it }.open(dataSpec)
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    checkNotNull(delegate).read(buffer, offset, length)
                override fun getUri(): Uri? = delegate?.uri
                override fun addTransferListener(transferListener: TransferListener) = Unit
                override fun close() { delegate?.close() }
            }
        }

        private fun playlist(): String {
            val start = adStarted.get()
            val elapsed = if (start == 0L) 0L else SystemClock.elapsedRealtime() - start
            // Publish a 72-second media interval quickly, then leave the player time to fill its
            // default 50-second buffer with gaps before publishing the first usable chunk.
            val ads = (elapsed / 280).toInt().coerceIn(0, GAP_SEGMENTS)
            gapsPublished.set(ads)
            return buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-VERSION:6")
                appendLine("#EXT-X-TARGETDURATION:2")
                appendLine("#EXT-X-MEDIA-SEQUENCE:1")
                repeat(6) { segment("before", it, "live") }
                repeat(ads) { segment("ad", it, "Amazon|fixture") }
                if (elapsed >= 15_000) {
                    repeat(3 + ((elapsed - 15_000) / 2_000).toInt()) { segment("after", it, "live") }
                }
            }
        }

        private fun StringBuilder.segment(prefix: String, number: Int, title: String) {
            appendLine("#EXT-X-DISCONTINUITY")
            appendLine("#EXTINF:2.0,$title")
            appendLine("$prefix-$number.ts")
        }
    }

    private companion object {
        const val GAP_SEGMENTS = 36
    }
}
