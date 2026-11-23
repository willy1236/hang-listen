package dev.willy1236.hanglisten

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal object TwitchHttp {
    const val TV_CLIENT_ID = "ue6666qo983tsx6so1t0vnawi233wa"
    private const val WEB_CLIENT_ID = "kimne78kx3ncx6brgo4mv6wki5h1ko"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

    class AuthRejected : IOException("Twitch 登入已失效")

    data class Response(val code: Int, val body: String) {
        val success get() = code in 200..299
        fun json() = JSONObject(body)
    }

    suspend fun graphql(payload: JSONObject, credential: TwitchAccount.Credential? = null): JSONObject {
        val operation = payload.getString("operationName")
        val response = request(
            "https://gql.twitch.tv/gql",
            "application/json",
            payload.toString(),
            if (credential == null) mapOf("Client-ID" to WEB_CLIENT_ID) else mapOf(
                "Client-ID" to TV_CLIENT_ID,
                "Authorization" to "OAuth ${credential.token}",
                "X-Device-Id" to credential.deviceId,
            ),
        )
        if (response.code == 401 && credential != null) throw AuthRejected()
        if (!response.success) throw IOException("$operation HTTP ${response.code}")
        val json = response.json()
        val errors = json.optJSONArray("errors")
        if (errors != null && errors.length() > 0) {
            for (index in 0 until errors.length()) {
                val error = errors.optJSONObject(index) ?: continue
                val code = error.optJSONObject("extensions")?.optString("code").orEmpty()
                val message = error.optString("message")
                if (credential != null && (
                    code.equals("UNAUTHENTICATED", ignoreCase = true) ||
                        message.equals("unauthorized", ignoreCase = true) ||
                        message.equals("authentication required", ignoreCase = true) ||
                        message.contains("invalid oauth token", ignoreCase = true)
                    )
                ) throw AuthRejected()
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

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): Response =
        request(url, null, null, headers)

    private suspend fun request(
        url: String,
        contentType: String?,
        body: String?,
        headers: Map<String, String>,
    ): Response = withContext(Dispatchers.IO) {
        val endpoint = URL(url)
        val connection = endpoint.openConnection() as HttpURLConnection
        try {
            // Retain Usher's redirect behavior without forwarding OAuth headers on redirects.
            connection.instanceFollowRedirects = body == null && endpoint.host == "usher.ttvnw.net"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("User-Agent", USER_AGENT)
            headers.forEach(connection::setRequestProperty)
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            Response(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }
}
