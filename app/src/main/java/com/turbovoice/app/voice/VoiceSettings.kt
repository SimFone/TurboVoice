// From TurboType (github.com/Ben-Showalter/TurboType), branch claude/fireworks-voice,
// app/src/main/java/com/turbotype/app/voice/VoiceSettings.kt.
// Modified for TurboVoice: package name and preferences file; only the API key is kept here
// (the trigger key stays in TriggerKeyStorage, the update check in ProvisioningSettings).
// forgetGroqSettings() drops the trusted number the Groq version kept in "turbovoice_settings".
// The key is now part of a voice setup shared by the Turbo apps (KeyShare, VoiceSetupStore).
package com.turbovoice.app.voice

import android.content.Context
import android.media.MediaRecorder

object VoiceSettings {
    private const val PREFS = "turbovoice_voice"
    private const val KEY_ENGINE_LIVE = "voice_engine_live_v2"
    private const val KEY_PLAIN_MIC = "voice_plain_mic"
    private const val KEY_OTHER_APPS = "serve_other_apps"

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

    /** Live engine (DeepInfra's streaming model, Whisper as backup) or Whisper only. This app
     *  only, not part of the shared voice setup. Whisper by default (owner, 2026-12-31: didn't
     *  like the live engine; it stays as an option). The pref key is new so an earlier "on"
     *  default doesn't stick. */
    fun usesLive(context: Context): Boolean = prefs(context).getBoolean(KEY_ENGINE_LIVE, false)

    fun setUsesLive(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENGINE_LIVE, on).apply()
    }

    /** The microphone: VOICE_COMMUNICATION (the call path, with the phone's noise filter; the
     *  default) or plain MIC. Owner's request, 2026-12-31. */
    fun micSource(context: Context): Int =
        if (prefs(context).getBoolean(KEY_PLAIN_MIC, false)) MediaRecorder.AudioSource.MIC
        else MediaRecorder.AudioSource.VOICE_COMMUNICATION

    fun usesPlainMic(context: Context): Boolean = prefs(context).getBoolean(KEY_PLAIN_MIC, false)

    fun setUsesPlainMic(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_PLAIN_MIC, on).apply()
    }

    /** Whether other apps may use TurboVoice as the phone's speech service (SpeechService). On
     *  by default, for any app (the owner's choice, 2027-01-01). */
    fun servesOtherApps(context: Context): Boolean = prefs(context).getBoolean(KEY_OTHER_APPS, true)

    fun setServesOtherApps(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_OTHER_APPS, on).apply()
    }

    /** Drops what the Groq version kept (the trusted number for SMS key texts). Harmless to run
     *  again. The old Internal storage/Turbo Key/groq_api_key.txt file is no longer read; the
     *  README says it can be deleted. */
    fun forgetGroqSettings(context: Context) {
        context.getSharedPreferences("turbovoice_settings", Context.MODE_PRIVATE).edit()
            .remove("trusted_provisioning_number").apply()
    }
}
