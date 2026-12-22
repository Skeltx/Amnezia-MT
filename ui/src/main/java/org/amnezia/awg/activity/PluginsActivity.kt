/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.activity

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.amnezia.awg.Application
import org.amnezia.awg.R
import org.amnezia.awg.engine.SingBoxBackend
import org.amnezia.awg.fragment.PluginDetailsSheet
import org.amnezia.awg.plugin.PluginInstaller
import org.amnezia.awg.plugin.PluginRepository
import org.amnezia.awg.plugin.RoutingPlugin
import org.amnezia.awg.theme.ThemeApplier
import org.amnezia.awg.tgws.TgWsController
import org.amnezia.awg.tgws.TgWsService
import org.amnezia.awg.util.ClipboardUtils
import org.amnezia.awg.util.UserKnobs

/**
 * Routing plugin manager. Plugins are rule packs downloaded from GitHub (a `plugins.json` pack);
 * nothing is shipped inside the APK. A plugin adds `direct`/`block` rules on top of the rules
 * from the routing screen.
 */
class PluginsActivity : AppCompatActivity(), PluginDetailsSheet.Listener {
    private lateinit var adapter: PluginAdapter
    private lateinit var addButton: ExtendedFloatingActionButton
    private var seeding = false
    private var refreshingOfficial = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeApplier.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_plugins)
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
            .setNavigationOnClickListener { finish() }

        adapter = PluginAdapter(::setEnabled, ::showDetails)
        findViewById<RecyclerView>(R.id.plugins).apply {
            layoutManager = LinearLayoutManager(this@PluginsActivity)
            adapter = this@PluginsActivity.adapter
        }
        addButton = findViewById(R.id.add_plugin)
        addButton.setOnClickListener { showAddDialog() }
    }

    override fun onResume() {
        super.onResume()
        if (TgWsController.isEnabled(this) && !TgWsService.running) {
            TgWsController.setEnabled(this, true)
        }
        reload()
        seedOfficialCatalogIfNeeded()
        refreshOfficialIfOutdated()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_plugins, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_refresh_catalog -> {
            install(PluginInstaller.OFFICIAL_CATALOG_URL, catalogRefresh = true)
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun reload() {
        val rows = mutableListOf<Row>()
        rows += Row.Header(getString(R.string.plugins_builtin))
        rows += Row.Item(builtinPlugin())
        rows += Row.Header(getString(R.string.plugins_installed))
        val installed = PluginRepository.installed()
        if (installed.isEmpty()) {
            rows += Row.Note(
                getString(if (seeding) R.string.plugins_loading_catalog else R.string.plugins_empty),
            )
        } else {
            installed.forEach { rows += Row.Item(it) }
        }
        adapter.submit(rows)
    }

    private fun builtinPlugin(): RoutingPlugin = RoutingPlugin(
        id = TgWsController.PLUGIN_ID,
        name = getString(R.string.tgws_title),
        description = getString(R.string.tgws_plugin_description),
        author = getString(R.string.tgws_plugin_author),
        version = 1,
        tags = listOf("Telegram", getString(R.string.tgws_tag_builtin)),
        rules = emptyList(),
        enabled = TgWsController.isEnabled(this),
    )

    /**
     * Installs the official catalog once for fresh users. Existing installs keep their enabled
     * state; [refreshOfficialIfOutdated] updates older packs (for example, packs installed before
     * tags were added).
     */
    private fun seedOfficialCatalogIfNeeded() {
        if (seeding) return
        lifecycleScope.launch {
            if (UserKnobs.pluginsSeeded.first()) return@launch
            if (PluginRepository.installed().isNotEmpty()) {
                UserKnobs.setPluginsSeeded(true)
                return@launch
            }
            seeding = true
            reload()
            try {
                PluginInstaller.install(PluginInstaller.OFFICIAL_CATALOG_URL)
                UserKnobs.setPluginsSeeded(true)
                reloadRouting()
            } catch (e: Throwable) {
                android.util.Log.w("AmneziaWG/Plugins", "official catalog failed", e)
            } finally {
                seeding = false
                reload()
            }
        }
    }

    private fun refreshOfficialIfOutdated() {
        if (refreshingOfficial || seeding) return
        val official = PluginRepository.installed()
            .firstOrNull { it.id == OFFICIAL_PLUGIN_ID } ?: return
        if (official.version >= PluginInstaller.OFFICIAL_CATALOG_PACK_VERSION) return
        refreshingOfficial = true
        lifecycleScope.launch {
            try {
                PluginInstaller.install(PluginInstaller.OFFICIAL_CATALOG_URL)
                reloadRouting()
                reload()
            } catch (e: Throwable) {
                android.util.Log.w("AmneziaWG/Plugins", "official catalog refresh failed", e)
            } finally {
                refreshingOfficial = false
            }
        }
    }

    private fun setEnabled(plugin: RoutingPlugin, enabled: Boolean) {
        if (plugin.id == TgWsController.PLUGIN_ID) {
            TgWsController.setEnabled(this, enabled)
            reload()
            return
        }
        if (!PluginRepository.setEnabled(plugin.id, enabled)) return
        reloadRouting()
        reload()
    }

    private fun showDetails(plugin: RoutingPlugin, focusDomains: Boolean) {
        if (plugin.id == TgWsController.PLUGIN_ID) {
            showTgWsDetails()
            return
        }
        PluginDetailsSheet.newInstance(plugin, focusDomains)
            .show(supportFragmentManager, "plugin_details")
    }

    private fun showTgWsDetails() {
        val enabled = TgWsController.isEnabled(this)
        val message = when {
            !enabled -> getString(R.string.tgws_details_disabled)
            TgWsService.running -> getString(R.string.tgws_details_running)
            else -> getString(R.string.tgws_details_starting)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tgws_title)
            .setMessage(message)
            .setPositiveButton(R.string.tgws_open_telegram) { _, _ ->
                if (!TgWsController.isEnabled(this)) {
                    TgWsController.setEnabled(this, true)
                    reload()
                    Handler(Looper.getMainLooper()).postDelayed({ openTelegram() }, 1200L)
                } else {
                    openTelegram()
                }
            }
            .setNeutralButton(R.string.tgws_copy_link) { _, _ ->
                ClipboardUtils.copyPlainText(
                    findViewById(R.id.plugins),
                    TgWsController.link(this),
                    getString(R.string.tgws_title),
                )
            }
            .setNegativeButton(R.string.theme_cancel, null)
            .show()
    }

    private fun openTelegram() {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(TgWsController.link(this)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: ActivityNotFoundException) {
            Snackbar.make(findViewById(R.id.plugins), R.string.tgws_no_telegram, Snackbar.LENGTH_LONG).show()
        }
    }

    override fun onPluginChanged() {
        reloadRouting()
        reload()
    }

    private fun showAddDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_plugin_source, null)
        val inputLayout = view.findViewById<TextInputLayout>(R.id.source_layout)
        val input = view.findViewById<TextInputEditText>(R.id.source_input)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.plugin_add_github)
            .setView(view)
            .setNegativeButton(R.string.theme_cancel, null)
            .setPositiveButton(R.string.theme_add) { _, _ ->
                val source = input.text?.toString().orEmpty()
                if (source.isBlank()) {
                    inputLayout.error = getString(R.string.plugin_source_empty)
                } else {
                    install(source)
                }
            }
            .show()
    }

    private fun install(source: String, catalogRefresh: Boolean = false) {
        if (PluginInstaller.resolve(source) == null) {
            Snackbar.make(findViewById(R.id.plugins), R.string.plugin_source_invalid, Snackbar.LENGTH_LONG).show()
            return
        }
        addButton.isEnabled = false
        addButton.text = getString(R.string.plugin_loading)
        lifecycleScope.launch {
            try {
                val installed = PluginInstaller.install(source)
                Snackbar.make(
                    findViewById(R.id.plugins),
                    getString(
                        if (catalogRefresh) R.string.plugin_catalog_updated else R.string.plugin_installed_count,
                        installed.size,
                    ),
                    Snackbar.LENGTH_LONG,
                ).show()
                reloadRouting()
                reload()
            } catch (e: Throwable) {
                android.util.Log.w("AmneziaWG/Plugins", "install failed for $source", e)
                Snackbar.make(
                    findViewById(R.id.plugins),
                    getString(R.string.plugin_install_error, e.message ?: "error"),
                    Snackbar.LENGTH_LONG,
                ).show()
            } finally {
                addButton.isEnabled = true
                addButton.text = getString(R.string.plugin_add_github)
            }
        }
    }

    private fun reloadRouting() {
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val backend = Application.getBackend()
                (backend as? SingBoxBackend)?.reloadRouting()
            }
        }
    }

    companion object {
        private const val OFFICIAL_PLUGIN_ID = "russian-domens"
    }

    private sealed class Row {
        data class Header(val title: String) : Row()
        data class Note(val text: String) : Row()
        data class Item(val plugin: RoutingPlugin) : Row()
    }

    private class PluginAdapter(
        private val onToggle: (RoutingPlugin, Boolean) -> Unit,
        private val onOpen: (RoutingPlugin, Boolean) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val rows = mutableListOf<Row>()

        fun submit(newRows: List<Row>) {
            rows.clear()
            rows.addAll(newRows)
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int): Int = when (rows[position]) {
            is Row.Header -> TYPE_HEADER
            is Row.Note -> TYPE_NOTE
            is Row.Item -> TYPE_ITEM
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                TYPE_HEADER -> SimpleHolder(inflater.inflate(R.layout.item_theme_header, parent, false))
                TYPE_NOTE -> SimpleHolder(inflater.inflate(R.layout.item_theme_empty, parent, false))
                else -> ItemHolder(inflater.inflate(R.layout.item_plugin, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Header -> (holder.itemView as TextView).text = row.title
                is Row.Note -> (holder.itemView as TextView).text = row.text
                is Row.Item -> (holder as ItemHolder).bind(row)
            }
        }

        override fun getItemCount(): Int = rows.size

        private class SimpleHolder(view: View) : RecyclerView.ViewHolder(view)

        private inner class ItemHolder(view: View) : RecyclerView.ViewHolder(view) {
            private val name: TextView = view.findViewById(R.id.name)
            private val meta: TextView = view.findViewById(R.id.meta)
            private val description: TextView = view.findViewById(R.id.description)
            private val tags: ChipGroup = view.findViewById(R.id.tags)
            private val tagsScroll: View = view.findViewById(R.id.tags_scroll)
            private val toggle: MaterialSwitch = view.findViewById(R.id.plugin_switch)

            fun bind(row: Row.Item) {
                val plugin = row.plugin
                name.text = plugin.name
                val parts = mutableListOf<String>()
                if (plugin.author.isNotBlank()) parts += plugin.author
                parts += itemView.context.getString(R.string.plugin_version, plugin.version)
                if (plugin.id == TgWsController.PLUGIN_ID) {
                    parts += itemView.context.getString(R.string.tgws_kind)
                } else {
                    parts += itemView.context.resources.getQuantityString(
                        R.plurals.plugin_rules_count,
                        plugin.rules.size,
                        plugin.rules.size,
                    )
                }
                meta.text = parts.joinToString(" · ")
                description.text = plugin.description
                description.visibility = if (plugin.description.isBlank()) View.GONE else View.VISIBLE

                tags.removeAllViews()
                tagsScroll.visibility = if (plugin.tags.isEmpty()) View.GONE else View.VISIBLE
                plugin.tags.forEach { tag ->
                    tags.addView(Chip(itemView.context).apply {
                        text = tag
                        isCheckable = false
                        isCloseIconVisible = false
                        setOnClickListener {
                            onOpen(plugin, tag.equals(DOMAIN_TAG, ignoreCase = true) ||
                                tag.equals("Domain", ignoreCase = true))
                        }
                    })
                }

                toggle.setOnCheckedChangeListener(null)
                toggle.isChecked = plugin.enabled
                toggle.setOnCheckedChangeListener { _, checked -> onToggle(plugin, checked) }
                itemView.setOnClickListener { onOpen(plugin, false) }
                itemView.setOnLongClickListener(null)
            }
        }

        companion object {
            private const val TYPE_HEADER = 0
            private const val TYPE_NOTE = 1
            private const val TYPE_ITEM = 2
            private const val DOMAIN_TAG = "Домен"
        }
    }
}
