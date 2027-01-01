package com.turbovoice.app

import android.content.Context

/** App settings that aren't the voice key or the trigger key. (The trusted provisioning number
 *  for SMS key texts lived here too; it went with Groq. The key is in voice/VoiceSettings.) */
object ProvisioningSettings {
    private const val PREFS = "turbovoice_settings"
    private const val KEY_LAST_UPDATE_CHECK = "last_update_check_at"

    private const val KEY_LAST_UPDATE_NOTICE = "last_update_notice_at"
    private const val KEY_UPDATE_VERSION = "update_version"
    private const val KEY_UPDATE_URL = "update_url"
    private const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
    private const val KEY_UPDATE_SIZE = "update_size"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** When the main screen last started an automatic update check (epoch ms, 0 = never). */
    fun getLastUpdateCheckAt(context: Context): Long = prefs(context).getLong(KEY_LAST_UPDATE_CHECK, 0L)

    fun setLastUpdateCheckAt(context: Context, time: Long) {
        prefs(context).edit().putLong(KEY_LAST_UPDATE_CHECK, time).apply()
    }

    /** When the "update ready" notification was last shown (epoch ms, 0 = never). */
    fun getLastUpdateNoticeAt(context: Context): Long = prefs(context).getLong(KEY_LAST_UPDATE_NOTICE, 0L)

    fun setLastUpdateNoticeAt(context: Context, time: Long) {
        prefs(context).edit().putLong(KEY_LAST_UPDATE_NOTICE, time).apply()
    }

    /** Whether the notification permission (Android 13+) was already asked for. */
    fun wasAskedForNotifications(context: Context): Boolean = prefs(context).getBoolean(KEY_ASKED_NOTIFICATIONS, false)

    fun setAskedForNotifications(context: Context) {
        prefs(context).edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
    }

    /** The newer release the last check found, or null when there is none or it's installed. */
    fun getAvailableUpdate(context: Context): UpdateRelease? {
        val p = prefs(context)
        val version = p.getString(KEY_UPDATE_VERSION, null) ?: return null
        val url = p.getString(KEY_UPDATE_URL, null) ?: return null
        if (!UpdateChecker.isNewer(version, UpdateChecker.installedVersion(context))) return null
        return UpdateRelease(version, url, p.getLong(KEY_UPDATE_SIZE, 0L))
    }

    /** Remembers [release]. A version not seen before gets its notification without waiting for
     *  the last one's weekly reminder. */
    fun setAvailableUpdate(context: Context, release: UpdateRelease?) {
        val p = prefs(context)
        val edit = p.edit()
        if (release == null) {
            edit.remove(KEY_UPDATE_VERSION).remove(KEY_UPDATE_URL).remove(KEY_UPDATE_SIZE)
        } else {
            if (p.getString(KEY_UPDATE_VERSION, null) != release.versionName) edit.remove(KEY_LAST_UPDATE_NOTICE)
            edit.putString(KEY_UPDATE_VERSION, release.versionName)
                .putString(KEY_UPDATE_URL, release.apkUrl)
                .putLong(KEY_UPDATE_SIZE, release.apkSizeBytes)
        }
        edit.apply()
    }
}
