package com.sakthisaran.freedon.ble

import android.app.ActivityManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.telecom.TelecomManager
import com.sakthisaran.freedon.enums.CallState
import com.sakthisaran.freedon.utils.SmsUtil
import com.sakthisaran.freedon.utils.Util
import timber.log.Timber

class Controls(private val context: Context) {
    private val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    companion object {
        var controlCount: Long = 0
    }

    fun processData(data: ByteArray) {
        if (data.size < 20) return

        val volIn = Util.bitExtracted(data[0].toInt(), 4, 1)
        val callAcc = data[1]
        val callRej = data[2]
        val callRejSms = data[3]
        Timber.d("[CTRL] raw data[0]=0x${String.format("%02X", data[0])} volIn=$volIn GlobalVar.volumeToSet=${GlobalVar.volumeToSet}")
        val playlistPage = Util.bitExtracted(data[4].toInt(), 6, 1)
        val home = data[5]
        val resume = data[6]
        val pauseBtn = data[7]
        val next = data[8]
        val prev = data[9]
        val stop = data[10]
        val missedGet = data[11]
        val alertGet = data[12]
        val launchMedia = data[13]

        if (controlCount <= 1) {
            GlobalVar.volumeToSet = volIn
            GlobalVar.callAccept = 0
            GlobalVar.callReject = 0
            GlobalVar.callRejectWithSms = 0
            GlobalVar.pagePlaylist = playlistPage
            GlobalVar.takeMeHome = home.toInt()
            GlobalVar.resumeSong = resume.toInt()
            GlobalVar.pauseSong = pauseBtn.toInt()
            GlobalVar.skipToNext = next.toInt()
            GlobalVar.skipToPrev = prev.toInt()
            GlobalVar.stopSong = stop.toInt()
            GlobalVar.missedCallGet = missedGet.toInt()
            GlobalVar.alertGet = alertGet.toInt()
            GlobalVar.launchMediaPlayer = launchMedia.toInt()
        }
        controlCount++

        if (volIn != GlobalVar.volumeToSet) {
            if (volIn == 0 && GlobalVar.volumeToSet > 1) {
                Timber.d("Ignoring legacy CONTROL volume=0 pulse")
            } else {
                GlobalVar.volumeToSet = volIn
                GlobalVar.volumeToSetAck = volIn
                setVolume(volIn)
                // Immediate ACK to bike to prevent snap-back
                BleService.sendStatusUpdate()
            }
        }

        if (callAcc.toInt() != GlobalVar.callAccept) {
            GlobalVar.callAccept = callAcc.toInt()
            GlobalVar.callAcceptAck = callAcc.toInt()
            acceptCall()
        }

        if (callRej.toInt() != GlobalVar.callReject) {
            GlobalVar.callReject = callRej.toInt()
            GlobalVar.callRejectAck = callRej.toInt()
            if (GlobalVar.callRejectMsg.isNotEmpty() && GlobalVar.callState == CallState.INCOMING_CALL) {
                SmsUtil.sendSMS(context, GlobalVar.callerNumber, GlobalVar.callRejectMsg)
            }
            rejectCall()
        }

        if (callRejSms.toInt() != GlobalVar.callRejectWithSms) {
            GlobalVar.callRejectWithSms = callRejSms.toInt()
            GlobalVar.callRejectWithSmsAck = callRejSms.toInt()
            if (GlobalVar.callState == CallState.INCOMING_CALL) {
                rejectCall()
                SmsUtil.sendSMS(context, GlobalVar.callerNumber, GlobalVar.callRejectMsg)
            }
        }

        if (resume.toInt() != GlobalVar.resumeSong) {
            GlobalVar.resumeSong = resume.toInt()
            GlobalVar.resumeSongAck++
            play()
            BleService.sendStatusUpdate()
        }

        if (pauseBtn.toInt() != GlobalVar.pauseSong) {
            GlobalVar.pauseSong = pauseBtn.toInt()
            GlobalVar.pauseSongAck++
            pause()
            BleService.sendStatusUpdate()
        }

        if (next.toInt() != GlobalVar.skipToNext) {
            GlobalVar.skipToNext = next.toInt()
            GlobalVar.skipToNextAck++
            playNext()
        }

        if (prev.toInt() != GlobalVar.skipToPrev) {
            GlobalVar.skipToPrev = prev.toInt()
            GlobalVar.skipToPrevAck = prev.toInt()
            playPrev()
        }

        if (stop.toInt() != GlobalVar.stopSong) {
            GlobalVar.stopSong = stop.toInt()
            GlobalVar.stopSongAck++
        }

        if (launchMedia.toInt() != GlobalVar.launchMediaPlayer) {
            GlobalVar.launchMediaPlayerAck++
        }
    }

    private fun playNext() {
        try {
            BleFeatures.mMediaSessionListener?.mController?.transportControls?.skipToNext()
        } catch (e: Exception) {
            Timber.e(e, "Error skip to next")
        }
    }

    private fun playPrev() {
        try {
            // Standard behavior: skip to previous twice to go to previous track if current track has started
            BleFeatures.mMediaSessionListener?.mController?.transportControls?.skipToPrevious()
            BleFeatures.mMediaSessionListener?.mController?.transportControls?.skipToPrevious()
        } catch (e: Exception) {
            Timber.e(e, "Error skip to previous")
        }
    }

    private fun play() {
        try {
            BleFeatures.mMediaSessionListener?.mController?.transportControls?.play()
        } catch (e: Exception) {
            Timber.e(e, "Error play")
        }
    }

    private fun pause() {
        try {
            BleFeatures.mMediaSessionListener?.mController?.transportControls?.pause()
        } catch (e: Exception) {
            Timber.e(e, "Error pause")
        }
    }

    private fun setVolume(level: Int) {
        try {
            val inCall = context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED && telecomManager?.isInCall == true
            val streamType = if (inCall) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
            val maxVol = audioManager.getStreamMaxVolume(streamType)
            if (maxVol <= 0) {
                Timber.w("Skipping volume update: stream $streamType has no volume levels")
                return
            }

            val bikeVolume = level.coerceIn(0, 10)
            val targetVol = (bikeVolume * maxVol / 10.0 + 0.5).toInt().coerceIn(0, maxVol)
            val flags = if (isAppProcessForeground()) AudioManager.FLAG_SHOW_UI else 0
            audioManager.setStreamVolume(streamType, targetVol, flags)
            if (flags != 0 && audioManager.getStreamVolume(streamType) != targetVol) {
                audioManager.setStreamVolume(streamType, targetVol, 0)
            }

            GlobalVar.currentVolume = bikeVolume
            Timber.d("Setting volume for stream $streamType to $targetVol/$maxVol (bike level $bikeVolume/10)")
        } catch (e: Exception) {
            Timber.e(e, "Error setting volume to bike level $level")
        }
    }

    private fun isAppProcessForeground(): Boolean {
        return try {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            activityManager.runningAppProcesses?.any { process ->
                process.processName == context.packageName &&
                    process.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            } == true
        } catch (e: Exception) {
            Timber.w(e, "Unable to determine app foreground state for volume update")
            false
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun rejectCall() {
        try {
            if (context.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                if (Build.VERSION.SDK_INT >= 28) {
                    val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                    telecom?.endCall()
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Error rejecting call")
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun acceptCall() {
        try {
            if (context.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                if (Build.VERSION.SDK_INT >= 26) {
                    telecom?.acceptRingingCall()
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Error accepting call")
        }
    }
}
