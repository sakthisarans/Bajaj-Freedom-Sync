package com.sakthisaran.freedon.ui

import android.bluetooth.BluetoothDevice
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.sakthisaran.freedon.databinding.ItemDeviceBinding

class DeviceAdapter(private val onDeviceClick: (BluetoothDevice) -> Unit) : RecyclerView.Adapter<DeviceAdapter.ViewHolder>() {

    private val devices = mutableListOf<Pair<BluetoothDevice, String?>>()

    fun addDevice(device: BluetoothDevice, name: String?) {
        if (!devices.any { it.first.address == device.address }) {
            devices.add(device to name)
            notifyItemInserted(devices.size - 1)
        }
    }

    fun clear() {
        devices.clear()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemDeviceBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val (device, name) = devices[position]
        holder.bind(device, name)
    }

    override fun getItemCount(): Int = devices.size

    inner class ViewHolder(private val binding: ItemDeviceBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(device: BluetoothDevice, name: String?) {
            binding.tvDeviceName.text = name ?: "Device ${device.address}"
            binding.tvDeviceAddress.text = device.address
            binding.root.setOnClickListener { onDeviceClick(device) }
        }
    }
}
