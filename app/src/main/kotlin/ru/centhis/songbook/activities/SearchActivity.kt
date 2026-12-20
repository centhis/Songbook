// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.MenuItem
import android.widget.Toast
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
import ru.centhis.songbook.parsing.FiveLadPage
import ru.centhis.songbook.parsing.SongPageParser
import java.util.Locale

class SearchActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySearchBinding
    private lateinit var fiveLadPage: FiveLadPage
    private lateinit var resultsAdapter: SearchSongResultAdapter
    private var searchJob: Job? = null
    private var results = emptyList<SearchSongResult>()
    private var isFiveLad = false
    private var artistName: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLibrary()) return
        binding = ActivitySearchBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        fiveLadPage = FiveLadPage(binding.searchWV)
        resultsAdapter = SearchSongResultAdapter(::openResult)
        binding.searchList.adapter = resultsAdapter
        isFiveLad = intent.getStringExtra(SettingsContract.SONG_SEARCH_SITE) == SettingsContract.FIND_5LAD
        if (isFiveLad) {
            setTitle(R.string.find_5lad)
            binding.searchBTN.isGone = true
            binding.searchET.doAfterTextChanged { showResults() }
            loadCatalog(SongPageParser.FIVE_LAD_ROOT, artist = null)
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
            artist == null -> loadCatalog(result.href, result.songName)
            result.songName == "..." -> loadCatalog(result.href, artist = null, returning = true)
            else -> openSong(result.copy(artistName = artist))
        }
    }

    private fun openSong(result: SearchSongResult) {
        startActivity(Intent(this, AddSongActivity::class.java).putExtra("item", result))
    }

    private fun loadCatalog(url: String, artist: String?, returning: Boolean = false) {
        search {
            val catalog = fiveLadPage.catalog(url, artistPage = artist != null)
            artistName = artist
            title = artist ?: getString(if (returning) R.string.find_AmDm else R.string.find_5lad)
            if (artist != null || returning) binding.searchET.text.clear()
            catalog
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
                    Toast.makeText(this@SearchActivity, "Something wrong with http answer", Toast.LENGTH_SHORT).show()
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
        finish()
        return true
    }

    override fun onDestroy() {
        searchJob?.cancel()
        if (::fiveLadPage.isInitialized) fiveLadPage.close()
        super.onDestroy()
    }

    private companion object {
        val TAG: String = SearchActivity::class.java.name
    }
}
