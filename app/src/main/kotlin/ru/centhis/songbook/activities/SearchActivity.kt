// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isGone
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.data.SearchSongResult
import ru.centhis.songbook.search.SearchSongResultAdapter
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.databinding.ActivitySearchBinding
import ru.centhis.songbook.parsing.AmDm
import ru.centhis.songbook.parsing.FiveLad
import java.util.Locale

class SearchActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySearchBinding
    private lateinit var resultsAdapter: SearchSongResultAdapter
    private var searchJob: Job? = null
    private var results = emptyList<SearchSongResult>()
    private var isFiveLad = false
    private var artistName: String? = null
    private var artists = emptyList<SearchSongResult>()
    private val backToArtists = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            isEnabled = false
            artistName = null
            setTitle(R.string.find_5lad)
            results = artists
            binding.searchET.text.clear()
            showResults()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLibrary()) return
        binding = ActivitySearchBinding.inflate(layoutInflater)
        setSongbookContent(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        resultsAdapter = SearchSongResultAdapter(::openResult)
        binding.searchList.adapter = resultsAdapter
        isFiveLad = intent.getStringExtra(SettingsContract.SONG_SEARCH_SITE) == SettingsContract.FIND_5LAD
        if (isFiveLad) {
            setTitle(R.string.find_5lad)
            onBackPressedDispatcher.addCallback(this, backToArtists)
            binding.searchBTN.setText(R.string.five_lad_retry)
            binding.searchBTN.setOnClickListener { loadArtists() }
            binding.searchET.doAfterTextChanged { showResults() }
            loadArtists()
        } else {
            setTitle(R.string.find_AmDm)
            binding.searchBTN.setOnClickListener {
                val query = binding.searchET.text.toString()
                search { AmDm.search(query) }
            }
        }
    }

    private fun openResult(result: SearchSongResult) {
        if (searchJob?.isActive == true || result !in results) return
        val artist = artistName
        when {
            !isFiveLad -> openSong(result)
            artist == null -> search {
                val songs = FiveLad.catalog(result.href)
                artistName = result.songName
                title = result.songName
                backToArtists.isEnabled = true
                binding.searchET.text.clear()
                songs
            }
            result.href == FiveLad.CATALOG -> backToArtists.handleOnBackPressed()
            else -> openSong(result.copy(artistName = artist))
        }
    }

    private fun openSong(result: SearchSongResult) {
        startActivity(Intent(this, AddSongActivity::class.java).putExtra("item", result))
    }

    private fun loadArtists() {
        binding.searchBTN.isGone = true
        search {
            FiveLad.catalog().also { artists = it }
        }
    }

    private fun search(load: suspend () -> List<SearchSongResult>) {
        if (searchJob?.isActive == true) return
        searchJob = lifecycleScope.launch {
            val dialog = showLoadingDialog()
            try {
                results = load()
                showResults()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "onError: ", error)
                if (isFiveLad) {
                    binding.searchBTN.isGone = artists.isNotEmpty()
                    Toast.makeText(this@SearchActivity, R.string.five_lad_catalog_error, Toast.LENGTH_LONG).show()
                }
            } finally {
                dialog.dismiss()
            }
        }
    }

    private fun showResults() {
        val query = binding.searchET.text.toString().lowercase(Locale.ROOT)
        val shown = if (isFiveLad && query.isNotEmpty()) {
            results.filter { it.songName.lowercase(Locale.ROOT).contains(query) }
        } else {
            results
        }
        resultsAdapter.submitList(shown)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    override fun onDestroy() {
        searchJob?.cancel()
        super.onDestroy()
    }

    private companion object {
        val TAG: String = SearchActivity::class.java.name
    }
}
