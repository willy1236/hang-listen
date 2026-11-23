package dev.willy1236.hanglisten

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.Base64

/** Scoped to PlaybackService. Takes playlist order and authenticated playback phases from TwitchPlayback. */
internal class TwitchWatchPoints(scope: CoroutineScope, private val account: TwitchAccount) {
    private class Broadcast {
        var id: String? = null
        val claimed = LinkedHashSet<String>()
    }

    private val broadcasts = mutableMapOf<String, Broadcast>()
    private var cachedSpade: Pair<String, Long>? = null
    private var currentSession: TwitchAccount.Session? = null
    private val scheduler = TwitchWatchScheduler(scope, SystemClock::elapsedRealtime, ::report)

    fun update(session: TwitchAccount.Session?, channels: List<TwitchWatchScheduler.Channel>) {
        if (currentSession !== session) {
            scheduler.update(emptyList())
            broadcasts.clear()
            currentSession = session
        }
        if (session == null) return

        val watching = channels.filter { it.phase != TwitchWatchScheduler.Phase.OFFLINE }
            .mapTo(mutableSetOf()) { it.login }
        broadcasts.keys.retainAll(watching)
        scheduler.update(channels)
    }

    private suspend fun report(channel: String, permit: TwitchWatchScheduler.Permit) {
        val session = currentSession ?: return
        val user = try {
            gql(
                session,
                "VideoPlayerStreamInfoOverlayChannel",
                "198492e0857f6aedead9665c81c5a06d67b25b58034649687124083ff288597d",
                JSONObject().put("channel", channel),
            )?.optJSONObject("user") ?: return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFailure(channel, "stream lookup", e)
            return
        }
        val broadcastId = user.optJSONObject("stream")?.optString("id")?.takeIf(String::isNotBlank) ?: return
        val channelId = user.optString("id").takeIf(String::isNotBlank) ?: return
        if (!permit.active()) return
        val watched = broadcasts.getOrPut(channel, ::Broadcast)
        val changed = watched.id != null && watched.id != broadcastId
        watched.id = broadcastId
        if (changed) {
            permit.newBroadcast()
            return
        }

        try {
            val spade = resolveSpade(channel)
            val event = JSONObject().put("event", "minute-watched").put(
                "properties",
                JSONObject()
                    .put("channel_id", channelId)
                    .put("broadcast_id", broadcastId)
                    .put("player", "site")
                    .put("user_id", session.userId)
                    .put("live", true)
                    .put("channel", channel),
            )
            val events = JSONArray().put(event).toString().encodeToByteArray()
            val payload = Base64.getEncoder().encodeToString(events)
            // Consume one minute at the send boundary. An interrupted read cannot double-send
            // that minute if Twitch has already seen its request.
            if (!permit.spendMinute()) return
            val response = TwitchHttp.postForm(spade, mapOf("data" to payload))
            if (response.code == 204) {
                Log.d(TAG, "$channel: watch event HTTP 204")
            } else {
                cachedSpade = null
                Log.w(TAG, "$channel: watch event HTTP ${response.code}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFailure(channel, "watch event", e)
        }

        if (!permit.active()) return
        try {
            claimBonus(channel, channelId, session, watched, permit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logFailure(channel, "bonus check", e)
        }
    }

    private suspend fun claimBonus(
        channel: String,
        channelId: String,
        session: TwitchAccount.Session,
        watched: Broadcast,
        permit: TwitchWatchScheduler.Permit,
    ) {
        val data = gql(
            session,
            "ChannelPointsContext",
            "7fe050e3761eb2cf258d70ee1a21cbd76fa8cf3d7e7b12fc437e7029d446b5e3",
            JSONObject().put("channelLogin", channel),
        )
        val claim = data?.optJSONObject("community")?.optJSONObject("channel")?.optJSONObject("self")
            ?.optJSONObject("communityPoints")?.optJSONObject("availableClaim")?.optString("id")
            ?.takeIf(String::isNotBlank) ?: return
        if (claim in watched.claimed || !permit.active()) return
        val result = gql(
            session,
            "ClaimCommunityPoints",
            "46aaeebe02c99afdf4fc97c7c0cba964124bf6b0af229395f1f6d1feed05b3d0",
            JSONObject().put("input", JSONObject().put("channelID", channelId).put("claimID", claim)),
        )?.optJSONObject("claimCommunityPoints")
        if (result == null || !result.isNull("error")) throw IOException("bonus claim rejected")
        // Retain confirmed IDs across pause and ranking changes. If the outcome was uncertain,
        // re-query availability first and only retry that same server-issued claim ID.
        watched.claimed.add(claim)
        if (watched.claimed.size > 64) watched.claimed.remove(watched.claimed.first())
        Log.i(TAG, "$channel: bonus claimed")
    }

    private suspend fun resolveSpade(channel: String): String {
        cachedSpade?.let { (url, expiry) -> if (SystemClock.elapsedRealtime() < expiry) return url }
        val headers = mapOf("User-Agent" to DESKTOP_USER_AGENT)
        val page = TwitchHttp.get("https://www.twitch.tv/$channel", headers)
        if (!page.success) throw IOException("Twitch channel page HTTP ${page.code}")
        val settings = SETTINGS_URL.find(page.body)?.value ?: throw IOException("Twitch settings URL missing")
        val script = TwitchHttp.get(settings, headers)
        if (!script.success) throw IOException("Twitch settings HTTP ${script.code}")
        val url = SPADE_URL.find(script.body)?.groupValues?.get(1)
            ?: throw IOException("Twitch spade URL missing")
        val endpoint = URI(url)
        if (endpoint.scheme != "https" || endpoint.host != "spade.twitch.tv") {
            throw IOException("Unrecognized Twitch spade endpoint")
        }
        cachedSpade = url to (SystemClock.elapsedRealtime() + 3_600_000L)
        return url
    }

    private suspend fun gql(
        session: TwitchAccount.Session,
        operation: String,
        hash: String,
        variables: JSONObject,
    ): JSONObject? = account.graphql(
        JSONObject().put("operationName", operation)
            .put("variables", variables)
            .put("extensions", JSONObject().put(
                "persistedQuery", JSONObject().put("version", 1).put("sha256Hash", hash),
            )),
        session,
    )

    private fun logFailure(channel: String, operation: String, error: Exception) {
        Log.w(TAG, "$channel: $operation failed (${error.javaClass.simpleName})")
    }

    private companion object {
        const val TAG = "TwitchWatchPoints"
        const val DESKTOP_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64; rv:130.0) Gecko/20100101 Firefox/130.0"
        val SETTINGS_URL = Regex("""https://(?:static\.twitchcdn\.net|assets\.twitch\.tv)/config/settings[^"'\s<>?]*\.js""")
        val SPADE_URL = Regex(""""spade_url"\s*:\s*"([^"]+)"""")
    }
}
