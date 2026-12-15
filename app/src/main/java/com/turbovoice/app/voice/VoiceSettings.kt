// From TurboType (github.com/Ben-Showalter/TurboType), branch claude/fireworks-voice,
// app/src/main/java/com/turbotype/app/voice/VoiceSettings.kt.
// Modified for TurboVoice: package name and preferences file; only the API key is kept here
// (the trigger key stays in TriggerKeyStorage, the update check in ProvisioningSettings).
// forgetGroqSettings() drops the trusted number the Groq version kept in "turbovoice_settings".
// The key is now part of a voice setup shared by the Turbo apps (KeyShare, VoiceSetupStore).
package com.turbovoice.app.voice

import android.content.Context

object VoiceSettings {
    private const val PREFS = "turbovoice_voice"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The voice key, or "" when none. Kept only in these private preferences: never in a
     *  file, a log, a notification or on screen. Shared with the other Turbo apps (KeyShare). */
    fun getApiKey(context: Context): String = current(context).key

    fun hasApiKey(context: Context): Boolean = getApiKey(context).isNotEmpty()

    /** Saves a key from a setup code, or removes it (null), keeping the server address and the
     *  models, and tells the other Turbo apps so they copy it. */
    fun setApiKey(context: Context, key: String?) {
        save(context, current(context).copy(key = key?.trim().orEmpty(), savedAt = System.currentTimeMillis()))
        KeyShare.notifyPeers(context)
    }

    /** The whole shared voice setup: key, server address, models (voice/KeyShare.kt). */
    fun current(context: Context): VoiceSetup = VoiceSetupStore.read(prefs(context))

    fun save(context: Context, setup: VoiceSetup) = VoiceSetupStore.write(prefs(context), setup)

    /** Drops what the Groq version kept (the trusted number for SMS key texts). Harmless to run
     *  again. The old Internal storage/Turbo Key/groq_api_key.txt file is no longer read; the
     *  README says it can be deleted. */
    fun forgetGroqSettings(context: Context) {
        context.getSharedPreferences("turbovoice_settings", Context.MODE_PRIVATE).edit()
            .remove("trusted_provisioning_number").apply()
    }
}
