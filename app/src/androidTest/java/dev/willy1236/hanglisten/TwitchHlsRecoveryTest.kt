package dev.willy1236.hanglisten

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import java.io.IOException
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Real Media3 player against an in-memory rolling live HLS source. */
@OptIn(UnstableApi::class)
class TwitchHlsRecoveryTest : Instrumentation() {
    private var withVideo = false
    private var negativeControl = false
    private var testVault = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        withVideo = arguments?.getString("variant") == "av"
        negativeControl = arguments?.getString("skipSeek") == "true"
        testVault = arguments?.getString("vault") == "true"
        start()
    }

    override fun onStart() {
        if (testVault) {
            verifyVault()
            return
        }
        val status = Bundle()
        var result = Activity.RESULT_CANCELED
        var player: ExoPlayer? = null
        val asset = if (withVideo) "hls-av.ts" else "hls-tone.ts"
        val fixture = LiveFixture(context.assets.open(asset).use { it.readBytes() })
        val initialPlayback = CountDownLatch(1)
        val resumedPlayback = CountDownLatch(1)
        val enteredAd = CountDownLatch(1)
        val bufferedDuringAd = CountDownLatch(1)
        val playerErrors = AtomicInteger()
        val recoverySeeks = AtomicInteger()
        var cleared = false

        try {
            runOnMainSync {
                val exo = ExoPlayer.Builder(targetContext).build().also { player = it }
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .build()
                val recoveryPlayer = object : ForwardingPlayer(exo) {
                    override fun seekTo(positionMs: Long) {
                        recoverySeeks.incrementAndGet()
                        if (!negativeControl) exo.seekTo(positionMs)
                    }
                }
                val recovery = TwitchHls.Recovery("fixture") { ad ->
                    if (ad) enteredAd.countDown() else cleared = true
                }
                exo.addListener(object : Player.Listener {
                    override fun onTimelineChanged(timeline: Timeline, reason: Int) =
                        recovery.update(recoveryPlayer, timeline)

                    override fun onPlayerError(error: PlaybackException) {
                        playerErrors.incrementAndGet()
                    }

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
            val resumed = resumedPlayback.await(24, TimeUnit.SECONDS)
            if (!negativeControl) {
                check(resumed) { "The player did not resume after the 72-second gap" }
                check(recoverySeeks.get() == 1) { "Expected one seek into playable content" }
            }
            check(fixture.adRequests.get() == 0) { "An ad segment was fetched" }
            check(fixture.gapsPublished.get() == GAP_SEGMENTS)
            check(playerErrors.get() == 0) { "The player retried after a fatal error" }
            val summary = if (negativeControl) {
                "CONTROL: 72-second gap without recovery seek, resumed within 24 seconds: $resumed"
            } else {
                "PASS ($asset): 72 seconds of consecutive gaps, one recovery seek, BUFFERING -> READY/playback, 0 ad requests"
            }
            status.putString("stream", "\n$summary\n")
            result = Activity.RESULT_OK
        } catch (e: Exception) {
            status.putString("stream", "\nFAIL: ${e.message}\n")
        } finally {
            runOnMainSync { player?.release() }
            finish(result, status)
        }
    }

    private fun verifyVault() {
        val status = Bundle()
        val directory = File(targetContext.cacheDir, "twitch-vault-instrumentation").apply { mkdirs() }
        val isolated = object : ContextWrapper(targetContext) {
            override fun getNoBackupFilesDir() = directory
        }
        val vault = TwitchTokenVault(isolated)
        val legacyName = "twitch_vault_instrumentation_legacy"
        val legacy = targetContext.getSharedPreferences(legacyName, Context.MODE_PRIVATE)
        vault.clear()
        val result = try {
            check(legacy.edit().putString("token", "fixture-access").putString("refresh_token", "fixture-refresh")
                .putString("login", "fixture").putString("user_id", "123").putString("device_id", "fixture-device").commit())
            val migrated = requireNotNull(vault.restore(legacy))
            check(migrated.tokens.access == "fixture-access" && migrated.tokens.refresh == "fixture-refresh")
            check(legacy.all.keys == setOf("device_id"))
            val oldBytes = File(directory, "twitch-session").readBytes().decodeToString()
            check("fixture-access" !in oldBytes && "fixture-refresh" !in oldBytes)
            vault.write(
                TwitchTokenVault.Stored("fixture", "123", TwitchTokenSession.Tokens("new-access", "new-refresh", 123456)),
            )
            val bytes = File(directory, "twitch-session").readBytes().decodeToString()
            check(listOf("fixture-access", "fixture-refresh", "new-access", "new-refresh").none { it in bytes })
            val restored = requireNotNull(vault.restore(legacy))
            check(restored.tokens.access == "new-access" && restored.tokens.refresh == "new-refresh")
            status.putString("stream", "\nPASS: legacy plaintext removed, Android Keystore ciphertext, atomic pair replacement\n")
            Activity.RESULT_OK
        } catch (e: Exception) {
            status.putString("stream", "\nFAIL: ${e.message}\n")
            Activity.RESULT_CANCELED
        } finally {
            vault.clear()
            targetContext.deleteSharedPreferences(legacyName)
            directory.delete()
        }
        finish(result, status)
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
            val first = if (elapsed >= 17_000) {
                (1 + (elapsed - 17_000) / 2_000).toInt().coerceAtMost(6)
            } else 0
            return buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-VERSION:6")
                appendLine("#EXT-X-TARGETDURATION:2")
                appendLine("#EXT-X-MEDIA-SEQUENCE:${1 + first}")
                appendLine("#EXT-X-DISCONTINUITY-SEQUENCE:$first")
                for (index in first until 6) segment("before", index, "live")
                repeat(ads) { segment("ad", it, "Amazon|fixture", discontinuity = it == 0) }
                if (elapsed >= 15_000) {
                    repeat(3 + ((elapsed - 15_000) / 2_000).toInt()) { segment("after", it, "live") }
                }
            }
        }

        private fun StringBuilder.segment(prefix: String, number: Int, title: String, discontinuity: Boolean = true) {
            if (discontinuity) appendLine("#EXT-X-DISCONTINUITY")
            appendLine("#EXTINF:2.0,$title")
            appendLine("$prefix-$number.ts")
        }
    }

    private companion object {
        const val GAP_SEGMENTS = 36
    }
}
