// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.catalog

import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.SearchText
import ru.centhis.songbook.data.SongHit
import ru.centhis.songbook.databinding.ListSearchResultBinding

internal class SearchResultAdapter(private val open: (Item) -> Unit) :
    ListAdapter<SongHit, SearchResultAdapter.Holder>(object : DiffUtil.ItemCallback<SongHit>() {
        override fun areItemsTheSame(oldItem: SongHit, newItem: SongHit) = oldItem.song.source == newItem.song.source
        override fun areContentsTheSame(oldItem: SongHit, newItem: SongHit) = oldItem == newItem
    }) {
    init { stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY }

    class Holder(val binding: ListSearchResultBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ListSearchResultBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.binding) {
        val hit = getItem(position)
        title.display(hit.title)
        artist.display(hit.artist)
        excerpt.isVisible = hit.excerpt != null
        hit.excerpt?.let { excerpt.display(it) }
        root.setOnClickListener { open(hit.song) }
    }

    private fun TextView.display(value: SearchText) {
        val background = context.getColor(R.color.sb_tint)
        val foreground = context.getColor(R.color.sb_accent)
        text = SpannableString(value.text).apply {
            for (range in value.highlights) {
                setSpan(BackgroundColorSpan(background), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(foreground), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }
}
