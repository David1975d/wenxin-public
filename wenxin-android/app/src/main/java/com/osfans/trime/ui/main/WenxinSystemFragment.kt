/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ui.main

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import com.osfans.trime.R
import com.osfans.trime.ui.common.PaddingPreferenceFragment
import com.osfans.trime.util.addPreference

class WenxinSystemFragment : PaddingPreferenceFragment() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceScreen = preferenceManager.createPreferenceScreen(requireContext()).apply {
            addPreference(R.string.wenxin_system, R.string.wenxin_system_summary)
            addPreference(R.string.wenxin_enable_keyboard, R.string.wenxin_keyboard_settings) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
            addPreference(R.string.wenxin_source_title, R.string.wenxin_source_summary)
        }
    }
}
