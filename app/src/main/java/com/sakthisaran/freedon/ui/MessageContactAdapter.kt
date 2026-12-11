package com.sakthisaran.freedon.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.core.content.ContextCompat
import com.sakthisaran.freedon.R
import com.sakthisaran.freedon.databinding.ItemSelectableContactBinding

internal data class SelectableContact(
    val id: String,
    val name: String,
    val numbers: List<String>
)

internal class MessageContactAdapter(
    private val context: Context,
    private val contacts: List<SelectableContact>,
    selectedNumbers: Set<String>,
    private val onSelectionChanged: (Int) -> Unit
) : BaseAdapter() {
    private val selectedIds = contacts
        .filter { contact -> contact.numbers.any { it.filter(Char::isDigit) in selectedNumbers } }
        .mapTo(mutableSetOf()) { it.id }
    private var visibleContacts = contacts

    override fun getCount(): Int = visibleContacts.size

    override fun getItem(position: Int): SelectableContact = visibleContacts[position]

    override fun getItemId(position: Int): Long = getItem(position).id.hashCode().toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val binding = if (convertView == null) {
            ItemSelectableContactBinding.inflate(LayoutInflater.from(context), parent, false)
        } else {
            ItemSelectableContactBinding.bind(convertView)
        }
        val contact = getItem(position)
        val checked = contact.id in selectedIds
        val displayName = contact.name.ifBlank { contact.numbers.firstOrNull().orEmpty() }
        val displayNumbers = contact.numbers.joinToString(", ")

        binding.tvContactName.text = displayName
        binding.tvContactNumbers.text = displayNumbers
        binding.checkContact.setOnCheckedChangeListener(null)
        binding.checkContact.isChecked = checked
        binding.checkContact.contentDescription = context.getString(
            R.string.message_alert_contact_selection,
            displayName,
            displayNumbers
        )
        binding.contactCard.setCardBackgroundColor(
            ContextCompat.getColor(context, if (checked) R.color.primaryContainer else R.color.surface)
        )
        binding.contactCard.strokeColor = ContextCompat.getColor(
            context,
            if (checked) R.color.primary else R.color.onSurfaceVariant
        )
        binding.contactCard.strokeWidth = context.resources.getDimensionPixelSize(
            if (checked) R.dimen.contact_selection_stroke_selected else R.dimen.contact_selection_stroke
        )
        binding.contactCard.setOnClickListener { binding.checkContact.performClick() }
        binding.checkContact.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) selectedIds.add(contact.id) else selectedIds.remove(contact.id)
            binding.contactCard.setCardBackgroundColor(
                ContextCompat.getColor(context, if (isChecked) R.color.primaryContainer else R.color.surface)
            )
            binding.contactCard.strokeColor = ContextCompat.getColor(
                context,
                if (isChecked) R.color.primary else R.color.onSurfaceVariant
            )
            binding.contactCard.strokeWidth = context.resources.getDimensionPixelSize(
                if (isChecked) R.dimen.contact_selection_stroke_selected else R.dimen.contact_selection_stroke
            )
            onSelectionChanged(selectedIds.size)
        }
        return binding.root
    }

    fun filter(query: String) {
        val normalized = query.trim()
        visibleContacts = if (normalized.isEmpty()) {
            contacts
        } else {
            contacts.filter { contact ->
                contact.name.contains(normalized, ignoreCase = true) ||
                    contact.numbers.any { it.contains(normalized, ignoreCase = true) }
            }
        }
        notifyDataSetChanged()
    }

    fun selectAll() {
        selectedIds.addAll(contacts.map { it.id })
        notifyDataSetChanged()
        onSelectionChanged(selectedIds.size)
    }

    fun clearSelection() {
        selectedIds.clear()
        notifyDataSetChanged()
        onSelectionChanged(0)
    }

    fun selectedContacts(): List<SelectableContact> =
        contacts.filter { it.id in selectedIds }
}
