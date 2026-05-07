package com.sakthisaran.freedon.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.sakthisaran.freedon.ble.GlobalVar
import com.sakthisaran.freedon.databinding.FragmentSettingsBinding
import com.sakthisaran.freedon.music.MediaSessionListener

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Initialize switches with current values
        binding.switchRideTracking.isChecked = GlobalVar.isRideTrackingEnabled
        binding.switchBatteryGuard.isChecked = GlobalVar.isBatteryGuardEnabled
        binding.switchAutoDnd.isChecked = GlobalVar.isAutoDndEnabled

        // Set listeners
        binding.switchRideTracking.setOnCheckedChangeListener { _, isChecked ->
            GlobalVar.isRideTrackingEnabled = isChecked
        }

        binding.switchBatteryGuard.setOnCheckedChangeListener { _, isChecked ->
            GlobalVar.isBatteryGuardEnabled = isChecked
        }

        binding.switchAutoDnd.setOnCheckedChangeListener { _, isChecked ->
            GlobalVar.isAutoDndEnabled = isChecked
            checkDndPermission()
        }

        binding.btnDndPermission.setOnClickListener {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            startContext(intent)
        }

        binding.btnMusicPermission.setOnClickListener {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            startContext(intent)
        }

        checkDndPermission()
        checkMusicPermission()
    }

    private fun checkDndPermission() {
        val notificationManager = requireContext().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val hasPermission = notificationManager.isNotificationPolicyAccessGranted
        binding.btnDndPermission.isVisible = GlobalVar.isAutoDndEnabled && !hasPermission
    }

    private fun checkMusicPermission() {
        val hasPermission = MediaSessionListener.isEnabled(requireContext())
        binding.btnMusicPermission.isVisible = !hasPermission
    }

    private fun startContext(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            // Fallback
        }
    }

    override fun onResume() {
        super.onResume()
        checkDndPermission()
        checkMusicPermission()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
