package com.sakthisaran.freedon.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.sakthisaran.freedon.data.model.Ride
import com.sakthisaran.freedon.databinding.ItemRideBinding
import java.text.SimpleDateFormat
import java.util.*

class RideAdapter(
    private val onShowDetails: (Ride) -> Unit,
    private val onDeleteRide: (Ride) -> Unit
) : RecyclerView.Adapter<RideAdapter.ViewHolder>() {

    private var rides = listOf<Ride>()

    fun setRides(newRides: List<Ride>) {
        rides = newRides
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemRideBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(rides[position])
    }

    override fun getItemCount(): Int = rides.size

    inner class ViewHolder(private val binding: ItemRideBinding) : RecyclerView.ViewHolder(binding.root) {
        private val dateFormat = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())

        fun bind(ride: Ride) {
            binding.tvDate.text = dateFormat.format(Date(ride.startTime))
            binding.tvDistance.text = String.format("%.2f km", ride.distance)
            binding.tvTopSpeed.text = String.format("Top: %.1f km/h", ride.topSpeed)
            
            val endTime = if (ride.endTime > 0L) ride.endTime else System.currentTimeMillis()
            val durationMin = (endTime - ride.startTime).coerceAtLeast(0L) / 60_000L
            binding.tvDuration.text = "$durationMin min"
            binding.btnDetails.setOnClickListener { onShowDetails(ride) }
            binding.btnDelete.setOnClickListener { onDeleteRide(ride) }
        }
    }
}
