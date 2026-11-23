package dev.willy1236.hanglisten

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal object TwitchHttp {
    const val TV_CLIENT_ID = "ue6666qo983tsx6so1t0vnawi233wa"
    private const val WEB_CLIENT_ID = "kimne78kx3ncx6brgo4mv6wki5h1ko"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
    private const val TV_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 7.1; Smart Box C1) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/108.0.0.0 Safari/537.36"
    private const val REQUEST_DEADLINE_MS = 18_000L
    private val requests = Executors.newFixedThreadPool(8) { runnable ->
        Thread(runnable, "TwitchHttp").apply { isDaemon = true }
    }

    fun tvHeaders(deviceId: String): Map<String, String> =
        mapOf("User-Agent" to TV_USER_AGENT, "X-Device-Id" to deviceId)

    class Response(val code: Int, val body: String) {
        val success get() = code in 200..299
        fun json() = JSONObject(body)
    }

    suspend fun graphql(payload: JSONObject, token: String? = null, deviceId: String = ""): JSONObject {
        val operation = payload.getString("operationName")
        val response = request(
            "https://gql.twitch.tv/gql",
            "application/json",
            payload.toString(),
            if (token == null) mapOf("Client-ID" to WEB_CLIENT_ID) else tvHeaders(deviceId) + mapOf(
                "Client-ID" to TV_CLIENT_ID,
                "Authorization" to "OAuth $token",
            ),
        )
        if (response.code == 401 && token != null) throw TwitchTokenSession.AuthRejected()
        if (!response.success) throw IOException("$operation HTTP ${response.code}")
        val json = try {
            response.json()
        } catch (e: org.json.JSONException) {
            throw IOException("$operation 回應格式錯誤", e)
        }
        val errors = json.optJSONArray("errors")
        if (errors != null && errors.length() > 0) {
            for (index in 0 until errors.length()) {
                val error = errors.optJSONObject(index) ?: continue
                val code = error.optJSONObject("extensions")?.optString("code").orEmpty()
                val message = error.optString("message")
                if (token != null && (
                    code.equals("UNAUTHENTICATED", ignoreCase = true) ||
                        message.equals("unauthorized", ignoreCase = true) ||
                        message.equals("authentication required", ignoreCase = true) ||
                        message.contains("invalid oauth token", ignoreCase = true)
                    )
                ) throw TwitchTokenSession.AuthRejected()
            }
            throw IOException("$operation GraphQL error")
        }
        return json.optJSONObject("data") ?: throw IOException("$operation 缺少資料")
    }

    suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): Response = request(
        url,
        "application/x-www-form-urlencoded",
        form.entries.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
        },
        headers,
    )

    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        deadlineMs: Long = REQUEST_DEADLINE_MS,
    ): Response = request(url, null, null, headers, deadlineMs)

    private suspend fun request(
        url: String,
        contentType: String?,
        body: String?,
        headers: Map<String, String>,
        deadlineMs: Long = REQUEST_DEADLINE_MS,
    ): Response = withTimeoutOrNull(deadlineMs) {
        suspendCancellableCoroutine { continuation ->
            val active = AtomicReference<HttpURLConnection>()
            val future = requests.submit {
                if (!continuation.isActive) return@submit
                try {
                    val endpoint = URL(url)
                    val connection = (endpoint.openConnection() as HttpURLConnection).also(active::set)
                    try {
                        if (!continuation.isActive) return@submit
                        // Keep Usher's redirect behavior. OAuth requests never follow redirects.
                        connection.instanceFollowRedirects = body == null && endpoint.host == "usher.ttvnw.net"
                        connection.connectTimeout = 10_000
                        connection.readTimeout = 10_000
                        connection.setRequestProperty("User-Agent", USER_AGENT)
                        headers.forEach(connection::setRequestProperty)
                        if (body != null) {
                            connection.requestMethod = "POST"
                            connection.doOutput = true
                            connection.setRequestProperty("Content-Type", contentType)
                            connection.outputStream.use { it.write(body.encodeToByteArray()) }
                        }
                        val code = connection.responseCode
                        val stream = if (code >= 400) connection.errorStream else connection.inputStream
                        val response = Response(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
                        continuation.resume(response)
                    } finally {
                        active.compareAndSet(connection, null)
                        connection.disconnect()
                    }
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
            continuation.invokeOnCancellation {
                future.cancel(true)
                // disconnect may wait on a socket and must never block the player's main thread.
                active.get()?.let { connection ->
                    CoroutineScope(Dispatchers.IO).launch { connection.disconnect() }
                }
            }
        }
    } ?: throw SocketTimeoutException("Twitch request deadline exceeded")
}
