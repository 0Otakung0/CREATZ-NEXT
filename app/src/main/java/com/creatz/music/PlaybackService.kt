package com.creatz.music

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Owns audio playback independently from the Compose activity.
 * Media3 promotes this service while playback is active and publishes
 * the system media notification for connected controllers.
 */
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        val musicAudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this, AudioLevelRenderersFactory(this))
            // Let Android manage audio focus and pause/duck playback appropriately.
            .setAudioAttributes(musicAudioAttributes, true)
            // Pause automatically when headphones or a Bluetooth route disconnects.
            .setHandleAudioBecomingNoisy(true)
            // Keep local playback stable while the screen is off; ExoPlayer releases
            // the wake lock when playback is paused or stopped.
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        mediaSession = MediaSession.Builder(this, player)
            .setId("CREATZ_PLAYBACK")
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        mediaSession?.let { session ->
            session.player.release()
            session.release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
