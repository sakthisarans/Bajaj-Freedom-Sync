package com.sakthisaran.freedon.music

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.sakthisaran.freedon.ble.BleService
import com.sakthisaran.freedon.utils.CallFrame
import com.sakthisaran.freedon.ble.GlobalVar
import com.sakthisaran.freedon.enums.music.PlayStatus
import com.sakthisaran.freedon.interfaces.MusicCallback
import timber.log.Timber

class MusicCallbackImpl private constructor() : MusicCallback {

    companion object {
        @Volatile
        private var instance: MusicCallbackImpl? = null
        
        fun getInstance(): MusicCallbackImpl =
            instance ?: synchronized(this) {
                instance ?: MusicCallbackImpl().also { instance = it }
            }
    }

    private val handler = Handler(Looper.getMainLooper())

    override fun onPlaybackStateChange(playStatus: PlayStatus) {
        if (GlobalVar.playStatus == playStatus) return
        
        GlobalVar.playStatus = playStatus
        sendMusicInfo()
    }

    override fun onMetadataChange(title: String, i: Int, artist: String, album: String, duration: Long, bitmap: Bitmap?) {
        GlobalVar.songName = title
        GlobalVar.songArtist = artist
        GlobalVar.songAlbum = album
        GlobalVar.currentMusicTotalDuration = (duration / 1000).toInt()
        
        sendMusicInfo()
    }

    override fun onCurrentPositionChange(i: Int, position: Long) {
        GlobalVar.currentMusicDuration = (position / 1000).toInt()
        // We don't send info on every second to avoid flooding the BLE queue unless needed
        // The original app did send it, so we follow that if desired
        sendMusicInfo()
    }

    override fun onCurrentSessionDestroyed() {
        GlobalVar.songName = ""
        GlobalVar.playStatus = PlayStatus.NONE
        sendMusicInfo()
    }

    override fun onActiveSessionFound(context: Context) {
        Timber.d("Active media session found")
    }

    override fun onSessionReady(packageName: String) {
        Timber.d("Media session ready for $packageName")
    }

    private fun sendMusicInfo() {
        if (GlobalVar.isBlueToothConnected && GlobalVar.MEDIA_INFO_CHAR != null) {
            val frame = CallFrame.musicInfoFrame(
                GlobalVar.songName,
                GlobalVar.songAlbum,
                GlobalVar.songArtist,
                GlobalVar.currentMusicDuration,
                GlobalVar.currentMusicTotalDuration,
                GlobalVar.playStatus
            )
            BleService.prepareCharAndWrite(GlobalVar.MEDIA_INFO_CHAR!!, frame)
        }
    }
}
