/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.activity

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import org.amnezia.awg.R
import org.amnezia.awg.theme.ThemeApplier
import org.amnezia.awg.theme.ThemeInstaller
import org.amnezia.awg.theme.ThemePreset
import org.amnezia.awg.theme.ThemeRepository
import org.amnezia.awg.util.UserKnobs

/**
 * Colour-scheme picker. Built-in presets are compiled into the app; extra themes are downloaded
 * from a GitHub repository (a `themes.json` pack) and stored locally.
 */
class ThemesActivity : AppCompatActivity() {
    private lateinit var adapter: ThemeAdapter
    private lateinit var addButton: ExtendedFloatingActionButton

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeApplier.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_themes)
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
            .setNavigationOnClickListener { finish() }

        adapter = ThemeAdapter(::applyTheme, ::confirmDelete)
        findViewById<RecyclerView>(R.id.themes).apply {
            layoutManager = LinearLayoutManager(this@ThemesActivity)
            adapter = this@ThemesActivity.adapter
        }
        addButton = findViewById(R.id.add_theme)
        addButton.setOnClickListener { showAddDialog() }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun reload() {
        val activeId = ThemeApplier.active().id
        val rows = mutableListOf<Row>()
        if (!ThemeApplier.isSupported()) {
            rows += Row.Note(getString(R.string.theme_android_12_note))
        }
        rows += Row.Header(getString(R.string.themes_builtin))
        ThemeRepository.builtIns().forEach { rows += Row.Item(it, it.id == activeId) }

        val installed = ThemeRepository.installed()
        rows += Row.Header(getString(R.string.themes_installed))
        if (installed.isEmpty()) {
            rows += Row.Note(getString(R.string.themes_empty))
        } else {
            installed.forEach { rows += Row.Item(it, it.id == activeId) }
        }
        adapter.submit(rows)
    }

    private fun applyTheme(preset: ThemePreset) {
        if (preset.id == ThemeApplier.active().id) return
        lifecycleScope.launch {
            UserKnobs.setThemePreset(preset.id)
            ThemeApplier.setActive(preset)
            Snackbar.make(findViewById(R.id.themes), R.string.theme_applied, Snackbar.LENGTH_SHORT).show()
            restartTask()
        }
    }

    private fun confirmDelete(preset: ThemePreset) {
        if (preset.builtIn) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.theme_delete_title)
            .setMessage(getString(R.string.theme_delete_message, preset.title(this)))
            .setNegativeButton(R.string.theme_cancel, null)
            .setPositiveButton(R.string.theme_delete) { _, _ ->
                ThemeRepository.remove(preset.id)
                if (ThemeApplier.active().id == preset.id) {
                    ThemeApplier.setActive(ThemePreset.DEFAULT)
                    lifecycleScope.launch {
                        UserKnobs.setThemePreset(ThemePreset.ID_DEFAULT)
                        restartTask()
                    }
                } else {
                    reload()
                }
            }
            .show()
    }

    private fun showAddDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_theme_source, null)
        val inputLayout = view.findViewById<TextInputLayout>(R.id.source_layout)
        val input = view.findViewById<TextInputEditText>(R.id.source_input)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.theme_add_github)
            .setView(view)
            .setNegativeButton(R.string.theme_cancel, null)
            .setPositiveButton(R.string.theme_add) { _, _ ->
                val source = input.text?.toString().orEmpty()
                if (source.isBlank()) {
                    inputLayout.error = getString(R.string.theme_source_empty)
                } else {
                    install(source)
                }
            }
            .show()
    }

    private fun install(source: String) {
        if (ThemeInstaller.resolve(source) == null) {
            Snackbar.make(findViewById(R.id.themes), R.string.theme_source_invalid, Snackbar.LENGTH_LONG).show()
            return
        }
        addButton.isEnabled = false
        addButton.text = getString(R.string.theme_loading)
        lifecycleScope.launch {
            try {
                val installed = ThemeInstaller.install(source)
                Snackbar.make(
                    findViewById(R.id.themes),
                    getString(R.string.theme_installed_count, installed.size),
                    Snackbar.LENGTH_LONG,
                ).show()
                reload()
            } catch (e: Throwable) {
                android.util.Log.w("AmneziaWG/Themes", "install failed for $source", e)
                Snackbar.make(
                    findViewById(R.id.themes),
                    getString(R.string.theme_install_error, e.message ?: "error"),
                    Snackbar.LENGTH_LONG,
                ).show()
            } finally {
                addButton.isEnabled = true
                addButton.text = getString(R.string.theme_add_github)
            }
        }
    }

    private fun restartTask() {
        val intent = Intent(this, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(intent)
        finish()
    }

    private sealed class Row {
        data class Header(val title: String) : Row()
        data class Note(val text: String) : Row()
        data class Item(val preset: ThemePreset, val active: Boolean) : Row()
    }

    private class ThemeAdapter(
        private val onClick: (ThemePreset) -> Unit,
        private val onLongClick: (ThemePreset) -> Unit,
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
                else -> ItemHolder(inflater.inflate(R.layout.item_theme, parent, false))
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
            private val swatch: View = view.findViewById(R.id.swatch)
            private val name: TextView = view.findViewById(R.id.name)
            private val author: TextView = view.findViewById(R.id.author)
            private val check: View = view.findViewById(R.id.check)

            fun bind(row: Row.Item) {
                val preset = row.preset
                val context = itemView.context
                name.text = preset.title(context)
                author.text = preset.author.orEmpty()
                author.visibility = if (preset.author.isNullOrBlank()) View.GONE else View.VISIBLE
                check.visibility = if (row.active) View.VISIBLE else View.GONE

                val color = preset.seed ?: MaterialColors.getColor(
                    swatch,
                    if (preset.id == ThemePreset.ID_DYNAMIC) {
                        com.google.android.material.R.attr.colorTertiary
                    } else {
                        com.google.android.material.R.attr.colorPrimary
                    },
                )
                swatch.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }

                itemView.setOnClickListener { onClick(preset) }
                itemView.setOnLongClickListener {
                    onLongClick(preset)
                    true
                }
            }
        }

        companion object {
            private const val TYPE_HEADER = 0
            private const val TYPE_NOTE = 1
            private const val TYPE_ITEM = 2
        }
    }
}
