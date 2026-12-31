@file:Suppress("UNUSED_PARAMETER")
package androidx.preference

// Only the member signatures needed to exercise the ready-time hook installer.
open class Preference {
    fun interface OnPreferenceClickListener { fun onPreferenceClick(item: Preference): Boolean }
    fun setPersistent(value: Boolean) {}
    fun setKey(value: String) {}
    fun setTitle(value: CharSequence) {}
    fun setSummary(value: CharSequence) {}
    fun setOnPreferenceClickListener(value: OnPreferenceClickListener?) {}
}
class PreferenceScreen : Preference() {
    fun findPreference(key: CharSequence): Preference? = null
    fun addPreference(item: Preference) = true
    fun removePreference(item: Preference) = true
}
