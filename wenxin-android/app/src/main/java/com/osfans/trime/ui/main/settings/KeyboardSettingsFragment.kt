/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main.settings

import androidx.preference.PreferenceScreen
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegateFragment

class KeyboardSettingsFragment : PreferenceDelegateFragment(AppPrefs.defaultInstance().keyboard) {

    override fun onPreferenceUiCreated(screen: PreferenceScreen) {
        // Keep only controls needed for legibility and comfortable basic typing.
        val visibleKeys = setOf(
            "hide_key_symbol",
            "hide_key_hint",
            "vibrate_on_key_press",
            "key_long_press_timeout",
            "key_repeat_interval",
        )
        for (index in screen.preferenceCount - 1 downTo 0) {
            val preference = screen.getPreference(index)
            if (preference.key !in visibleKeys) screen.removePreference(preference)
        }
    }
}
