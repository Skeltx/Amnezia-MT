/*
 * Copyright © 2024 Amnezia MT. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0
 */
package org.amnezia.awg.theme

import android.app.Activity
import android.os.Build
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions

/**
 * Applies the selected colour scheme to an activity.
 *
 * The seed colour is expanded by Material's dynamic colour engine, which needs Android 12+.
 * On older releases the app keeps its bundled palette — the theme is still selected and stored,
 * it just does not recolour the UI yet.
 *
 * Must be called at the very start of [Activity.onCreate], before `super.onCreate`.
 */
object ThemeApplier {
    @Volatile
    private var active: ThemePreset = ThemePreset.DEFAULT

    fun active(): ThemePreset = active

    fun setActive(preset: ThemePreset) {
        active = preset
    }

    fun isSupported(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && DynamicColors.isDynamicColorAvailable()

    fun apply(activity: Activity) {
        if (!isSupported()) return
        val preset = active
        if (preset.id == ThemePreset.ID_DYNAMIC) {
            DynamicColors.applyToActivityIfAvailable(activity)
            return
        }
        val seed = preset.seed ?: return
        val options = DynamicColorsOptions.Builder()
            .setContentBasedSource(seed)
            .build()
        DynamicColors.applyToActivityIfAvailable(activity, options)
    }
}
