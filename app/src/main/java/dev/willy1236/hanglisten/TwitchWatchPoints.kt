package dev.willy1236.hanglisten

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.Base64

/** Scoped to PlaybackService. Call with the Twitch channels currently playing in list order. */
internal class TwitchWatchPoints(scope: CoroutineScope, private val account: TwitchAccount) {
    private val playing = MutableStateFlow<List<String>>(emptyList())
    private var cachedSpade: Pair<String, Long>? = null

    init {
        scope.launch {
            // Keep existing timers when a different channel starts or stops playing.
            account.credential.collectLatest { credential ->
                if (credential == null) return@collectLatest
                coroutineScope {
                    val jobs = mutableMapOf<String, Job>()
                    playing.collect { channels ->
                        for (channel in jobs.keys.toList()) {
                            if (channel !in channels) jobs.remove(channel)?.cancel()
                        }
                        for (channel in channels) {
                            jobs.getOrPut(channel) { launch { track(channel, credential) } }
                        }
                    }
                }
            }
        }
    }

    fun updatePlaying(channels: List<String>) {
        playing.value = channels.take(2)
    }

    private suspend fun track(channel: String, credential: TwitchAccount.Credential) = coroutineScope {
        var lastClaim: String? = null
        while (isActive && account.credential.value === credential) {
            delay(WATCH_INTERVAL_MS)
            var channelId: String? = null
            try {
                val data = gql(
                    credential,
                    "VideoPlayerStreamInfoOverlayChannel",
                    "198492e0857f6aedead9665c81c5a06d67b25b58034649687124083ff288597d",
                    JSONObject().put("channel", channel),
                )
                val user = data.optJSONObject("user") ?: continue
                val stream = user.optJSONObject("stream") ?: continue
                channelId = user.getString("id")
                val spade = resolveSpade(channel)
                if (!isStillWatching(channel, credential)) return@coroutineScope
                val event = JSONObject().put("event", "minute-watched").put(
                    "properties",
                    JSONObject()
                        .put("channel_id", channelId)
                        .put("broadcast_id", stream.getString("id"))
                        .put("player", "site")
                        .put("user_id", credential.userId)
                        .put("live", true)
                        .put("channel", channel),
                )
                val payload = Base64.getEncoder().encodeToString(JSONArray().put(event).toString().toByteArray())
                val response = TwitchHttp.postForm(spade, mapOf("data" to payload))
                if (!response.success) {
                    cachedSpade = null
                    throw IOException("spade HTTP ${response.code}")
                }
                Log.d(TAG, "$channel: watch event accepted (HTTP ${response.code})")
            } catch (e: TwitchHttp.AuthRejected) {
                account.reject(credential)
                return@coroutineScope
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure(channel, "watch event", e)
            }

            if (!isStillWatching(channel, credential)) return@coroutineScope
            try {
                val data = gql(
                    credential,
                    "ChannelPointsContext",
                    "7fe050e3761eb2cf258d70ee1a21cbd76fa8cf3d7e7b12fc437e7029d446b5e3",
                    JSONObject().put("channelLogin", channel),
                )
                val pointsChannel = data.optJSONObject("community")?.optJSONObject("channel") ?: continue
                val points = pointsChannel.optJSONObject("self")?.optJSONObject("communityPoints") ?: continue
                val claim = points.optJSONObject("availableClaim")?.getString("id") ?: continue
                if (claim == lastClaim || !isStillWatching(channel, credential)) continue

                val claimed = gql(
                    credential,
                    "ClaimCommunityPoints",
                    "46aaeebe02c99afdf4fc97c7c0cba964124bf6b0af229395f1f6d1feed05b3d0",
                    JSONObject().put(
                        "input",
                        JSONObject()
                            .put("channelID", channelId ?: pointsChannel.getString("id"))
                            .put("claimID", claim),
                    ),
                ).optJSONObject("claimCommunityPoints")
                if (claimed == null || !claimed.isNull("error")) throw IOException("bonus claim rejected")
                lastClaim = claim
                Log.i(TAG, "$channel: bonus claimed")
            } catch (e: TwitchHttp.AuthRejected) {
                account.reject(credential)
                return@coroutineScope
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure(channel, "bonus check", e)
            }
        }
    }

    private fun isStillWatching(channel: String, credential: TwitchAccount.Credential): Boolean =
        channel in playing.value && account.credential.value === credential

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
        credential: TwitchAccount.Credential,
        operation: String,
        hash: String,
        variables: JSONObject,
    ): JSONObject = TwitchHttp.graphql(
        JSONObject().put("operationName", operation)
            .put("variables", variables)
            .put("extensions", JSONObject().put(
                "persistedQuery", JSONObject().put("version", 1).put("sha256Hash", hash),
            )),
        credential,
    )

    private fun logFailure(channel: String, operation: String, error: Exception) {
        Log.w(TAG, "$channel: $operation failed (${error.javaClass.simpleName})")
    }

    private companion object {
        const val TAG = "TwitchWatchPoints"
        const val WATCH_INTERVAL_MS = 60_000L
        const val DESKTOP_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64; rv:130.0) Gecko/20100101 Firefox/130.0"
        val SETTINGS_URL = Regex("""https://(?:static\.twitchcdn\.net|assets\.twitch\.tv)/config/settings[^"'\s<>?]*\.js""")
        val SPADE_URL = Regex(""""spade_url"\s*:\s*"([^"]+)"""")
    }
}
