package ru.centhis.songbook.activities

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.ContextMenu
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.recyclerview.widget.RecyclerView
import java.io.IOException
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.catalog.CatalogViewModel
import ru.centhis.songbook.catalog.ItemAdapter
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.LibraryLocation
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.databinding.ActivityCatalogBinding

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
        if (this is ListSongActivity) {
            val selected = artist ?: return finish()
            title = selected.name
            supportActionBar?.setDisplayHomeAsUpEnabled(true)
        }
        val binding = ActivityCatalogBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.setupFolder.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                catalog.unavailable.collect { unavailable ->
                    binding.setupFolder.isVisible = unavailable || (artist == null &&
                        LibraryLocation.selected(this@CatalogActivity) == null)
                    binding.setupFolder.setText(if (unavailable) R.string.folder_retry else R.string.folder_setup)
                }
            }
        }
        bindCatalog(binding.mainSearchET, binding.list)
    }

    private fun bindCatalog(search: EditText, list: RecyclerView) {
        val adapter = ItemAdapter(::open, ::contextMenu)
        list.adapter = adapter
        search.doAfterTextChanged { catalog.search(it.toString()) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                catalog.refresh()
                catalog.results.collect { adapter.submitList(it) }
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

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_settings -> startActivity(Intent(this, SettingsActivity::class.java))
            R.id.find_AmDm -> search(SettingsContract.FIND_AMDM)
            R.id.find_5lad -> search(SettingsContract.FIND_5LAD)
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
                        val empty = catalog.delete(item, prefs)
                        if (empty && !deletingArtist) startActivity(Intent(this@CatalogActivity, MainActivity::class.java))
                        else catalog.refresh()
                    } catch (e: IOException) {
                        Log.e("Catalog", "Cannot delete item", e)
                    }
                }
            }.show()
    }
}
