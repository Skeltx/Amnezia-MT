/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.button.MaterialButton
import org.amnezia.awg.R
import org.amnezia.awg.engine.RoutingRuleType
import org.amnezia.awg.plugin.PluginRepository
import org.amnezia.awg.plugin.PluginRule
import org.amnezia.awg.plugin.RoutingPlugin
import org.amnezia.awg.util.ClipboardUtils

/**
 * Read-only plugin card with the full description, tags and every rule in the pack.
 * Domain-tagged packs also get a dedicated block with all domains and a copy button.
 */
class PluginDetailsSheet : BottomSheetDialogFragment() {
    interface Listener {
        fun onPluginChanged()
    }

    private val pluginId: String?
        get() = arguments?.getString(ARG_ID)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.dialog_plugin_details, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val id = pluginId
        val plugin = id?.let { PluginRepository.installed().firstOrNull { it.id == id } }
        if (plugin == null) {
            dismiss()
            return
        }
        bind(view, plugin)
        if (arguments?.getBoolean(ARG_FOCUS_DOMAINS) == true) {
            view.post {
                val section = view.findViewById<View>(R.id.domains_section)
                view.findViewById<NestedScrollView>(R.id.details_scroll)
                    .smoothScrollTo(0, section.top)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    private fun bind(view: View, plugin: RoutingPlugin) {
        view.findViewById<TextView>(R.id.name).text = plugin.name

        val meta = mutableListOf<String>()
        if (plugin.author.isNotBlank()) meta += plugin.author
        meta += getString(R.string.plugin_version, plugin.version)
        meta += resources.getQuantityString(
            R.plurals.plugin_rules_count,
            plugin.rules.size,
            plugin.rules.size,
        )
        view.findViewById<TextView>(R.id.meta).text = meta.joinToString(" · ")

        val tagGroup = view.findViewById<ChipGroup>(R.id.tags)
        tagGroup.removeAllViews()
        tagGroup.visibility = if (plugin.tags.isEmpty()) View.GONE else View.VISIBLE
        plugin.tags.forEach { tag ->
            tagGroup.addView(Chip(requireContext()).apply {
                text = tag
                isCheckable = false
                isCloseIconVisible = false
                setOnClickListener {
                    if (isDomainTag(tag)) {
                        scrollToDomains(view)
                    }
                }
            })
        }

        view.findViewById<TextView>(R.id.description).text = plugin.description.ifBlank {
            getString(R.string.plugin_details_no_description)
        }

        val domains = plugin.domainRules()
        val apps = plugin.rules.count { it.type == RoutingRuleType.APP }
        val ips = plugin.rules.count { it.type == RoutingRuleType.IP }
        view.findViewById<TextView>(R.id.stats).text = getString(
            R.string.plugin_details_stats,
            domains.size,
            apps,
            ips,
        )

        val domainsSection = view.findViewById<View>(R.id.domains_section)
        domainsSection.visibility = if (plugin.hasTag(DOMAIN_TAG)) View.VISIBLE else View.GONE
        view.findViewById<TextView>(R.id.domains_title).text =
            getString(R.string.plugin_details_domains, domains.size)
        view.findViewById<TextView>(R.id.domains_text).text = if (domains.isEmpty()) {
            getString(R.string.plugin_details_no_domains)
        } else {
            domains.joinToString("\n") { it.target }
        }
        view.findViewById<MaterialButton>(R.id.copy_domains).apply {
            isEnabled = domains.isNotEmpty()
            setOnClickListener {
                ClipboardUtils.copyPlainText(
                    this,
                    domains.joinToString("\n") { it.target },
                    getString(R.string.plugin_domains_label),
                )
            }
        }

        view.findViewById<TextView>(R.id.rules_title).text =
            getString(R.string.plugin_details_rules, plugin.rules.size)
        val container = view.findViewById<LinearLayout>(R.id.rules_container)
        container.removeAllViews()
        val shown = plugin.rules.take(MAX_RENDERED_RULES)
        shown.forEach { rule -> container.addView(ruleRow(rule)) }
        if (plugin.rules.size > shown.size) {
            container.addView(TextView(requireContext()).apply {
                text = getString(R.string.plugin_details_more_rules, plugin.rules.size - shown.size)
                setPadding(0, dp(4), 0, dp(4))
                textSize = 13f
            })
        }

        view.findViewById<MaterialButton>(R.id.toggle).apply {
            text = getString(
                if (plugin.enabled) R.string.plugin_details_disable else R.string.plugin_details_enable,
            )
            setOnClickListener {
                if (PluginRepository.setEnabled(plugin.id, !plugin.enabled)) {
                    notifyChanged()
                }
                dismiss()
            }
        }
        view.findViewById<MaterialButton>(R.id.delete).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.plugin_delete_title)
                .setMessage(getString(R.string.plugin_delete_message, plugin.name))
                .setNegativeButton(R.string.theme_cancel, null)
                .setPositiveButton(R.string.theme_delete) { _, _ ->
                    PluginRepository.remove(plugin.id)
                    notifyChanged()
                    dismiss()
                }
                .show()
        }
    }

    private fun ruleRow(rule: PluginRule): TextView = TextView(requireContext()).apply {
        text = getString(
            R.string.plugin_details_rule,
            getString(
                when (rule.type) {
                    RoutingRuleType.APP -> R.string.routing_app
                    RoutingRuleType.DOMAIN -> R.string.routing_domain
                    RoutingRuleType.IP -> R.string.routing_ip
                },
            ),
            rule.target,
            when {
                rule.outbound.equals("direct", ignoreCase = true) -> getString(R.string.routing_direct)
                rule.outbound.equals("block", ignoreCase = true) -> getString(R.string.routing_block)
                else -> rule.outbound
            },
        )
        setPadding(0, dp(4), 0, dp(4))
        textSize = 13f
    }

    private fun scrollToDomains(view: View) {
        val section = view.findViewById<View>(R.id.domains_section)
        view.findViewById<NestedScrollView>(R.id.details_scroll)
            .smoothScrollTo(0, section.top)
    }

    private fun notifyChanged() {
        (activity as? Listener)?.onPluginChanged()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun isDomainTag(tag: String): Boolean =
        tag.equals(DOMAIN_TAG, ignoreCase = true) || tag.equals("Domain", ignoreCase = true)

    companion object {
        private const val ARG_ID = "plugin_id"
        private const val ARG_FOCUS_DOMAINS = "focus_domains"
        private const val DOMAIN_TAG = "Домен"
        private const val MAX_RENDERED_RULES = 200

        fun newInstance(plugin: RoutingPlugin, focusDomains: Boolean = false): PluginDetailsSheet =
            PluginDetailsSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_ID, plugin.id)
                    putBoolean(ARG_FOCUS_DOMAINS, focusDomains)
                }
            }
    }
}
