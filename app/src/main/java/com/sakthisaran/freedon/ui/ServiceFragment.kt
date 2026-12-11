package com.sakthisaran.freedon.ui

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import com.google.android.material.snackbar.Snackbar
import com.sakthisaran.freedon.R
import com.sakthisaran.freedon.databinding.FragmentServiceBinding
import com.sakthisaran.freedon.utils.ServiceReminderStore
import java.text.DateFormat
import java.util.Calendar
import java.util.Locale

class ServiceFragment : Fragment() {

    private var _binding: FragmentServiceBinding? = null
    private val binding get() = _binding!!
    private var lastServiceDateMillis = 0L

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentServiceBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loadSavedValues()

        binding.btnLastServiceDate.setOnClickListener { showDatePicker() }
        binding.btnSaveService.setOnClickListener { saveServiceDetails() }
        binding.etLastServiceOdo.doAfterTextChanged {
            binding.tilLastServiceOdo.error = null
            updateReminderSummary()
        }
        binding.etCurrentOdo.doAfterTextChanged {
            binding.tilCurrentOdo.error = null
            updateReminderSummary()
        }
        binding.etServiceInterval.doAfterTextChanged {
            binding.tilServiceInterval.error = null
            updateReminderSummary()
        }
    }

    private fun loadSavedValues() {
        val savedValues = ServiceReminderStore.load(requireContext())
        lastServiceDateMillis = savedValues?.lastServiceDateMillis ?: 0L
        binding.etLastServiceOdo.setText(savedValues?.lastServiceOdo.orEmpty())
        binding.etCurrentOdo.setText(savedValues?.currentOdo.orEmpty())
        binding.etServiceInterval.setText(savedValues?.serviceInterval.orEmpty())
        updateDateButton()
        updateReminderSummary()
    }

    private fun showDatePicker() {
        val initialDate = Calendar.getInstance().apply {
            if (lastServiceDateMillis > 0L) timeInMillis = lastServiceDateMillis
        }
        val dialog = DatePickerDialog(
            requireContext(),
            { _, year, month, day ->
                lastServiceDateMillis = Calendar.getInstance().apply {
                    set(year, month, day, 0, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                updateDateButton()
                binding.tvLastServiceDateError.isVisible = false
                updateReminderSummary()
            },
            initialDate.get(Calendar.YEAR),
            initialDate.get(Calendar.MONTH),
            initialDate.get(Calendar.DAY_OF_MONTH)
        )
        dialog.datePicker.maxDate = System.currentTimeMillis()
        dialog.show()
    }

    private fun updateDateButton() {
        binding.btnLastServiceDate.text = if (lastServiceDateMillis > 0L) {
            DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault())
                .format(lastServiceDateMillis)
        } else {
            getString(R.string.service_choose_date)
        }
    }

    private fun saveServiceDetails() {
        val lastServiceOdo = binding.etLastServiceOdo.text?.toString()?.trim()?.toDoubleOrNull()
        val currentOdo = binding.etCurrentOdo.text?.toString()?.trim()?.toDoubleOrNull()
        val serviceInterval = binding.etServiceInterval.text?.toString()?.trim()?.toDoubleOrNull()
        var isValid = true

        binding.tvLastServiceDateError.isVisible = lastServiceDateMillis <= 0L
        if (lastServiceDateMillis <= 0L) isValid = false

        if (lastServiceOdo == null || !lastServiceOdo.isFinite() || lastServiceOdo < 0.0) {
            binding.tilLastServiceOdo.error = getString(R.string.service_invalid_last_odo)
            isValid = false
        }
        if (currentOdo == null || !currentOdo.isFinite() || currentOdo < 0.0) {
            binding.tilCurrentOdo.error = getString(R.string.service_invalid_current_odo)
            isValid = false
        }
        if (serviceInterval == null || !serviceInterval.isFinite() || serviceInterval <= 0.0) {
            binding.tilServiceInterval.error = getString(R.string.service_invalid_interval)
            isValid = false
        }
        if (lastServiceOdo != null && currentOdo != null && currentOdo < lastServiceOdo) {
            binding.tilCurrentOdo.error = getString(R.string.service_current_odo_too_low)
            isValid = false
        }
        if (!isValid || lastServiceOdo == null || currentOdo == null || serviceInterval == null) return

        ServiceReminderStore.save(
            requireContext(),
            ServiceReminderStore.Values(
                lastServiceDateMillis = lastServiceDateMillis,
                lastServiceOdo = lastServiceOdo.toString(),
                currentOdo = currentOdo.toString(),
                serviceInterval = serviceInterval.toString()
            )
        )

        updateReminderSummary()
        Snackbar.make(binding.root, R.string.service_details_saved, Snackbar.LENGTH_SHORT).show()
    }

    private fun updateReminderSummary() {
        val lastServiceOdo = binding.etLastServiceOdo.text?.toString()?.trim()?.toDoubleOrNull()
        val currentOdo = binding.etCurrentOdo.text?.toString()?.trim()?.toDoubleOrNull()
        val serviceInterval = binding.etServiceInterval.text?.toString()?.trim()?.toDoubleOrNull()

        if (lastServiceOdo == null || currentOdo == null || serviceInterval == null ||
            !lastServiceOdo.isFinite() || !currentOdo.isFinite() || !serviceInterval.isFinite() ||
            lastServiceOdo < 0.0 || currentOdo < lastServiceOdo || serviceInterval <= 0.0
        ) {
            binding.tvReminderSummary.text = getString(R.string.service_summary_incomplete)
            return
        }

        val nextServiceOdo = lastServiceOdo + serviceInterval
        val remaining = nextServiceOdo - currentOdo
        binding.tvReminderSummary.text = if (remaining > 0.0) {
            getString(
                R.string.service_summary_remaining,
                formatKilometers(nextServiceOdo),
                formatKilometers(remaining)
            )
        } else {
            getString(
                R.string.service_summary_due,
                formatKilometers(nextServiceOdo),
                formatKilometers(-remaining)
            )
        }
    }

    private fun formatKilometers(value: Double): String =
        String.format(Locale.getDefault(), "%.1f", value)

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

}
