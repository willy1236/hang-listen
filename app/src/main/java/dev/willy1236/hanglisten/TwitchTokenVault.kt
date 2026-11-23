package dev.willy1236.hanglisten

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Private no-backup storage. Only ciphertext goes into the atomic file, including its backup. */
internal class TwitchTokenVault(context: Context) {
    class Stored(val login: String, val userId: String, val tokens: TwitchTokenSession.Tokens)

    private val file = AtomicFile(File(context.noBackupFilesDir, "twitch-session"))

    fun restore(legacy: SharedPreferences): Stored? {
        try {
            read()?.let { return it }
            val access = legacy.getString("token", null) ?: return null
            val login = legacy.getString("login", null) ?: return null
            val userId = legacy.getString("user_id", null) ?: return null
            val refresh = legacy.getString("refresh_token", null)
            return Stored(login, userId, TwitchTokenSession.Tokens(access, refresh, null)).also(::write)
        } finally {
            if (LEGACY_KEYS.any(legacy::contains)) {
                val editor = legacy.edit()
                LEGACY_KEYS.forEach(editor::remove)
                if (!editor.commit()) Log.w("TwitchAccount", "Legacy Twitch credential removal could not be persisted")
            }
        }
    }

    private fun read(): Stored? = protect {
        val encrypted = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            return@protect null
        }
        val ivSize = encrypted.firstOrNull()?.toInt()
        if (ivSize != 12 || encrypted.size <= ivSize + 1) throw IOException("Invalid Twitch session")
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, encrypted, 1, ivSize))
        val json = JSONObject(cipher.doFinal(encrypted, ivSize + 1, encrypted.size - ivSize - 1).decodeToString())
        Stored(
            json.getString("login"),
            json.getString("user_id"),
            TwitchTokenSession.Tokens(
                json.getString("access"),
                json.optString("refresh").takeIf(String::isNotEmpty),
                json.optLong("expires_at").takeIf { it > 0 },
            ),
        )
    }

    fun write(session: Stored) = protect {
        val json = JSONObject().put("login", session.login).put("user_id", session.userId)
            .put("access", session.tokens.access).put("refresh", session.tokens.refresh)
            .put("expires_at", session.tokens.expiresAt)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.doFinal(json.toString().encodeToByteArray())
        val output = file.startWrite()
        try {
            output.write(cipher.iv.size)
            output.write(cipher.iv)
            output.write(bytes)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }

    fun clear() = file.delete()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val purpose = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, purpose)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }
    }

    private fun <T> protect(block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        throw IOException("Cannot access Twitch session storage", e)
    }

    private companion object {
        const val ALGORITHM = "AES/GCM/NoPadding"
        const val KEY_ALIAS = "HangListen.TwitchSession.v1"
        val LEGACY_KEYS = listOf("token", "refresh_token", "login", "user_id")
    }
}
