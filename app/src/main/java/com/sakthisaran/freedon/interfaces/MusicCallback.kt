package com.sakthisaran.freedon.interfaces

import android.content.Context
import android.graphics.Bitmap
import com.sakthisaran.freedon.enums.music.PlayStatus

interface MusicCallback {
    fun onActiveSessionFound(context: Context)
    fun onCurrentPositionChange(i: Int, position: Long)
    fun onCurrentSessionDestroyed()
    fun onMetadataChange(title: String, i: Int, artist: String, album: String, duration: Long, bitmap: Bitmap?)
    fun onPlaybackStateChange(playStatus: PlayStatus)
    fun onSessionReady(packageName: String)
}
