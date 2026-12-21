// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.ContextMenu
import android.view.Menu
import android.view.MenuItem
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.IOException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.SongbookApplication
import ru.centhis.songbook.catalog.CatalogViewModel
import ru.centhis.songbook.catalog.ItemAdapter
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.databinding.ActivityCatalogBinding

internal fun AppCompatActivity.artistsIntent() = Intent(this, MainActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

class MainActivity : CatalogActivity()

class ListSongActivity : CatalogActivity() {
    override fun selectedArtist(): Item? {
        val item = IntentCompat.getSerializableExtra(intent, "item", Item::class.java)
        if (item != null) {
            prefs.edit()
                .putString(SettingsContract.CURRENT_AUTHOR, item.name)
                .putString(SettingsContract.CURRENT_SOURCE, item.source)
                .apply()
            return item
        }
        return Item(
            prefs.getString(SettingsContract.CURRENT_AUTHOR, null) ?: return null,
            prefs.getString(SettingsContract.CURRENT_SOURCE, null) ?: return null,
            "folder"
        )
    }
}

sealed class CatalogActivity : AppCompatActivity() {
    protected val prefs by lazy { getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE) }
    protected open fun selectedArtist(): Item? = null
    private val artist by lazy { selectedArtist() }
    private val catalog by viewModels<CatalogViewModel> {
        viewModelFactory {
            initializer { CatalogViewModel(SongLibrary.from(this@CatalogActivity), artist) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLibrary()) return
        if (this is ListSongActivity) {
            val selected = artist ?: return finish()
            title = selected.name
            supportActionBar?.setDisplayHomeAsUpEnabled(true)
        }
        val binding = ActivityCatalogBinding.inflate(layoutInflater)
        setSongbookContent(binding.root)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                catalog.unavailable.collect { unavailable ->
                    if (unavailable) openFolderSettings()
                }
            }
        }
        binding.librarySearch.setOnClickListener {
            startActivity(Intent(this, LibrarySearchActivity::class.java)
                .putExtra(LibrarySearchActivity.QUERY, binding.mainSearchET.text.toString()))
        }
        binding.bindCatalog()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                (application as SongbookApplication).updates.state
                    .map { it.release != null }
                    .distinctUntilChanged()
                    .collect { invalidateOptionsMenu() }
            }
        }
    }

    private fun ActivityCatalogBinding.bindCatalog() {
        val adapter = ItemAdapter(::open, ::contextMenu, showSongBadges = artist != null)
        list.adapter = adapter
        alphabetIndex.bind(list, letterPreview)
        mainSearchET.doAfterTextChanged { catalog.search(it.toString()) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                catalog.refresh()
                catalog.results.collect { results ->
                    adapter.submitList(results) { alphabetIndex.submit(adapter.currentList) }
                }
            }
        }
    }

    private fun open(item: Item) {
        val destination = if (artist == null) ListSongActivity::class.java else TextSongActivity::class.java
        startActivity(Intent(this, destination).putExtra("item", item))
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.songbook_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_update)?.isVisible = (application as SongbookApplication).updates.state.value.release != null
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> startActivity(artistsIntent())
            R.id.action_settings -> startActivity(Intent(this, SettingsActivity::class.java))
            R.id.find_AmDm -> search(SettingsContract.FIND_AMDM)
            R.id.find_5lad -> search(SettingsContract.FIND_5LAD)
            R.id.action_update, R.id.action_about -> {
                if (supportFragmentManager.findFragmentByTag("about") == null) {
                    AboutDialog().show(supportFragmentManager, "about")
                }
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun search(site: String) {
        startActivity(Intent(this, SearchActivity::class.java).putExtra(SettingsContract.SONG_SEARCH_SITE, site))
    }

    private fun contextMenu(menu: ContextMenu, item: Item) {
        if (artist != null) {
            menu.add(R.string.edit).setOnMenuItemClickListener {
                edit(item, SettingsContract.SONG_EDIT_VERSION_GUITAR)
                true
            }
            val label = if (item.isUkulele) R.string.edit_ukulele_version else R.string.add_ukulele_version
            menu.add(label).setOnMenuItemClickListener {
                edit(item, SettingsContract.SONG_EDIT_VERSION_UKULELE)
                true
            }
        }
        menu.add(R.string.text_song_delete_song).setOnMenuItemClickListener {
            confirmDeletion(item)
            true
        }
    }

    private fun edit(item: Item, version: String) {
        startActivity(Intent(this, EditTextActivity::class.java)
            .putExtra("item", item)
            .putExtra(SettingsContract.SONG_EDIT_VERSION, version))
    }

    private fun confirmDeletion(item: Item) {
        val deletingArtist = artist == null
        val message = if (deletingArtist) R.string.alert_dialog_delete_artist_message_start
                      else R.string.alert_dialog_delete_song_message_start
        AlertDialog.Builder(this)
            .setTitle(if (deletingArtist) R.string.alert_dialog_delete_artist_title else R.string.alert_dialog_delete_song_title)
            .setMessage(getString(message) + item.name + getString(R.string.alert_dialog_delete_song_message_end))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.yes) { _, _ ->
                lifecycleScope.launch {
                    try {
                        val empty = catalog.delete(item)
                        if (empty && !deletingArtist) startActivity(artistsIntent())
                        else catalog.refresh()
                    } catch (e: IOException) {
                        Log.e("Catalog", "Cannot delete item", e)
                    }
                }
            }.show()
    }
}
