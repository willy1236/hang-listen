package dev.willy1236.hanglisten

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** One clock for all selected channels. Only audible signed-in playback adds watch time. */
internal class TwitchWatchScheduler(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val onSelectionChanged: (Set<String>) -> Unit = {},
    private val report: suspend (String, Permit) -> Unit,
) {
    enum class Phase { PLAYING, BUFFERING, AD, HELD, OFFLINE }
    data class Channel(val login: String, val phase: Phase)

    class Permit internal constructor(
        val active: () -> Boolean,
        val spendMinute: () -> Boolean,
        val newBroadcast: () -> Unit,
    )

    private class Track {
        var phase = Phase.HELD
        var bufferingSince: Long? = null
        var startedAt: Long? = null
        var elapsed = 0L
        var nextAttempt = 0L
        var request: Job? = null

        fun watched(now: Long): Long =
            (elapsed + (startedAt?.let { now - it } ?: 0L)).coerceIn(0, 2 * MINUTE)

        fun stopClock(now: Long) {
            elapsed = watched(now)
            startedAt = null
            request?.cancel()
        }
    }

    private val tracks = mutableMapOf<String, Track>()
    private var ordered = emptyList<Channel>()
    private var selected = emptySet<String>()
    private var wakeup: Job? = null

    fun update(channels: List<Channel>) {
        if (ordered == channels) return
        ordered = channels
        val now = clock()
        val relevant = channels.filter { it.phase != Phase.OFFLINE }.mapTo(mutableSetOf()) { it.login }
        for (login in tracks.keys.toList()) {
            if (login !in relevant) tracks.remove(login)?.request?.cancel()
        }
        for (channel in channels) {
            if (channel.phase == Phase.OFFLINE) continue
            val track = tracks.getOrPut(channel.login, ::Track)
            if (channel.phase == track.phase) continue
            track.phase = channel.phase
            track.bufferingSince = now.takeIf { channel.phase == Phase.BUFFERING }
        }
        reconcile()
    }

    private fun reconcile() {
        wakeup?.cancel()
        val now = clock()
        val eligible = ordered.mapNotNull { channel ->
            val track = tracks[channel.login] ?: return@mapNotNull null
            val retainsSlot = when (track.phase) {
                Phase.PLAYING, Phase.AD -> true
                Phase.BUFFERING -> now < checkNotNull(track.bufferingSince) + BUFFER_GRACE
                else -> false
            }
            channel.login.takeIf { retainsSlot }
        }.take(2).toSet()
        if (selected != eligible) {
            selected = eligible
            onSelectionChanged(eligible)
        }

        var next = Long.MAX_VALUE
        for ((login, track) in tracks) {
            val bufferEnd = track.bufferingSince?.plus(BUFFER_GRACE)
            if (bufferEnd != null && bufferEnd > now) next = minOf(next, bufferEnd)
            if (login !in eligible || track.phase != Phase.PLAYING) {
                if (track.startedAt != null) track.stopClock(now)
                continue
            }

            if (track.startedAt == null) track.startedAt = now
            if (track.request != null) continue
            val due = maxOf(now + (MINUTE - track.watched(now)).coerceAtLeast(0), track.nextAttempt)
            if (due <= now) startRequest(login, track, now)
            else next = minOf(next, due)
        }

        wakeup = if (next == Long.MAX_VALUE) null else scope.launch {
            delay((next - clock()).coerceAtLeast(1))
            wakeup = null
            reconcile()
        }
    }

    private fun startRequest(login: String, track: Track, now: Long) {
        track.nextAttempt = now + FAILED_ATTEMPT_RETRY
        lateinit var job: Job
        fun active() = job.isActive && tracks[login] === track && track.startedAt != null
        var spent = false
        val permit = Permit(
            active = ::active,
            spendMinute = {
                val time = clock()
                val watched = track.watched(time)
                if (spent || !active() || watched < MINUTE) false else {
                    spent = true
                    track.elapsed = watched - MINUTE
                    track.startedAt = time
                    true
                }
            },
            newBroadcast = {
                if (active()) {
                    track.elapsed = 0
                    track.startedAt = clock()
                }
            },
        )
        job = scope.launch(start = CoroutineStart.LAZY) {
            yield()
            if (active()) report(login, permit)
        }
        track.request = job
        job.invokeOnCompletion {
            scope.launch {
                yield()
                if (tracks[login] === track && track.request === job) {
                    track.request = null
                    reconcile()
                }
            }
        }
        job.start()
    }

    private companion object {
        const val MINUTE = 60_000L
        const val BUFFER_GRACE = 15_000L
        const val FAILED_ATTEMPT_RETRY = 10_000L
    }
}
