package com.sakthisaran.freedon.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.sakthisaran.freedon.R
import com.sakthisaran.freedon.ble.BleFeatures
import com.sakthisaran.freedon.databinding.FragmentMusicBinding
import com.sakthisaran.freedon.enums.music.PlayStatus
import com.sakthisaran.freedon.interfaces.MusicCallback
import com.sakthisaran.freedon.music.MusicCallbackImpl

class MusicFragment : Fragment(), MusicCallback {

    private var _binding: FragmentMusicBinding? = null
    private val binding get() = _binding!!
    private lateinit var audioManager: AudioManager

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMusicBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        audioManager = requireContext().getSystemService(Context.AUDIO_SERVICE) as AudioManager
        
        // Register this fragment to receive music updates for UI
        BleFeatures.listenMusic(requireContext(), this)

        binding.btnPlayPause.setOnClickListener {
            val controller = BleFeatures.mMediaSessionListener?.mController
            if (com.sakthisaran.freedon.ble.GlobalVar.playStatus == PlayStatus.PLAY) {
                controller?.transportControls?.pause()
            } else {
                controller?.transportControls?.play()
            }
        }

        binding.btnNext.setOnClickListener {
            BleFeatures.mMediaSessionListener?.mController?.transportControls?.skipToNext()
        }

        binding.btnPrev.setOnClickListener {
            BleFeatures.mMediaSessionListener?.mController?.transportControls?.skipToPrevious()
        }

        // Secondary volume buttons for convenience
        binding.btnVolUp.setOnClickListener {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
        }
        binding.btnVolDown.setOnClickListener {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
        }
    }

    override fun onPlaybackStateChange(playStatus: PlayStatus) {
        activity?.runOnUiThread {
            binding.btnPlayPause.setImageResource(
                if (playStatus == PlayStatus.PLAY) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            // Forward to the BLE implementation
            MusicCallbackImpl.getInstance().onPlaybackStateChange(playStatus)
        }
    }

    override fun onMetadataChange(title: String, i: Int, artist: String, album: String, duration: Long, bitmap: Bitmap?) {
        activity?.runOnUiThread {
            binding.tvSongName.text = title
            binding.tvArtistName.text = if (artist.isBlank()) "Unknown Artist" else artist
            bitmap?.let { binding.ivAlbumArt.setImageBitmap(it) } ?: binding.ivAlbumArt.setImageResource(android.R.drawable.ic_menu_gallery)
            
            // Forward to the BLE implementation
            MusicCallbackImpl.getInstance().onMetadataChange(title, i, artist, album, duration, bitmap)
        }
    }

    override fun onCurrentPositionChange(i: Int, position: Long) {
        MusicCallbackImpl.getInstance().onCurrentPositionChange(i, position)
    }

    override fun onCurrentSessionDestroyed() {
        activity?.runOnUiThread {
            binding.tvSongName.text = "No Media Playing"
            binding.tvArtistName.text = "Connect a media player"
            binding.ivAlbumArt.setImageResource(android.R.drawable.ic_menu_gallery)
            MusicCallbackImpl.getInstance().onCurrentSessionDestroyed()
        }
    }

    override fun onActiveSessionFound(context: Context) {}
    override fun onSessionReady(packageName: String) {}

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
