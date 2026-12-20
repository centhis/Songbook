// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.catalog

import android.view.ContextMenu
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.databinding.ListItemBinding

class ItemAdapter(
    private val open: (Item) -> Unit,
    private val menu: (ContextMenu, Item) -> Unit,
    private val showSongBadges: Boolean,
) : ListAdapter<Item, ItemAdapter.Holder>(object : DiffUtil.ItemCallback<Item>() {
    override fun areItemsTheSame(oldItem: Item, newItem: Item) = oldItem.source == newItem.source
    override fun areContentsTheSame(oldItem: Item, newItem: Item) = oldItem == newItem
}) {
    init {
        // The first layout can run before the document provider returns the catalog.
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    class Holder(val binding: ListItemBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ListItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        binding.songBadges.isVisible = showSongBadges
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.binding) {
        val item = getItem(position)
        name.text = item.name
        if (showSongBadges) {
            itemMp3TV.showAvailability(item.isMp3)
            itemGuitarTV.showAvailability(item.isGuitar)
            itemUkuleleTV.showAvailability(item.isUkulele)
        }
        root.setOnClickListener { open(item) }
        root.setOnCreateContextMenuListener { contextMenu, _, _ -> menu(contextMenu, item) }
    }

    private fun TextView.showAvailability(available: Boolean) {
        setBackgroundResource(if (available) R.drawable.catalog_badge_available else R.drawable.catalog_badge_unavailable)
        setTextColor(context.getColor(if (available) R.color.sb_accent else R.color.sb_muted))
        setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (available) R.drawable.catalog_check else R.drawable.catalog_minus,
            0, 0, 0
        )
        val description = if (available) R.string.catalog_badge_available else R.string.catalog_badge_unavailable
        contentDescription = context.getString(description, text)
    }
}
