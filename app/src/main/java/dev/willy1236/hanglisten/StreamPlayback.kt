package dev.willy1236.hanglisten

import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer

internal interface StreamPlayback {
    enum class Activity { PLAYING, BUFFERING, AD_BREAK, PAUSED, RECONNECTING, OFFLINE }

    val inAd: Boolean get() = false
    val note: String? get() = null
    val pointsBalance: ChannelPoints? get() = null
    val pointsEnabled: Boolean? get() = null

    suspend fun load()
    fun onTimeline(timeline: Timeline) = Unit
    fun update(activity: Activity) = Unit
    fun setPointsEnabled(enabled: Boolean) = Unit
    fun close() = Unit

    companion object {
        fun hlsItem(url: String): MediaItem = MediaItem.Builder()
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
    }
}
