package dev.willy1236.hanglisten

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** Manages sign-in and request authorization across Activity and Service lifecycles. */
internal class TwitchAccount private constructor(context: Context) {
    data class State(
        val login: String? = null,
        val requestingCode: Boolean = false,
        val code: String? = null,
        val message: String? = null,
    )

    /** Identity of one sign-in. It survives access/refresh token rotation. */
    class Session(val login: String, val userId: String)

    private class Active(val session: Session, val tokens: TwitchTokenSession)

    private val prefs = context.getSharedPreferences("twitch_account", Context.MODE_PRIVATE)
    private val vault = TwitchTokenVault(context)
    private val pointHistory = TwitchPointsHistory(File(context.noBackupFilesDir, "twitch-points-history"))
    val pointRecords = pointHistory.records
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val deviceId = prefs.getString("device_id", null)
        ?: UUID.randomUUID().toString().replace("-", "").also {
            prefs.edit().putString("device_id", it).apply()
        }
    private val headers = TwitchHttp.tvHeaders(deviceId)
    private val client = mapOf("client_id" to TwitchHttp.TV_CLIENT_ID)
    private val _session = MutableStateFlow<Session?>(null)
    val session = _session.asStateFlow()
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private var active: Active? = null
    private var signInJob: Job? = null
    private var validationJob: Job? = null

    init {
        restore()
    }

    suspend fun graphql(payload: JSONObject, expected: Session): JSONObject? {
        val current = active?.takeIf { it.session === expected } ?: return null
        return current.tokens.authenticated { access -> TwitchHttp.graphql(payload, access, deviceId) }
            ?.takeIf { active === current }
    }

    fun signIn() {
        if (active != null || signInJob?.isActive == true) return
        _state.value = State(requestingCode = true)
        signInJob = scope.launch {
            try {
                val tokens = authorizeDevice()
                val identity = validate(tokens.access)
                if (identity.expiresIn >= 0) {
                    tokens.expiresAt = TwitchTokenSession.expiry(System.currentTimeMillis(), identity.expiresIn)
                }
                val restored = TwitchTokenVault.Stored(identity.login, identity.userId, tokens)
                vault.write(restored)
                install(restored, TwitchTokenSession.delayUntilCheck(System.currentTimeMillis(), tokens.expiresAt))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignInFailure) {
                _state.value = State(message = e.message)
            } catch (e: Exception) {
                Log.w(TAG, "Device authorization failed (${e.javaClass.simpleName})")
                _state.value = State(message = "Twitch 登入失敗，請稍後再試")
            }
        }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        if (active == null) _state.value = State()
    }

    fun signOut() {
        cancelSignIn()
        clear(null)
    }

    fun clearPointRecords(): Boolean = try {
        pointHistory.clear()
        true
    } catch (e: IOException) {
        Log.w(TAG, "Could not clear Twitch points records", e)
        false
    }

    fun recordPointEvent(expected: Session, channel: String, name: String, event: TwitchPointEvent) {
        if (active?.session !== expected) return
        try {
            pointHistory.record(channel, name, event)
        } catch (e: IOException) {
            Log.w(TAG, "Could not save Twitch points record", e)
        }
    }

    private fun restore() {
        try {
            val saved = vault.restore(prefs)
            if (saved != null) install(saved, firstCheckInMs = 0)
        } catch (e: IOException) {
            vault.clear()
            _state.value = State(message = "無法讀取 Twitch 登入資料，請重新登入")
            Log.w(TAG, "Stored Twitch authorization could not be restored")
        }
    }

    private fun install(stored: TwitchTokenVault.Stored, firstCheckInMs: Long) {
        val identity = Session(stored.login, stored.userId)
        try {
            pointHistory.open(identity.userId)
        } catch (e: IOException) {
            Log.w(TAG, "Could not restore Twitch points records", e)
        }
        val tokens = TwitchTokenSession(
            scope, stored.tokens,
            clock = System::currentTimeMillis,
            rotate = ::refresh,
            persist = { pair -> vault.write(TwitchTokenVault.Stored(identity.login, identity.userId, pair)) },
            invalidated = {
                if (active?.session === identity) clear("Twitch 登入已失效，請重新登入")
            },
        )
        val installed = Active(identity, tokens)
        active = installed
        _state.value = State(login = identity.login)
        _session.value = identity
        validationJob = scope.launch {
            delay(firstCheckInMs)
            while (isActive && active === installed) {
                val wait = try {
                    tokens.validate { access ->
                        val validated = validate(access)
                        if (validated.userId != identity.userId) throw TwitchTokenSession.AuthRejected()
                        validated.expiresIn
                    } ?: break
                } catch (e: IOException) {
                    Log.w(TAG, "Twitch token validation temporarily unavailable")
                    TwitchTokenSession.RETRY_MS
                }
                delay(wait)
            }
        }
    }

    private fun clear(message: String?) {
        validationJob?.cancel()
        active?.tokens?.close()
        active = null
        vault.clear()
        try {
            pointHistory.signOut()
        } catch (e: IOException) {
            Log.w(TAG, "Could not remove Twitch points records on sign-out", e)
        }
        _state.value = State(message = message)
        _session.value = null
    }

    private suspend fun authorizeDevice(): TwitchTokenSession.Tokens {
        val response = TwitchHttp.postForm("$OAUTH/device", client + ("scopes" to SCOPES), headers)
        if (!response.success) throw SignInFailure("無法取得 Twitch 登入代碼，請稍後再試")
        val device = response.json()
        val expiry = SystemClock.elapsedRealtime() + device.getLong("expires_in") * 1_000
        val poll = TwitchDevicePoll(device.getLong("interval"), expiry)
        val form = client + mapOf(
            "device_code" to device.getString("device_code"),
            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
        )
        _state.value = State(code = device.getString("user_code"))

        while (true) {
            val wait = poll.waitBeforeRequest(SystemClock.elapsedRealtime()) ?: break
            delay(wait)
            if (SystemClock.elapsedRealtime() >= expiry) break
            val result = try {
                TwitchHttp.postForm("$OAUTH/token", form, headers)
            } catch (_: IOException) {
                poll.onNetworkFailure()
                continue
            }
            if (result.success) return parseTokens(result.json())
            val message = if (result.code == 429 || result.code >= 500) "" else result.json().optString("message")
            when (poll.onResponse(result.code, message)) {
                TwitchDevicePoll.Outcome.WAIT -> Unit
                TwitchDevicePoll.Outcome.DENIED -> throw SignInFailure("Twitch 授權已取消")
                TwitchDevicePoll.Outcome.EXPIRED -> break
                TwitchDevicePoll.Outcome.FAILED -> throw SignInFailure("Twitch 登入失敗，請重新取得代碼")
            }
        }
        throw SignInFailure("Twitch 登入代碼已過期，請重新取得")
    }

    private suspend fun refresh(refresh: String): TwitchTokenSession.Tokens? {
        val response = TwitchHttp.postForm(
            "$OAUTH/token",
            client + mapOf("grant_type" to "refresh_token", "refresh_token" to refresh),
            headers,
        )
        if (response.code == 401 || response.code == 403) return null
        if (response.code == 400) {
            val error = runCatching { response.json() }.getOrNull()
            val message = error?.optString("message").orEmpty()
            if (message.equals("missing client secret", ignoreCase = true)) {
                Log.w(TAG, "Twitch TV client does not accept this refresh without a client secret")
                return null
            }
            if (message.contains("invalid refresh token", ignoreCase = true) ||
                message.contains("expired refresh token", ignoreCase = true) ||
                error?.optString("error") == "invalid_grant"
            ) return null
        }
        if (!response.success) throw IOException("Twitch refresh HTTP ${response.code}")
        return try {
            parseTokens(response.json())
        } catch (e: org.json.JSONException) {
            throw IOException("Invalid Twitch refresh response", e)
        }
    }

    private fun parseTokens(json: JSONObject): TwitchTokenSession.Tokens = TwitchTokenSession.Tokens(
        json.getString("access_token"),
        json.optString("refresh_token").takeIf(String::isNotEmpty),
        TwitchTokenSession.expiry(System.currentTimeMillis(), json.optLong("expires_in", -1)),
    )

    private class Identity(val login: String, val userId: String, val expiresIn: Long)

    private suspend fun validate(token: String): Identity {
        val response = TwitchHttp.get("$OAUTH/validate", headers + ("Authorization" to "OAuth $token"))
        if (response.code == 401) throw TwitchTokenSession.AuthRejected()
        if (!response.success) throw IOException("Twitch validate HTTP ${response.code}")
        return try {
            val identity = response.json()
            if (identity.optString("client_id") != TwitchHttp.TV_CLIENT_ID) throw TwitchTokenSession.AuthRejected()
            Identity(identity.getString("login"), identity.getString("user_id"), identity.optLong("expires_in", -1))
        } catch (e: org.json.JSONException) {
            throw IOException("Invalid Twitch validation response", e)
        }
    }

    private class SignInFailure(message: String) : IOException(message)

    companion object {
        const val ACTIVATE_URL = "https://www.twitch.tv/activate"
        private const val TAG = "TwitchAccount"
        private const val OAUTH = "https://id.twitch.tv/oauth2"
        private const val SCOPES = "channel_read chat:read user_blocks_edit user_blocks_read user_follows_edit user_read"
        private var instance: TwitchAccount? = null

        @Synchronized
        fun get(context: Context): TwitchAccount =
            instance ?: TwitchAccount(context.applicationContext).also { instance = it }
    }
}
