@file:Suppress("UNUSED_PARAMETER")
package com.xiaomi.miwear.settings

import android.app.Activity
import android.content.Context
import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.PreferenceScreen

class RestrictedWearPreference(context: Context) : Preference()
class MainSettingsActivity : Activity() {
    class MainSettingsFragment {
        fun onCreatePreferences(state: Bundle?, key: String?) {}
        fun onResume() {}
        fun getActivity(): Activity? = null
        fun getPreferenceScreen(): PreferenceScreen? = null
    }
}
