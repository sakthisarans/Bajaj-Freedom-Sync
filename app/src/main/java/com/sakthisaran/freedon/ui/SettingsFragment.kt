package com.sakthisaran.freedon.ui

import android.app.NotificationManager
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.provider.ContactsContract
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.sakthisaran.freedon.BuildConfig
import com.sakthisaran.freedon.R
import com.sakthisaran.freedon.ble.GlobalVar
import com.sakthisaran.freedon.databinding.DialogMessageContactsBinding
import com.sakthisaran.freedon.databinding.FragmentSettingsBinding
import com.sakthisaran.freedon.music.MediaSessionListener
import com.sakthisaran.freedon.utils.AppConfigTransfer
import com.sakthisaran.freedon.utils.AppSettings
import com.sakthisaran.freedon.utils.MessageAlertFilter
import org.json.JSONException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val contactsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) showContactSelection()
        else Toast.makeText(requireContext(), R.string.message_alert_contacts_permission_required, Toast.LENGTH_SHORT).show()
    }
    private val callerIdPermissionsRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            updateCallerIdPermissions()
        }
    private val exportConfig = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) exportConfiguration(uri)
    }
    private val importConfig = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirmConfigurationImport(uri)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        AppSettings.load(requireContext())
        // Initialize switches with current values
        binding.switchRideTracking.isChecked = GlobalVar.isRideTrackingEnabled
        binding.switchBatteryGuard.isChecked = GlobalVar.isBatteryGuardEnabled
        binding.switchAutoDnd.isChecked = GlobalVar.isAutoDndEnabled

        // Set listeners
        binding.switchRideTracking.setOnCheckedChangeListener { _, isChecked ->
            AppSettings.setRideTracking(requireContext(), isChecked)
        }

        binding.switchBatteryGuard.setOnCheckedChangeListener { _, isChecked ->
            AppSettings.setBatteryGuard(requireContext(), isChecked)
        }

        binding.switchAutoDnd.setOnCheckedChangeListener { _, isChecked ->
            AppSettings.setAutoDnd(requireContext(), isChecked)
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

        binding.btnCallerIdPermission.setOnClickListener { manageCallerIdPermissions() }

        binding.btnAbout.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.about_title)
                .setMessage(getString(R.string.about_message, BuildConfig.VERSION_NAME))
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }

        binding.btnConfigureMessageAlert.setOnClickListener { showMessageAlertOptions() }
        binding.btnExportConfig.setOnClickListener { exportConfig.launch(CONFIG_FILE_NAME) }
        binding.btnImportConfig.setOnClickListener { importConfig.launch(arrayOf("application/json", "text/*")) }
        updateMessageAlertDescription()
        checkDndPermission()
        checkMusicPermission()
        updateCallerIdPermissions()
    }

    private fun showMessageAlertOptions() {
        val hasConfiguredContacts = MessageAlertFilter.configuredContacts(requireContext()).isNotEmpty()
        val actions = if (hasConfiguredContacts) {
            arrayOf(getString(R.string.message_alert_change_contacts), getString(R.string.message_alert_allow_all))
        } else {
            arrayOf(getString(R.string.message_alert_choose_contacts))
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.message_alert_title)
            .setItems(actions) { _, selected ->
                if (selected == 0) {
                    requestContactsForSelection()
                } else {
                    MessageAlertFilter.clearConfiguredContact(requireContext())
                    updateMessageAlertDescription()
                }
            }
            .show()
    }

    private fun requestContactsForSelection() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_CONTACTS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            showContactSelection()
        } else {
            contactsPermission.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    private fun showContactSelection() {
        val context = context ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val contacts = try {
                withContext(Dispatchers.IO) { loadPhoneContacts(context) }
            } catch (e: SecurityException) {
                Toast.makeText(context, R.string.message_alert_contacts_permission_required, Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (!isAdded) return@launch
            if (contacts.isEmpty()) {
                Toast.makeText(context, R.string.message_alert_no_contacts, Toast.LENGTH_SHORT).show()
                return@launch
            }
            showContactSelectionDialog(contacts)
        }
    }

    private fun loadPhoneContacts(context: Context): List<SelectableContact> {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val groupedContacts = linkedMapOf<String, MutablePhoneContact>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numberColumn = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val number = cursor.getString(numberColumn).orEmpty().trim()
                if (number.isBlank()) continue
                val id = cursor.getString(idColumn)
                val name = cursor.getString(nameColumn).orEmpty()
                val contact = groupedContacts.getOrPut(id) { MutablePhoneContact(name) }
                contact.numbers.add(number)
            }
        }
        return groupedContacts.map { (id, contact) ->
            SelectableContact(id, contact.name, contact.numbers.toList())
        }
    }

    private fun showContactSelectionDialog(contacts: List<SelectableContact>) {
        val selectedNumbers = MessageAlertFilter.configuredContacts(requireContext())
            .flatMap(MessageAlertFilter.Contact::numbers)
            .map { it.filter(Char::isDigit) }
            .toSet()
        val context = requireContext()
        val pickerBinding = DialogMessageContactsBinding.inflate(layoutInflater)
        val availableListHeightDp = (resources.displayMetrics.heightPixels / resources.displayMetrics.density).toInt() - 440
        pickerBinding.contactListContainer.layoutParams =
            pickerBinding.contactListContainer.layoutParams.apply {
                height = dp(availableListHeightDp.coerceIn(160, 320))
            }
        val adapter = MessageContactAdapter(context, contacts, selectedNumbers) { selectedCount ->
            pickerBinding.tvSelectedContactCount.text =
                getString(R.string.message_alert_selected_count, selectedCount)
        }
        pickerBinding.listMessageContacts.adapter = adapter
        pickerBinding.listMessageContacts.emptyView = pickerBinding.tvNoContactResults
        pickerBinding.etContactSearch.doAfterTextChanged { text -> adapter.filter(text?.toString().orEmpty()) }
        pickerBinding.btnSelectAllContacts.setOnClickListener { adapter.selectAll() }
        pickerBinding.btnClearContactSelection.setOnClickListener { adapter.clearSelection() }
        pickerBinding.tvSelectedContactCount.text =
            getString(R.string.message_alert_selected_count, adapter.selectedContacts().size)

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.message_alert_choose_contacts)
            .setView(pickerBinding.root)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.message_alert_save_contacts, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected = adapter.selectedContacts().map {
                    MessageAlertFilter.Contact(it.name, it.numbers)
                }
                if (selected.isEmpty()) {
                    Toast.makeText(context, R.string.message_alert_select_at_least_one, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                MessageAlertFilter.setConfiguredContacts(context, selected)
                updateMessageAlertDescription()
                Toast.makeText(context, R.string.message_alert_selection_saved, Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    private fun updateMessageAlertDescription() {
        val contacts = MessageAlertFilter.configuredContacts(requireContext())
        binding.tvMessageAlertDescription.text = if (contacts.isEmpty()) {
            getString(R.string.message_alert_all_senders)
        } else if (contacts.size == 1) {
            val contact = contacts.single()
            getString(
                R.string.message_alert_specific_sender,
                contact.name.ifBlank { contact.numbers.first() },
                contact.numbers.first()
            )
        } else {
            val selectedNames = contacts.take(3).joinToString(", ") { contact ->
                contact.name.ifBlank { contact.numbers.first() }
            }
            val remaining = contacts.size - 3
            val displayNames = if (remaining > 0) "$selectedNames +$remaining" else selectedNames
            getString(R.string.message_alert_multiple_senders, contacts.size, displayNames)
        }
    }

    private fun exportConfiguration(uri: Uri) {
        try {
            AppConfigTransfer.export(requireContext(), uri)
            Toast.makeText(requireContext(), R.string.config_export_success, Toast.LENGTH_SHORT).show()
        } catch (e: IOException) {
            showTransferError(R.string.config_export_failed, e)
        } catch (e: SecurityException) {
            showTransferError(R.string.config_export_failed, e)
        }
    }

    private fun importConfiguration(uri: Uri) {
        try {
            AppConfigTransfer.import(requireContext(), uri)
            binding.switchRideTracking.isChecked = GlobalVar.isRideTrackingEnabled
            binding.switchBatteryGuard.isChecked = GlobalVar.isBatteryGuardEnabled
            binding.switchAutoDnd.isChecked = GlobalVar.isAutoDndEnabled
            updateMessageAlertDescription()
            checkDndPermission()
            Toast.makeText(requireContext(), R.string.config_import_success, Toast.LENGTH_SHORT).show()
        } catch (e: IOException) {
            showTransferError(R.string.config_import_failed, e)
        } catch (e: JSONException) {
            showTransferError(R.string.config_import_failed, e)
        } catch (e: IllegalArgumentException) {
            showTransferError(R.string.config_import_failed, e)
        } catch (e: SecurityException) {
            showTransferError(R.string.config_import_failed, e)
        }
    }

    private fun confirmConfigurationImport(uri: Uri) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.config_import_confirm_title)
            .setMessage(R.string.config_import_confirm_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.config_import_button) { _, _ -> importConfiguration(uri) }
            .show()
    }

    private fun showTransferError(messageRes: Int, error: Exception) {
        Toast.makeText(
            requireContext(),
            getString(messageRes, error.message ?: getString(R.string.config_unknown_error)),
            Toast.LENGTH_LONG
        ).show()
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

    private fun missingCallerIdPermissions(): List<String> =
        CALLER_ID_PERMISSIONS.filter {
            ContextCompat.checkSelfPermission(requireContext(), it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }

    private fun updateCallerIdPermissions() {
        val missing = missingCallerIdPermissions()
        if (missing.isEmpty()) {
            binding.tvCallerIdPermissionStatus.setText(R.string.caller_id_permissions_granted)
            binding.btnCallerIdPermission.setText(R.string.caller_id_manage_permissions)
        } else {
            binding.tvCallerIdPermissionStatus.setText(R.string.caller_id_permissions_missing)
            val settingsRequired = hasRequestedCallerIdPermissions() &&
                missing.any { !shouldShowRequestPermissionRationale(it) }
            binding.btnCallerIdPermission.setText(
                if (settingsRequired) R.string.caller_id_open_settings else R.string.caller_id_grant_permissions
            )
        }
    }

    private fun manageCallerIdPermissions() {
        val missing = missingCallerIdPermissions()
        val settingsRequired = hasRequestedCallerIdPermissions() &&
            missing.any { !shouldShowRequestPermissionRationale(it) }
        if (missing.isEmpty() || settingsRequired) {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", requireContext().packageName, null)
            }
            startContext(intent)
        } else {
            requireContext().getSharedPreferences(CALLER_ID_PREFERENCES, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(CALLER_ID_PERMISSIONS_REQUESTED, true)
                .apply()
            callerIdPermissionsRequest.launch(missing.toTypedArray())
        }
    }

    private fun hasRequestedCallerIdPermissions(): Boolean =
        requireContext().getSharedPreferences(CALLER_ID_PREFERENCES, Context.MODE_PRIVATE)
            .getBoolean(CALLER_ID_PERMISSIONS_REQUESTED, false)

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
        updateCallerIdPermissions()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        const val CONFIG_FILE_NAME = "freedom-sync-config.json"
        const val CALLER_ID_PREFERENCES = "caller_id_permissions"
        const val CALLER_ID_PERMISSIONS_REQUESTED = "requested"
        val CALLER_ID_PERMISSIONS = arrayOf(
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_CONTACTS
        )
    }

    private data class MutablePhoneContact(
        val name: String,
        val numbers: LinkedHashSet<String> = linkedSetOf()
    )
}
