package dev.willy1236.hanglisten

import android.net.Uri
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import kotlin.random.Random

/**
 * 把 Twitch 頻道轉成「只有音訊」的 HLS 播放清單網址。
 *
 * 流程：GQL PlaybackAccessToken 取 token/sig → usher 主播放清單 → 挑出 audio_only 變體。
 * 直接播 audio_only 的媒體播放清單，而不是丟主清單給 ExoPlayer，
 * 因為 ExoPlayer 的 HLS 在同時有影像變體時會把純音訊變體濾掉。
 *
 * 注意：這是 Twitch 網頁播放器用的非官方介面，Twitch 改版就可能失效。
 */
object TwitchResolver {

    private const val QUERY =
        "query PlaybackAccessToken_Template(\$login: String!, \$isLive: Boolean!, \$vodID: ID!, " +
            "\$isVod: Boolean!, \$playerType: String!) { " +
            "streamPlaybackAccessToken(channelName: \$login, params: {platform: \"web\", " +
            "playerBackend: \"mediaplayer\", playerType: \$playerType}) @include(if: \$isLive) " +
            "{ value signature __typename } " +
            "videoPlaybackAccessToken(id: \$vodID, params: {platform: \"web\", " +
            "playerBackend: \"mediaplayer\", playerType: \$playerType}) @include(if: \$isVod) " +
            "{ value signature __typename } }"

    private val LOGIN_RE = Regex("^[a-z0-9_]{3,25}$")
    private val BANDWIDTH_RE = Regex("BANDWIDTH=(\\d+)")

    /** 接受 `shroud`、`twitch.tv/shroud`、`https://www.twitch.tv/shroud?foo` 這幾種寫法。 */
    fun normalizeChannel(input: String): String? {
        val trimmed = input.trim().trimEnd('/')
        val name = trimmed
            .substringAfter("twitch.tv/", trimmed)
            .substringBefore('?')
            .substringBefore('/')
            .lowercase()
        return name.takeIf { LOGIN_RE.matches(it) }
    }

    internal suspend fun resolveAudioUrl(
        channel: String,
        graphql: (suspend (JSONObject) -> JSONObject?)? = null,
    ): String? {
        val request = accessTokenRequest(channel)
        val data = (if (graphql == null) TwitchHttp.graphql(request) else graphql(request)) ?: return null
        val access = data.optJSONObject("streamPlaybackAccessToken")
            ?: throw IOException("找不到頻道 $channel")
        val token = access.optString("value")
        val sig = access.optString("signature")
        if (token.isBlank() || sig.isBlank()) throw IOException("缺少 Twitch 播放憑證")

        val usherUrl = Uri.parse("https://usher.ttvnw.net/api/channel/hls/$channel.m3u8")
            .buildUpon()
            .appendQueryParameter("token", token)
            .appendQueryParameter("sig", sig)
            .appendQueryParameter("allow_source", "true")
            .appendQueryParameter("allow_audio_only", "true")
            .appendQueryParameter("fast_bread", "true")
            .appendQueryParameter("player_backend", "mediaplayer")
            .appendQueryParameter("playlist_include_framerate", "true")
            .appendQueryParameter("supported_codecs", "avc1")
            .appendQueryParameter("p", Random.nextInt(1_000_000, 9_999_999).toString())
            .build()
            .toString()

        val response = TwitchHttp.get(usherUrl)
        if (response.code == 404) throw OfflineException("$channel 目前沒有開台")
        if (!response.success) throw IOException("usher HTTP ${response.code}")
        return pickAudioOnly(response.body, usherUrl)
    }

    private fun accessTokenRequest(channel: String): JSONObject =
        JSONObject()
            .put("operationName", "PlaybackAccessToken_Template")
            .put("query", QUERY)
            .put(
                "variables",
                JSONObject()
                    .put("isLive", true)
                    .put("login", channel)
                    .put("isVod", false)
                    .put("vodID", "")
                    .put("playerType", "site"),
            )

    /** 優先挑 audio_only；沒有的話退而求其次挑頻寬最低的變體。 */
    private fun pickAudioOnly(master: String, baseUrl: String): String {
        val lines = master.lines()
        var fallback: Pair<Long, String>? = null

        for (i in lines.indices) {
            val line = lines[i]
            if (!line.startsWith("#EXT-X-STREAM-INF")) continue
            val uri = lines.asSequence()
                .drop(i + 1)
                .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                ?: continue

            if (line.contains("audio_only") || line.contains("IVS-NAME=\"audio\"")) {
                return URI(baseUrl).resolve(uri.trim()).toString()
            }

            val bandwidth = BANDWIDTH_RE.find(line)?.groupValues?.get(1)?.toLongOrNull() ?: Long.MAX_VALUE
            if (fallback == null || bandwidth < fallback.first) fallback = bandwidth to uri.trim()
        }

        val chosen = fallback?.second ?: throw IOException("播放清單裡沒有可用的串流")
        return URI(baseUrl).resolve(chosen).toString()
    }
}
