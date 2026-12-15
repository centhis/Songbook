package ru.centhis.songbook.catalog

import ru.centhis.songbook.data.Item

import android.graphics.Typeface
import android.view.ContextMenu
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import ru.centhis.songbook.R
import ru.centhis.songbook.databinding.ListItemBinding

class ItemAdapter(
    private val open: (Item) -> Unit,
    private val menu: (ContextMenu, Item) -> Unit
) : ListAdapter<Item, ItemAdapter.Holder>(object : DiffUtil.ItemCallback<Item>() {
    override fun areItemsTheSame(oldItem: Item, newItem: Item) = oldItem.source == newItem.source
    override fun areContentsTheSame(oldItem: Item, newItem: Item) = oldItem == newItem
}) {
    class Holder(val binding: ListItemBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ListItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.binding) {
        val item = getItem(position)
        name.text = item.name
        itemMp3TV.setBackgroundResource(if (item.isMp3) R.color.white else R.color.yellow)
        itemMp3TV.setTypeface(null, if (item.isMp3) Typeface.BOLD else Typeface.NORMAL)
        itemGuitarTV.showInstrument(item.isGuitar)
        itemUkuleleTV.showInstrument(item.isUkulele)
        root.setOnClickListener { open(item) }
        name.setOnClickListener { open(item) }
        root.setOnCreateContextMenuListener { contextMenu, _, _ -> menu(contextMenu, item) }
        name.setOnLongClickListener { root.showContextMenu() }
    }

    private fun TextView.showInstrument(present: Boolean) {
        setTextColor(context.getColor(if (present) R.color.black else R.color.gray))
        setTypeface(null, if (present) Typeface.BOLD else Typeface.NORMAL)
    }
}
