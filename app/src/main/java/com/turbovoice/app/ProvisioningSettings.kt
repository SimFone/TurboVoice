package com.turbovoice.app

import android.content.Context

/** App settings that aren't the voice key or the trigger key. (The trusted provisioning number
 *  for SMS key texts lived here too; it went with Groq. The key is in voice/VoiceSettings.) */
object ProvisioningSettings {
    private const val PREFS = "turbovoice_settings"
    private const val KEY_LAST_UPDATE_CHECK = "last_update_check_at"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** When the main screen last started an automatic update check (epoch ms, 0 = never). */
    fun getLastUpdateCheckAt(context: Context): Long = prefs(context).getLong(KEY_LAST_UPDATE_CHECK, 0L)

    fun setLastUpdateCheckAt(context: Context, time: Long) {
        prefs(context).edit().putLong(KEY_LAST_UPDATE_CHECK, time).apply()
    }
}
