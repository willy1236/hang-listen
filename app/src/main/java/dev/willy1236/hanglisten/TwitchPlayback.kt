package dev.willy1236.hanglisten

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.io.File
import java.io.IOException

/** Binds Twitch sources to players and owns switching between authenticated and guest HLS. */
@OptIn(UnstableApi::class)
internal class TwitchPlayback(
    context: Context,
    private val scope: CoroutineScope,
    balancesChanged: () -> Unit,
) {
    private val account = TwitchAccount.get(context)
    private val dataSource = DefaultDataSource.Factory(context)
    private val points = TwitchWatchPoints(scope, account)
    private val pointSettings = TwitchPointsSettings(File(context.noBackupFilesDir, "twitch-points-disabled"))
    private val bindings = LinkedHashMap<String, Channel>()

    init {
        scope.launch {
            points.balances.drop(1).collect {
                // A selection can change while the service is already publishing a snapshot.
                yield()
                balancesChanged()
            }
        }
        scope.launch {
            account.session.drop(1).collect { session ->
                bindings.values.toList().forEach { it.accountChanged(session) }
                updatePoints()
                balancesChanged()
            }
        }
    }

    fun attach(channel: String, player: ExoPlayer, reload: () -> Unit, changed: () -> Unit): StreamPlayback =
        Channel(channel, player, reload, changed).also { bindings[channel] = it }

    private fun updatePoints() {
        val identity = account.session.value
        val channels = bindings.values.map { channel ->
            val phase = when {
                channel.activity == StreamPlayback.Activity.OFFLINE -> TwitchWatchScheduler.Phase.OFFLINE
                identity == null || channel.authenticated !== identity -> TwitchWatchScheduler.Phase.HELD
                channel.activity == StreamPlayback.Activity.PLAYING -> TwitchWatchScheduler.Phase.PLAYING
                channel.activity == StreamPlayback.Activity.BUFFERING -> TwitchWatchScheduler.Phase.BUFFERING
                channel.activity == StreamPlayback.Activity.AD_BREAK -> TwitchWatchScheduler.Phase.AD
                else -> TwitchWatchScheduler.Phase.HELD
            }
            TwitchWatchScheduler.Channel(channel.login, pointSettings.trackingPhase(channel.login, phase))
        }
        points.update(identity, channels)
    }

    private inner class Channel(
        val login: String,
        val player: ExoPlayer,
        private val reload: () -> Unit,
        private val changed: () -> Unit,
    ) : StreamPlayback {
        var activity = StreamPlayback.Activity.RECONNECTING
            private set
        var authenticated: TwitchAccount.Session? = null
            private set
        private var hasSource = false
        private var retry: Job? = null
        override var inAd = false
            private set
        override val pointsBalance get() = points.balances.value[login]
            ?.takeIf { pointsEnabled == true && authenticated === account.session.value }
        override val pointsEnabled get() = account.session.value?.let { pointSettings.isEnabled(login) }
        override val note: String?
            get() = when {
                pointsEnabled == false -> "忠誠點數已關閉"
                hasSource && authenticated == null && account.session.value != null -> "目前匿名播放，忠誠點數暫停"
                else -> null
            }

        override fun setPointsEnabled(enabled: Boolean) {
            if (account.session.value == null) return
            try {
                if (pointSettings.setEnabled(login, enabled)) {
                    updatePoints()
                    changed()
                }
            } catch (e: IOException) {
                Log.w(TAG, "$login: could not save points setting", e)
            }
        }
        private val recovery = TwitchHls.Recovery(login) { ad ->
            if (inAd != ad) {
                inAd = ad
                changed()
            }
        }

        override suspend fun load() {
            retry?.cancel()
            val identity = account.session.value
            val signedUrl = identity?.let { resolveSigned(it) }?.takeIf { account.session.value === identity }
            if (signedUrl != null) {
                install(signedUrl, identity)
                return
            }
            val guest = checkNotNull(TwitchResolver.resolveAudioUrl(login))
            install(guest, null)
            account.session.value?.let {
                Log.i(TAG, "$login: anonymous playback; points suspended")
                retrySigned(it, waitFirst = true)
            }
        }

        private suspend fun resolveSigned(identity: TwitchAccount.Session): String? = try {
            TwitchResolver.resolveAudioUrl(login) { account.graphql(it, identity) }
        } catch (e: OfflineException) {
            throw e
        } catch (_: IOException) {
            null
        }

        private fun install(url: String, identity: TwitchAccount.Session?) {
            recovery.reset()
            authenticated = identity
            hasSource = true
            player.setMediaSource(TwitchHls.mediaSource(dataSource, StreamPlayback.hlsItem(url), login))
            updatePoints()
        }

        fun accountChanged(identity: TwitchAccount.Session?) {
            retry?.cancel()
            if (!hasSource) return
            if (identity == null) {
                if (authenticated != null) reload() else changed()
            } else if (authenticated !== identity) {
                retrySigned(identity, waitFirst = false)
                changed()
            }
        }

        private fun retrySigned(identity: TwitchAccount.Session, waitFirst: Boolean) {
            retry?.cancel()
            retry = scope.launch {
                if (waitFirst) delay(SIGNED_RETRY_MS)
                while (account.session.value === identity && authenticated !== identity) {
                    if (activity != StreamPlayback.Activity.PAUSED && activity != StreamPlayback.Activity.OFFLINE &&
                        activity != StreamPlayback.Activity.RECONNECTING
                    ) {
                        val url = try {
                            resolveSigned(identity)
                        } catch (_: OfflineException) {
                            null
                        }
                        if (url != null && account.session.value === identity) {
                            Log.i(TAG, "$login: authenticated playback restored")
                            install(url, identity)
                            player.prepare()
                            changed()
                            return@launch
                        }
                    }
                    delay(SIGNED_RETRY_MS)
                }
            }
        }

        override fun onTimeline(timeline: Timeline) = recovery.update(player, timeline)

        override fun update(activity: StreamPlayback.Activity) {
            if (this.activity == activity) return
            this.activity = activity
            if (activity == StreamPlayback.Activity.PLAYING) Log.d(TAG, "$login: audio playing")
            updatePoints()
        }

        override fun close() {
            retry?.cancel()
            if (bindings[login] === this) bindings.remove(login)
            updatePoints()
        }
    }

    private companion object {
        const val TAG = "TwitchPlayback"
        const val SIGNED_RETRY_MS = 30_000L
    }
}
