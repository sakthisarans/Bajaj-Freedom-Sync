package com.sakthisaran.freedon.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.sakthisaran.freedon.data.model.Ride
import com.sakthisaran.freedon.databinding.ItemRideBinding
import java.text.SimpleDateFormat
import java.util.*

class RideAdapter : RecyclerView.Adapter<RideAdapter.ViewHolder>() {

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
            
            val durationMin = (ride.endTime - ride.startTime) / (1000 * 60)
            binding.tvDuration.text = "$durationMin min"
        }
    }
}
