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
import java.io.IOException
import java.util.UUID

/** Process-wide account state so device authorization continues while the browser is open. */
internal class TwitchAccount private constructor(context: Context) {
    data class State(
        val login: String? = null,
        val requestingCode: Boolean = false,
        val code: String? = null,
        val message: String? = null,
    )

    class Credential(
        val token: String,
        val login: String,
        val userId: String,
        val deviceId: String,
        val validateAfterMs: Long = 0,
    )

    private val prefs = context.getSharedPreferences("twitch_account", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val deviceId = prefs.getString("device_id", null)
        ?: UUID.randomUUID().toString().replace("-", "").also {
            prefs.edit().putString("device_id", it).apply()
        }
    private val _credential = MutableStateFlow(readCredential())
    val credential = _credential.asStateFlow()
    private val _state = MutableStateFlow(State(login = credential.value?.login))
    val state = _state.asStateFlow()
    private var signInJob: Job? = null
    private var validationJob: Job? = null

    init {
        credential.value?.let(::monitor)
    }

    fun signIn() {
        if (credential.value != null || signInJob?.isActive == true) return
        _state.value = State(requestingCode = true)
        signInJob = scope.launch {
            try {
                val account = authorizeDevice()
                prefs.edit()
                    .putString("token", account.token)
                    .putString("login", account.login)
                    .putString("user_id", account.userId)
                    .apply()
                _state.value = State(login = account.login)
                _credential.value = account
                monitor(account, validateNow = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignInFailure) {
                _state.value = State(message = e.message)
            } catch (e: Exception) {
                Log.w("TwitchAccount", "Device authorization failed (${e.javaClass.simpleName})")
                _state.value = State(message = "Twitch 登入失敗，請稍後再試")
            }
        }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        if (credential.value == null) _state.value = State()
    }

    fun signOut() {
        cancelSignIn()
        clearCredential(null)
    }

    fun reject(account: Credential) {
        if (credential.value === account) clearCredential("Twitch 登入已失效，請重新登入")
    }

    private fun clearCredential(message: String?) {
        validationJob?.cancel()
        prefs.edit().remove("token").remove("login").remove("user_id").apply()
        _state.value = State(message = message)
        _credential.value = null
    }

    private fun readCredential(): Credential? {
        val token = prefs.getString("token", null) ?: return null
        val login = prefs.getString("login", null) ?: return null
        val userId = prefs.getString("user_id", null) ?: return null
        return Credential(token, login, userId, deviceId)
    }

    private suspend fun authorizeDevice(): Credential {
        val headers = mapOf("X-Device-Id" to deviceId)
        val client = mapOf("client_id" to TwitchHttp.TV_CLIENT_ID)
        val response = TwitchHttp.postForm("$OAUTH/device", client + ("scopes" to "user_read"), headers)
        if (!response.success) throw SignInFailure("無法取得 Twitch 登入代碼，請稍後再試")
        val device = response.json()
        val expiry = SystemClock.elapsedRealtime() + device.getLong("expires_in") * 1_000
        val code = device.getString("device_code")
        var wait = device.getLong("interval").coerceAtLeast(1) * 1_000
        _state.value = State(code = device.getString("user_code"))

        val poll = client + mapOf(
            "device_code" to code,
            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
        )
        while (SystemClock.elapsedRealtime() + wait < expiry) {
            delay(wait)
            if (SystemClock.elapsedRealtime() >= expiry) break
            val result = try {
                TwitchHttp.postForm("$OAUTH/token", poll, headers)
            } catch (e: IOException) {
                wait = (wait * 2).coerceAtMost(30_000)
                continue
            }
            if (result.success) return validate(result.json().getString("access_token"))
            if (result.code == 429 || result.code >= 500) {
                wait = (wait + 5_000).coerceAtMost(60_000)
                continue
            }
            when (result.json().optString("message")) {
                "authorization_pending" -> Unit
                "slow_down" -> wait += 5_000
                "access_denied", "authorization_declined" -> throw SignInFailure("Twitch 授權已取消")
                "expired_token", "invalid device code", "invalid_device_code" -> break
                else -> throw SignInFailure("Twitch 登入失敗，請重新取得代碼")
            }
        }
        throw SignInFailure("Twitch 登入代碼已過期，請重新取得")
    }

    private suspend fun validate(token: String): Credential {
        val response = TwitchHttp.get("$OAUTH/validate", mapOf("Authorization" to "OAuth $token"))
        if (response.code == 401) throw TwitchHttp.AuthRejected()
        if (!response.success) throw IOException("Twitch validate HTTP ${response.code}")
        val identity = response.json()
        if (identity.optString("client_id") != TwitchHttp.TV_CLIENT_ID) throw TwitchHttp.AuthRejected()
        val expiresIn = identity.optLong("expires_in", -1)
        val nextCheck = if (expiresIn < 0) VALIDATE_INTERVAL else
            (expiresIn.coerceAtMost(3_600) * 1_000 + 1_000).coerceIn(5_000, VALIDATE_INTERVAL)
        return Credential(token, identity.getString("login"), identity.getString("user_id"), deviceId, nextCheck)
    }

    private fun monitor(account: Credential, validateNow: Boolean = true) {
        validationJob?.cancel()
        validationJob = scope.launch {
            if (!validateNow) delay(account.validateAfterMs)
            while (isActive && credential.value === account) {
                try {
                    delay(validate(account.token).validateAfterMs)
                } catch (e: TwitchHttp.AuthRejected) {
                    reject(account)
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("TwitchAccount", "Token validation failed (${e.javaClass.simpleName})")
                    delay(60_000)
                }
            }
        }
    }

    private class SignInFailure(message: String) : IOException(message)

    companion object {
        const val ACTIVATE_URL = "https://www.twitch.tv/activate"
        private const val OAUTH = "https://id.twitch.tv/oauth2"
        private const val VALIDATE_INTERVAL = 3_600_000L
        private var instance: TwitchAccount? = null

        @Synchronized
        fun get(context: Context): TwitchAccount =
            instance ?: TwitchAccount(context.applicationContext).also { instance = it }
    }
}
