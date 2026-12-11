package com.sakthisaran.freedon.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.sakthisaran.freedon.R
import com.sakthisaran.freedon.data.AppDatabase
import com.sakthisaran.freedon.data.model.Ride
import com.sakthisaran.freedon.databinding.FragmentAnalyticsBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AnalyticsFragment : Fragment() {

    private var _binding: FragmentAnalyticsBinding? = null
    private val binding get() = _binding!!
    private val rideAdapter = RideAdapter(::showRideDetails, ::confirmDeleteRide)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAnalyticsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.rvRides.apply {
            layoutManager = LinearLayoutManager(context)
            adapter = rideAdapter
        }

        loadData()
    }

    private fun loadData() {
        val db = AppDatabase.getDatabase(requireContext())
        viewLifecycleOwner.lifecycleScope.launch {
            val rides = db.rideDao().getAllRides()
            rideAdapter.setRides(rides)
            
            val totalDistance = db.rideDao().getTotalDistance() ?: 0.0
            binding.tvTotalDistance.text = String.format("%.1f", totalDistance)
            binding.tvRideCount.text = rides.size.toString()
            
            val avgSpeed = if (rides.isNotEmpty()) {
                rides.map { it.topSpeed }.average()
            } else 0.0
            binding.tvAvgSpeed.text = String.format("%.1f", avgSpeed)
        }
    }

    private fun showRideDetails(ride: Ride) {
        val context = requireContext()
        val dateTimeFormat = SimpleDateFormat("EEE, dd MMM yyyy, hh:mm a", Locale.getDefault())
        val now = System.currentTimeMillis()
        val effectiveEndTime = if (ride.endTime > 0L) ride.endTime else now
        val durationMillis = (effectiveEndTime - ride.startTime).coerceAtLeast(0L)
        val totalMinutes = durationMillis / 60_000L
        val durationText = if (totalMinutes >= 60L) {
            getString(R.string.ride_duration_hours_minutes, totalMinutes / 60L, totalMinutes % 60L)
        } else {
            getString(R.string.ride_duration_minutes, totalMinutes)
        }
        val averageSpeed = if (durationMillis > 0L) {
            ride.distance * 3_600_000.0 / durationMillis
        } else {
            0.0
        }
        val endedAt = if (ride.endTime > 0L) {
            dateTimeFormat.format(Date(ride.endTime))
        } else {
            getString(R.string.ride_in_progress)
        }
        val details = buildList {
            add(getString(R.string.ride_started_at, dateTimeFormat.format(Date(ride.startTime))))
            add(getString(R.string.ride_ended_at, endedAt))
            add(getString(R.string.ride_duration, durationText))
            add(getString(R.string.ride_distance, String.format(Locale.getDefault(), "%.2f", ride.distance)))
            add(getString(R.string.ride_average_speed, String.format(Locale.getDefault(), "%.1f", averageSpeed)))
            add(getString(R.string.ride_top_speed, String.format(Locale.getDefault(), "%.1f", ride.topSpeed)))
            if (ride.startLocation.isNotBlank()) {
                add(getString(R.string.ride_start_location, ride.startLocation))
            }
            if (ride.endLocation.isNotBlank()) {
                add(getString(R.string.ride_end_location, ride.endLocation))
            }
        }.joinToString("\n")

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.ride_details_title)
            .setMessage(details)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun confirmDeleteRide(ride: Ride) {
        if (ride.endTime <= 0L) {
            Snackbar.make(binding.root, R.string.active_ride_cannot_delete, Snackbar.LENGTH_LONG).show()
            return
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete_ride_title)
            .setMessage(R.string.delete_ride_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.delete_ride_action) { _, _ -> deleteRide(ride) }
            .show()
    }

    private fun deleteRide(ride: Ride) {
        val context = requireContext()
        val root = binding.root
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                AppDatabase.getDatabase(context).rideDao().deleteRide(ride)
                if (_binding == null) return@launch
                loadData()
                Snackbar.make(root, R.string.ride_deleted, Snackbar.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to delete ride ${ride.id}")
                _binding?.root?.let {
                    Snackbar.make(it, R.string.ride_delete_failed, Snackbar.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
