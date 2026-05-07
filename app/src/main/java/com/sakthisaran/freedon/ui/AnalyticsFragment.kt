package com.sakthisaran.freedon.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.sakthisaran.freedon.data.AppDatabase
import com.sakthisaran.freedon.databinding.FragmentAnalyticsBinding
import kotlinx.coroutines.launch

class AnalyticsFragment : Fragment() {

    private var _binding: FragmentAnalyticsBinding? = null
    private val binding get() = _binding!!
    private val rideAdapter = RideAdapter()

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

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
