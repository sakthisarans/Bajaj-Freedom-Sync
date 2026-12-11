package com.sakthisaran.freedon.music

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.sakthisaran.freedon.enums.music.PlayStatus
import com.sakthisaran.freedon.interfaces.MusicCallback
import com.sakthisaran.freedon.ble.GlobalVar
import timber.log.Timber
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class MediaSessionListener(private val context: Context, private val musicCallback: MusicCallback) {
    private var mMediaSessionManager: MediaSessionManager? = null
    var mController: MediaController? = null
    private var scheduler: ScheduledExecutorService? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    
    private val mSessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        updateController(controllers)
    }

    private val mCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            state?.let {
                val status = if (it.state == PlaybackState.STATE_PLAYING) PlayStatus.PLAY else PlayStatus.PAUSED
                musicCallback.onPlaybackStateChange(status)
                mController?.let { controller ->
                    musicCallback.onCurrentPositionChange(0, currentPosition(controller, it))
                }
            }
        }

        override fun onMetadataChanged(metadata: android.media.MediaMetadata?) {
            metadata?.let {
                val title = it.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: ""
                val artist = it.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: ""
                val album = it.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM) ?: ""
                val duration = it.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)
                musicCallback.onMetadataChange(title, 0, artist, album, duration, null)
            }
        }

        override fun onSessionDestroyed() {
            mController = null
            musicCallback.onCurrentSessionDestroyed()
        }
    }

    fun onCreate() {
        mMediaSessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    }

    fun onStart(ctx: Context) {
        val component = ComponentName(ctx, NotificationService::class.java)
        try {
            val isEnabled = isEnabled(ctx)
            Timber.d("MediaSessionListener isEnabled: $isEnabled")
            mMediaSessionManager?.addOnActiveSessionsChangedListener(mSessionsChangedListener, component)
            val sessions = activeSessions()
            Timber.d("Active sessions found: ${sessions?.size ?: 0}")
            updateController(sessions)
            startScheduler()
        } catch (e: Exception) {
            Timber.e(e, "Error starting MediaSessionListener")
        }
    }

    fun onStop() {
        mMediaSessionManager?.removeOnActiveSessionsChangedListener(mSessionsChangedListener)
        stopTimer()
        mController?.unregisterCallback(mCallback)
        mController = null
    }

    private fun setupMediaController(controller: MediaController) {
        if (mController?.sessionToken == controller.sessionToken) return
        
        mController?.unregisterCallback(mCallback)
        mController = controller
        controller.registerCallback(mCallback)
        
        musicCallback.onSessionReady(controller.packageName)
        mCallback.onPlaybackStateChanged(controller.playbackState)
        mCallback.onMetadataChanged(controller.metadata)
    }

    private fun updateController(controllers: List<MediaController>?) {
        val selected = selectMusicController(controllers.orEmpty())
        if (selected != null) {
            setupMediaController(selected)
        } else if (mController != null) {
            mController?.unregisterCallback(mCallback)
            mController = null
            musicCallback.onCurrentSessionDestroyed()
        }
    }

    private fun selectMusicController(controllers: List<MediaController>): MediaController? {
        val candidates = controllers.filterNot {
            it.packageName == GOOGLE_MAPS_PACKAGE || it.packageName == context.packageName
        }
        return candidates.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: candidates.firstOrNull(::hasTrackMetadata)
            ?: candidates.firstOrNull(::supportsPlayback)
    }

    private fun hasTrackMetadata(controller: MediaController): Boolean {
        val metadata = controller.metadata ?: return false
        return !metadata.getString(android.media.MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() ||
            !metadata.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST).isNullOrBlank()
    }

    private fun supportsPlayback(controller: MediaController): Boolean {
        val actions = controller.playbackState?.actions ?: return false
        val playbackActions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE
        return (actions and playbackActions) != 0L
    }

    private fun activeSessions(): List<MediaController>? {
        val component = ComponentName(context, NotificationService::class.java)
        return mMediaSessionManager?.getActiveSessions(component)
    }

    private fun startScheduler() {
        scheduler?.shutdownNow()
        scheduler = Executors.newSingleThreadScheduledExecutor()
        scheduler?.scheduleAtFixedRate({
            val controller = mController
            if (controller != null) {
                val state = controller.playbackState
                if (state?.state == PlaybackState.STATE_PLAYING) {
                    musicCallback.onCurrentPositionChange(0, currentPosition(controller, state))
                }
            }
        }, 0, 1000, TimeUnit.MILLISECONDS)
    }

    private fun currentPosition(controller: MediaController, state: PlaybackState): Long {
        val position = state.position.coerceAtLeast(0L)
        val updatedAt = state.lastPositionUpdateTime
        val projectedPosition = if (state.state == PlaybackState.STATE_PLAYING && updatedAt > 0L) {
            val elapsed = (SystemClock.elapsedRealtime() - updatedAt).coerceAtLeast(0L)
            (position.toDouble() + elapsed * state.playbackSpeed).toLong().coerceAtLeast(0L)
        } else {
            position
        }
        val duration = controller.metadata
            ?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)
            ?: 0L
        return if (duration > 0L) projectedPosition.coerceAtMost(duration) else projectedPosition
    }

    private fun stopTimer() {
        scheduler?.shutdownNow()
        scheduler = null
    }

    companion object {
        private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

        fun isEnabled(context: Context): Boolean {
            val enabledPackages = android.provider.Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            return enabledPackages?.contains(context.packageName) == true
        }
    }
}
