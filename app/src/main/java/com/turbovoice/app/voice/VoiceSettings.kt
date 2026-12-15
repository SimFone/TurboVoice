// From TurboType (github.com/Ben-Showalter/TurboType), branch claude/fireworks-voice,
// app/src/main/java/com/turbotype/app/voice/VoiceSettings.kt.
// Modified for TurboVoice: package name and preferences file; only the API key is kept here
// (the trigger key stays in TriggerKeyStorage, the update check in ProvisioningSettings).
// forgetGroqSettings() drops the trusted number the Groq version kept in "turbovoice_settings".
package com.turbovoice.app.voice

import android.content.Context

object VoiceSettings {
    private const val PREFS = "turbovoice_voice"
    private const val KEY_API_KEY = "whisper_api_key"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The DeepInfra API key from a setup code, or "" when none. Kept only here: never in a
     *  file, a log, a notification or on screen. */
    fun getApiKey(context: Context): String = prefs(context).getString(KEY_API_KEY, null)?.trim() ?: ""

    fun hasApiKey(context: Context): Boolean = getApiKey(context).isNotEmpty()

    fun setApiKey(context: Context, key: String?) {
        prefs(context).edit().putString(KEY_API_KEY, key?.trim()?.takeIf { it.isNotEmpty() }).apply()
    }

    /** Drops what the Groq version kept (the trusted number for SMS key texts). Harmless to run
     *  again. The old Internal storage/Turbo Key/groq_api_key.txt file is no longer read; the
     *  README says it can be deleted. */
    fun forgetGroqSettings(context: Context) {
        context.getSharedPreferences("turbovoice_settings", Context.MODE_PRIVATE).edit()
            .remove("trusted_provisioning_number").apply()
    }
}
