package com.turbovoice.app

import android.content.Context

/** The user's chosen trigger key, in plain SharedPreferences. Null means none is set: there is
 *  no default key, and nothing is intercepted until one is chosen. */
object TriggerKeyStorage {
    private const val PREFS = "turbovoice_prefs"
    private const val KEY_TRIGGER_KEYCODE = "trigger_keycode"
    private const val KEY_TRIGGER_SCANCODE = "trigger_scancode"

    fun get(context: Context): TriggerKey? {
        val prefs = prefs(context)
        val keyCode = prefs.getInt(KEY_TRIGGER_KEYCODE, -1)
        if (keyCode == -1) return null
        val key = TriggerKey(keyCode, prefs.getInt(KEY_TRIGGER_SCANCODE, 0))
        // Older versions could save a button they had no way to recognise: ask for it again.
        return if (TriggerKeys.check(key) == TriggerKeys.Choice.CANT_IDENTIFY) null else key
    }

    fun set(context: Context, key: TriggerKey) {
        prefs(context).edit()
            .putInt(KEY_TRIGGER_KEYCODE, key.keyCode)
            .putInt(KEY_TRIGGER_SCANCODE, key.scanCode)
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_TRIGGER_KEYCODE).remove(KEY_TRIGGER_SCANCODE).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
