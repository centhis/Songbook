// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.inputmethod.EditorInfo
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.catalog.LibrarySearchViewModel
import ru.centhis.songbook.catalog.SearchResultAdapter
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.databinding.ActivityLibrarySearchBinding

class LibrarySearchActivity : AppCompatActivity() {
    private val search by viewModels<LibrarySearchViewModel> {
        viewModelFactory {
            initializer { LibrarySearchViewModel(SongLibrary.from(this@LibrarySearchActivity)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLibrary()) return
        val binding = ActivityLibrarySearchBinding.inflate(layoutInflater)
        setSongbookContent(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        with(binding) {
            val keyboard = WindowCompat.getInsetsController(window, query)
            val adapter = SearchResultAdapter { song ->
                keyboard.hide(WindowInsetsCompat.Type.ime())
                startActivity(Intent(this@LibrarySearchActivity, TextSongActivity::class.java)
                    .putExtra("item", song).putExtra(FROM_SEARCH, true))
            }
            results.adapter = adapter
            results.itemAnimator = null
            var resetPosition = false
            query.doAfterTextChanged {
                if (lifecycle.currentState == Lifecycle.State.RESUMED) resetPosition = true
                clearQuery.isVisible = !it.isNullOrEmpty()
                search.search(it.toString())
            }
            if (savedInstanceState == null) {
                query.setText(intent.getStringExtra(QUERY).orEmpty())
                query.setSelection(query.length())
                if (query.text.isBlank()) {
                    query.requestFocus()
                    keyboard.show(WindowInsetsCompat.Type.ime())
                }
            }
            query.setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
                keyboard.hide(WindowInsetsCompat.Type.ime())
                true
            }
            clearQuery.setOnClickListener {
                query.text.clear()
                query.requestFocus()
                keyboard.show(WindowInsetsCompat.Type.ime())
            }
            retry.setOnClickListener { search.refresh() }
            lifecycleScope.launch {
                // The framework restores the query after onStart. Collect only once it can match the retained results.
                repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    search.results.collect { state ->
                        if (state.query != query.text.toString().trim()) return@collect
                        render(state)
                        adapter.submitList(state.matches) {
                            if (resetPosition && state.query == query.text.toString().trim()) {
                                results.scrollToPosition(0)
                                resetPosition = false
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onRestart() {
        super.onRestart()
        if (!isFinishing) search.refresh()
    }

    private fun ActivityLibrarySearchBinding.render(state: LibrarySearchViewModel.Results) {
        progress.isInvisible = !state.loading
        retry.isVisible = !state.loading && (state.failed || state.incomplete)
        val message = when {
            state.failed -> getString(R.string.library_search_error)
            state.query.isEmpty() -> getString(R.string.library_search_prompt)
            state.matches.isNotEmpty() -> getString(R.string.library_search_count, state.matches.size)
            state.loading -> getString(R.string.library_search_loading)
            else -> getString(R.string.library_search_none)
        }
        status.text = if (state.incomplete) message + "\n" + getString(R.string.library_search_partial) else message
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        finish()
        return true
    }

    internal companion object {
        const val QUERY = "libraryQuery"
        const val FROM_SEARCH = "fromLibrarySearch"
    }
}
