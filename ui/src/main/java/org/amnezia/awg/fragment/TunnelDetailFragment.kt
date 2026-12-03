/*
 * Copyright © 2017-2023 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package org.amnezia.awg.fragment

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.core.view.MenuProvider
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import org.amnezia.awg.R
import org.amnezia.awg.activity.RoutingActivity
import org.amnezia.awg.backend.Tunnel
import org.amnezia.awg.databinding.TunnelDetailFragmentBinding
import org.amnezia.awg.databinding.TunnelDetailPeerBinding
import org.amnezia.awg.engine.ClashApi
import org.amnezia.awg.engine.SingBoxConfigBuilder
import org.amnezia.awg.model.ObservableTunnel
import org.amnezia.awg.util.AwgProfile
import org.amnezia.awg.util.QuantityFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fragment that shows details about a specific tunnel.
 */
class TunnelDetailFragment : BaseFragment(), MenuProvider {
    /** Opens the global split-tunnelling editor from the detail hero card. */
    fun openRouting(view: View) {
        startActivity(Intent(view.context, RoutingActivity::class.java))
    }

    private var binding: TunnelDetailFragmentBinding? = null
    private var lastState = Tunnel.State.TOGGLE
    private var statsJob: Job? = null
    private var checkJob: Job? = null

    /** Runs the end-to-end check for the current tunnel (bound from the hero card). */
    fun checkConnection(view: View) {
        runConnectionCheck()
    }

    /**
     * Asks the engine to fetch a URL through this tunnel. A successful response means the
     * handshake completed and data actually flows, unlike the "connected" status which only
     * means the core started.
     */
    private fun runConnectionCheck(retries: Int = 1) {
        val binding = binding ?: return
        val tunnel = binding.tunnel ?: return
        if (tunnel.state != Tunnel.State.UP) {
            binding.detailConnection.text = getString(R.string.connection_unknown)
            return
        }
        val tag = SingBoxConfigBuilder.tunnelTag(tunnel.name)
        checkJob?.cancel()
        binding.detailConnection.text = getString(R.string.connection_checking)
        binding.detailConnectionCheck.isEnabled = false
        checkJob = lifecycleScope.launch {
            var delayMs: Int? = null
            for (attempt in 0..retries) {
                // Right after "connected" the WireGuard handshake may still be in flight, so a
                // single immediate check can report "no response" while traffic already works.
                if (attempt > 0) delay(2500L * attempt)
                delayMs = withContext(Dispatchers.IO) { ClashApi.delay(tag) }
                if (delayMs != null) break
            }
            val current = binding ?: return@launch
            if (current.tunnel?.name != tunnel.name) return@launch
            current.detailConnection.text = if (delayMs != null) {
                getString(R.string.connection_ok, delayMs)
            } else {
                getString(R.string.connection_failed)
            }
            current.detailConnectionCheck.isEnabled = true
        }
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        return false
    }

    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
        menuInflater.inflate(R.menu.tunnel_detail, menu)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        super.onCreateView(inflater, container, savedInstanceState)
        binding = TunnelDetailFragmentBinding.inflate(inflater, container, false)
        binding?.executePendingBindings()
        return binding?.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requireActivity().addMenuProvider(this, viewLifecycleOwner, Lifecycle.State.RESUMED)
        clampContentWidth(view)
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        statsJob?.cancel()
        statsJob = viewLifecycleOwner.lifecycleScope.launch {
            while (true) {
                updateStats()
                delay(1000)
            }
        }
    }

    override fun onSelectedTunnelChanged(oldTunnel: ObservableTunnel?, newTunnel: ObservableTunnel?) {
        val binding = binding ?: return
        binding.tunnel = newTunnel
        val profile = AwgProfile.fromName(newTunnel?.name)
        binding.detailHeroSubtitle.text = if (profile == null) {
            getString(R.string.awg_subtitle)
        } else {
            getString(R.string.awg_profile_subtitle, profile.label)
        }
        if (newTunnel == null) {
            binding.config = null
        } else {
            lifecycleScope.launch {
                try {
                    binding.config = newTunnel.getConfigAsync()
                } catch (_: Throwable) {
                    binding.config = null
                }
            }
        }
        lastState = Tunnel.State.TOGGLE
        lifecycleScope.launch { updateStats() }
    }

    override fun onStop() {
        statsJob?.cancel()
        statsJob = null
        super.onStop()
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        binding ?: return
        binding!!.fragment = this
        onSelectedTunnelChanged(null, selectedTunnel)
        super.onViewStateRestored(savedInstanceState)
    }

    private suspend fun updateStats() {
        val binding = binding ?: return
        val tunnel = binding.tunnel ?: return
        if (!isResumed) return
        val state = tunnel.state
        if (state != Tunnel.State.UP && lastState == state) return
        val becameUp = state == Tunnel.State.UP && lastState != Tunnel.State.UP
        lastState = state
        if (state != Tunnel.State.UP) {
            binding.detailConnection.text = getString(R.string.connection_unknown)
        } else if (becameUp) {
            // The core reports "up" before the handshake; prove the data path once.
            runConnectionCheck()
        }
        try {
            val statistics = tunnel.getStatisticsAsync()
            for (i in 0 until binding.peersLayout.childCount) {
                val peer: TunnelDetailPeerBinding = DataBindingUtil.getBinding(binding.peersLayout.getChildAt(i))
                    ?: continue
                val publicKey = peer.item!!.publicKey
                val peerStats = statistics.peer(publicKey)
                if (peerStats == null || (peerStats.rxBytes == 0L && peerStats.txBytes == 0L)) {
                    peer.transferLabel.visibility = View.GONE
                    peer.transferText.visibility = View.GONE
                } else {
                    peer.transferText.text = getString(
                        R.string.transfer_rx_tx,
                        QuantityFormatter.formatBytes(peerStats.rxBytes),
                        QuantityFormatter.formatBytes(peerStats.txBytes)
                    )
                    peer.transferLabel.visibility = View.VISIBLE
                    peer.transferText.visibility = View.VISIBLE
                }
                if (peerStats == null || peerStats.latestHandshakeEpochMillis == 0L) {
                    peer.latestHandshakeLabel.visibility = View.GONE
                    peer.latestHandshakeText.visibility = View.GONE
                } else {
                    peer.latestHandshakeText.text = QuantityFormatter.formatEpochAgo(peerStats.latestHandshakeEpochMillis)
                    peer.latestHandshakeLabel.visibility = View.VISIBLE
                    peer.latestHandshakeText.visibility = View.VISIBLE
                }
            }
        } catch (e: Throwable) {
            for (i in 0 until binding.peersLayout.childCount) {
                val peer: TunnelDetailPeerBinding = DataBindingUtil.getBinding(binding.peersLayout.getChildAt(i))
                    ?: continue
                peer.transferLabel.visibility = View.GONE
                peer.transferText.visibility = View.GONE
                peer.latestHandshakeLabel.visibility = View.GONE
                peer.latestHandshakeText.visibility = View.GONE
            }
        }
    }
}
