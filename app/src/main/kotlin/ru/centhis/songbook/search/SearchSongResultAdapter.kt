// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.search

import ru.centhis.songbook.data.SearchSongResult

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isGone
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import ru.centhis.songbook.databinding.ListSearchSongResultBinding

internal class SearchSongResultAdapter(private val onItemClick: (SearchSongResult) -> Unit) :
    ListAdapter<SearchSongResult, SearchSongResultAdapter.ViewHolder>(ResultDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(ListSearchSongResultBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        holder.binding.songNameTV.text = item.songName
        holder.binding.artistNameTV.text = item.artistName
        holder.binding.artistNameTV.isGone = item.artistName.isBlank()
        holder.binding.root.setOnClickListener { onItemClick(item) }
    }

    class ViewHolder(val binding: ListSearchSongResultBinding) : RecyclerView.ViewHolder(binding.root)

    private object ResultDiff : DiffUtil.ItemCallback<SearchSongResult>() {
        override fun areItemsTheSame(oldItem: SearchSongResult, newItem: SearchSongResult) =
            oldItem.href == newItem.href

        override fun areContentsTheSame(oldItem: SearchSongResult, newItem: SearchSongResult) =
            oldItem == newItem
    }
}
