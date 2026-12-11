package com.sakthisaran.freedon.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import com.google.android.material.snackbar.Snackbar
import com.sakthisaran.freedon.R
import com.sakthisaran.freedon.databinding.FragmentNavigationBinding

class NavigationFragment : Fragment() {

    private var _binding: FragmentNavigationBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentNavigationBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnStartNavigation.setOnClickListener {
            startNavigation()
        }
        binding.etDestination.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                startNavigation()
                true
            } else {
                false
            }
        }
        binding.etDestination.doAfterTextChanged {
            binding.destinationLayout.error = null
        }
    }

    private fun startNavigation() {
        val destination = binding.etDestination.text?.toString()?.trim().orEmpty()
        if (destination.isBlank()) {
            binding.destinationLayout.error = getString(R.string.navigation_destination_required)
            binding.etDestination.requestFocus()
            return
        }

        val navigationUri = Uri.parse(
            "google.navigation:q=${Uri.encode(destination)}&mode=d"
        )
        val intent = Intent(Intent.ACTION_VIEW, navigationUri)
            .setPackage(GOOGLE_MAPS_PACKAGE)

        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Snackbar.make(
                binding.root,
                R.string.navigation_maps_unavailable,
                Snackbar.LENGTH_LONG
            ).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
    }
}
