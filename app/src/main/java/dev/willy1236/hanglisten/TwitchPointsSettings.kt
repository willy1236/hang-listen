package dev.willy1236.hanglisten

import java.io.File

/** Called on the playback service thread. The file contains only logins with points disabled. */
internal class TwitchPointsSettings(private val file: File) {
    private var disabled = if (file.exists()) file.readLines().filter(String::isNotBlank).toSet() else emptySet()

    fun isEnabled(login: String): Boolean = login !in disabled

    fun setEnabled(login: String, enabled: Boolean): Boolean {
        val settings = if (enabled) disabled - login else disabled + login
        if (settings == disabled) return false
        file.writeAtomically { it.write(settings.joinToString("\n").encodeToByteArray()) }
        disabled = settings
        return true
    }

    fun trackingPhase(login: String, playback: TwitchWatchScheduler.Phase): TwitchWatchScheduler.Phase =
        if (isEnabled(login) || playback == TwitchWatchScheduler.Phase.OFFLINE) playback
        else TwitchWatchScheduler.Phase.HELD
}
