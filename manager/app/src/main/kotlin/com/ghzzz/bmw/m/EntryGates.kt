package com.ghzzz.bmw.m

import android.content.Context
import android.os.Looper

/** The manager process is the only writer. Both screens compare against the state shown. */
internal class EntryGates(context: Context) {
    private val prefs = context.getSharedPreferences("entry_gates_v1", Context.MODE_PRIVATE)

    fun read(id: String): Boolean {
        require(catalog[id] != null)
        return prefs.getBoolean(id, true)
    }

    fun flip(id: String, expected: Boolean): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (catalog[id] == null || read(id) != expected) return false
        prefs.edit().putBoolean(id, !expected).apply()
        return read(id) == !expected
    }
}
