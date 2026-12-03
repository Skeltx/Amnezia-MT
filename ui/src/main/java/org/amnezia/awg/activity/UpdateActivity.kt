/*
 * Copyright 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.activity

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.amnezia.awg.BuildConfig
import org.amnezia.awg.R
import org.amnezia.awg.theme.ThemeApplier
import org.amnezia.awg.update.UpdateChecker
import org.amnezia.awg.update.UpdateInfo
import org.amnezia.awg.update.UpdateInstaller
import java.io.File

/**
 * Manual and automatic update entry point: checks GitHub releases, downloads the signed APK and
 * opens the system installer. Android always asks for confirmation on a normal sideloaded app;
 * the signature check here only guards against a tampered or differently-signed APK.
 */
class UpdateActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var notesTitle: TextView
    private lateinit var notes: TextView
    private lateinit var action: MaterialButton
    private var info: UpdateInfo? = null
    private var busy = false
    private var autoDownload = false
    private var autoDownloadStarted = false
    private var pendingApk: File? = null
    private var permissionRequested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeApplier.apply(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_update)
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
            .setNavigationOnClickListener { finish() }
        autoDownload = intent.getBooleanExtra(EXTRA_AUTO_DOWNLOAD, false)
        if (savedInstanceState != null) {
            autoDownloadStarted = savedInstanceState.getBoolean(KEY_AUTO_STARTED, false)
            permissionRequested = savedInstanceState.getBoolean(KEY_PERMISSION_REQUESTED, false)
            pendingApk = savedInstanceState.getString(KEY_PENDING_APK)?.let(::File)?.takeIf { it.isFile }
        }

        status = findViewById(R.id.update_status)
        progress = findViewById(R.id.update_progress)
        notesTitle = findViewById(R.id.update_notes_title)
        notes = findViewById(R.id.update_notes)
        action = findViewById(R.id.update_action)
        findViewById<TextView>(R.id.update_current).text = getString(
            R.string.update_current,
            BuildConfig.VERSION_NAME,
            UpdateChecker.currentBuild(this),
        )
        action.setOnClickListener { downloadAndInstall() }
        findViewById<MaterialButton>(R.id.update_retry).setOnClickListener { check() }
        check()
    }

    override fun onResume() {
        super.onResume()
        // Returning from "install unknown apps": continue with the already verified APK.
        if (permissionRequested && !busy) {
            permissionRequested = false
            if (UpdateInstaller.canInstall(this)) pendingApk?.let { launchInstaller(it) }
        }
    }

    private fun check() {
        if (busy) return
        busy = true
        info = null
        action.isEnabled = false
        notesTitle.isVisible = false
        notes.isVisible = false
        action.setText(R.string.update_download)
        status.setText(R.string.update_checking)
        progress.isVisible = true
        progress.isIndeterminate = true
        lifecycleScope.launch {
            val result = runCatching { UpdateChecker.check(this@UpdateActivity) }
            progress.isVisible = false
            busy = false
            result.onSuccess { update ->
                if (update == null) {
                    status.setText(R.string.update_latest)
                } else {
                    info = update
                    status.text = getString(
                        R.string.update_available,
                        update.versionName,
                        update.build,
                    )
                    notes.text = update.notes
                    notesTitle.isVisible = update.notes.isNotBlank()
                    notes.isVisible = update.notes.isNotBlank()
                    action.isEnabled = true
                    if (autoDownload && !autoDownloadStarted) {
                        autoDownloadStarted = true
                        downloadAndInstall()
                    }
                }
            }.onFailure { error ->
                status.text = getString(
                    R.string.update_error,
                    error.message ?: error.javaClass.simpleName,
                )
            }
        }
    }

    private fun downloadAndInstall() {
        val update = info ?: return
        if (busy) return
        if (BuildConfig.DEBUG) {
            status.setText(R.string.update_debug_build)
            return
        }

        val cached = pendingApk
            ?.takeIf { it.isFile && it.name == "amnezia-mt-v${update.build}.apk" }
            ?: UpdateInstaller.cached(this, update)
        if (cached != null) {
            pendingApk = cached
            afterDownload(cached)
            return
        }

        busy = true
        action.isEnabled = false
        progress.isVisible = true
        progress.isIndeterminate = false
        progress.progress = 0
        status.setText(R.string.update_downloading_start)
        lifecycleScope.launch {
            val result = runCatching {
                UpdateInstaller.download(this@UpdateActivity, update) { percent ->
                    runOnUiThread {
                        progress.setProgressCompat(percent, true)
                        status.text = getString(R.string.update_downloading, percent)
                    }
                }
            }
            progress.isVisible = false
            busy = false
            result.onSuccess { apk ->
                pendingApk = apk
                afterDownload(apk)
            }.onFailure { error ->
                status.text = getString(R.string.update_download_error, error.message ?: "download")
                action.isEnabled = true
            }
        }
    }

    private fun afterDownload(apk: File) {
        busy = true
        action.isEnabled = false
        status.setText(R.string.update_checking)
        lifecycleScope.launch {
            val valid = withContext(Dispatchers.IO) {
                UpdateInstaller.verifySignature(this@UpdateActivity, apk)
            }
            busy = false
            action.isEnabled = true
            if (!valid) {
                withContext(Dispatchers.IO) { apk.delete() }
                pendingApk = null
                status.setText(R.string.update_signature_error)
                return@launch
            }
            if (!UpdateInstaller.canInstall(this@UpdateActivity)) {
                permissionRequested = true
                status.setText(R.string.update_permission_needed)
                UpdateInstaller.openInstallPermissionSettings(this@UpdateActivity)
                return@launch
            }
            launchInstaller(apk)
        }
    }

    private fun launchInstaller(apk: File) {
        status.setText(R.string.update_install_started)
        runCatching { UpdateInstaller.install(this, apk) }
            .onFailure {
                status.text = getString(R.string.update_install_error, it.message ?: "install")
                action.isEnabled = true
            }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_AUTO_STARTED, autoDownloadStarted)
        outState.putBoolean(KEY_PERMISSION_REQUESTED, permissionRequested)
        outState.putString(KEY_PENDING_APK, pendingApk?.absolutePath)
    }

    companion object {
        const val EXTRA_AUTO_DOWNLOAD = "auto_download"
        private const val KEY_AUTO_STARTED = "auto_started"
        private const val KEY_PERMISSION_REQUESTED = "permission_requested"
        private const val KEY_PENDING_APK = "pending_apk"
    }
}
