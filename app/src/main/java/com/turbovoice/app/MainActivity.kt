package com.turbovoice.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import com.turbovoice.app.voice.KeyShare
import com.turbovoice.app.voice.VoiceSettings

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView

    /** Runs the update check off the main thread (see [maybeCheckForUpdate]). */
    private val updateLoader = BackgroundLoader()

    /** Set when the user is sent to turn the service on, to offer help if it's still off. */
    private var sentToAccessibilitySettings = false

    private val requestMicPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshStatus() }

    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        VoiceSettings.forgetGroqSettings(this)

        statusText = findViewById(R.id.statusText)
        findViewById<Button>(R.id.openAccessibilityButton).setOnClickListener {
            sentToAccessibilitySettings = true
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.openOverlayButton).setOnClickListener {
            // ACTION_MANAGE_OVERLAY_PERMISSION with a package: URI (the
            // "jump straight to this app's permission page" variant)
            // doesn't resolve on this OEM. TurboText's working "Default
            // apps" button uses the general ACTION_MANAGE_DEFAULT_APPS_SETTINGS
            // screen instead — overlay permission is reachable from there
            // (Special app access > Display over other apps), same as it
            // is for TurboText.
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "Open Settings > Apps > Special app access > Display over other apps",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        findViewById<Button>(R.id.requestMicButton).setOnClickListener {
            requestMicPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        findViewById<Button>(R.id.voiceKeyButton).setOnClickListener {
            startActivity(Intent(this, VoiceSetupActivity::class.java))
        }
        findViewById<Button>(R.id.micSourceButton).setOnClickListener { chooseMicrophone() }
        findViewById<Button>(R.id.otherAppsButton).setOnClickListener {
            VoiceSettings.setServesOtherApps(this, !VoiceSettings.servesOtherApps(this))
            refreshStatus()
        }
        findViewById<Button>(R.id.updateNowButton).setOnClickListener {
            startActivity(Intent(this, UpdateActivity::class.java))
        }
        findViewById<Button>(R.id.triggerKeyButton).setOnClickListener { showTriggerKeyMenu() }
        findViewById<Button>(R.id.checkUpdatesButton).setOnClickListener {
            checkForUpdate()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        // Another Turbo app or the MDM may have a newer voice setup.
        KeyShare.syncAsync(this) { changed -> if (changed && !isFinishing) refreshStatus() }
        // One prompt at a time: the update check waits for the next visit.
        if (!maybeShowAccessibilityHelp() && !maybeAskForNotifications()) maybeCheckForUpdate()
        UpdateJob.schedule(this)
        UpdateNotice.clearIfDone(this)
    }

    /** Back from Accessibility settings with the service still off: on some phones the switch
     *  doesn't work, so say what does. Returns true if it was shown. */
    private fun maybeShowAccessibilityHelp(): Boolean {
        if (!sentToAccessibilitySettings) return false
        sentToAccessibilitySettings = false
        if (isAccessibilityServiceEnabled()) return false
        var message = getString(R.string.accessibility_help)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            message = getString(R.string.accessibility_help_restricted) + "\n\n" + message
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.accessibility_help_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        return true
    }

    override fun onDestroy() {
        updateLoader.cancel()
        super.onDestroy()
    }

    private fun refreshStatus() {
        val micOn = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val accessibilityOn = isAccessibilityServiceEnabled()
        val overlayOn = OverlayPermission.isGranted(this)
        val apiKeySet = VoiceSettings.hasApiKey(this)
        findViewById<Button>(R.id.micSourceButton).text = getString(
            R.string.mic_button,
            getString(if (VoiceSettings.usesPlainMic(this)) R.string.mic_plain else R.string.mic_noise_filter),
        )
        findViewById<Button>(R.id.otherAppsButton).setText(
            if (VoiceSettings.servesOtherApps(this)) R.string.other_apps_on else R.string.other_apps_off
        )
        val update = ProvisioningSettings.getAvailableUpdate(this)
        findViewById<Button>(R.id.openOverlayButton).visibility =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.updateNowButton).apply {
            visibility = if (update != null) View.VISIBLE else View.GONE
            if (update != null) text = getString(R.string.update_to, update.versionName)
        }
        findViewById<Button>(R.id.voiceKeyButton).text = getString(
            R.string.voice_key_button,
            getString(if (apiKeySet) R.string.voice_key_set else R.string.voice_key_not_set),
        )
        val triggerKey = TriggerKeyStorage.get(this)?.let { TriggerKeys.describe(it) }
        findViewById<Button>(R.id.triggerKeyButton).text =
            getString(R.string.trigger_key_button, triggerKey ?: getString(R.string.trigger_key_none))

        val missing = listOfNotNull(
            R.string.main_need_code.takeIf { !apiKeySet },
            R.string.main_need_mic.takeIf { !micOn },
            R.string.main_need_accessibility.takeIf { !accessibilityOn },
            R.string.main_need_trigger.takeIf { triggerKey == null },
        )
        findViewById<TextView>(R.id.summaryText).text =
            if (missing.isEmpty()) getString(R.string.main_ready, triggerKey)
            else getString(R.string.main_unfinished, missing.joinToString(", ") { getString(it) })

        fun StringBuilder.line(ok: Boolean, text: String) = append(if (ok) "✓ " else "✗ ").append(text).append("\n")
        statusText.text = buildString {
            line(apiKeySet, "Setup code")
            line(micOn, "Microphone permission")
            line(accessibilityOn, "Accessibility, for hold-to-talk")
            // Android 8 and newer show the strip without it.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) line(overlayOn, "Draw over other apps, for the \"Listening\" strip")
            if (VoiceSettings.servesOtherApps(this@MainActivity)) {
                SpeechService.isDefault(this@MainActivity)?.let { line(it, "Default speech service, for other apps (optional)") }
            }
            append("Version ").append(UpdateChecker.installedVersion(this@MainActivity))
        }
    }

    /** One row on the main screen; changing and removing are one step in. */
    private fun showTriggerKeyMenu() {
        val isSet = TriggerKeyStorage.get(this) != null
        val rows = if (isSet) {
            arrayOf(getString(R.string.trigger_key_change), getString(R.string.trigger_key_remove))
        } else {
            arrayOf(getString(R.string.set_trigger_key))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.trigger_key_title)
            .setItems(rows) { _, row ->
                if (row == 0) {
                    startActivity(Intent(this, KeyCaptureActivity::class.java))
                } else {
                    TriggerKeyStorage.clear(this)
                    Toast.makeText(this, R.string.trigger_key_removed, Toast.LENGTH_LONG).show()
                    refreshStatus()
                }
            }
            .show()
    }

    private fun chooseMicrophone() {
        val rows = arrayOf(getString(R.string.mic_noise_filter_info), getString(R.string.mic_plain_info))
        AlertDialog.Builder(this)
            .setTitle(R.string.mic_title)
            .setSingleChoiceItems(rows, if (VoiceSettings.usesPlainMic(this)) 1 else 0) { dialog, row ->
                VoiceSettings.setUsesPlainMic(this, row == 1)
                refreshStatus()
                dialog.dismiss()
            }
            .show()
    }

    // ---------------------------------------------------------------- Updates

    /**
     * Checks GitHub for a newer release about once a week when this screen is
     * opened (same as FlipLaunch's Home screen) and, if there is one, asks the
     * user whether to install it. The Check for Updates button checks on demand.
     */
    private fun maybeCheckForUpdate() {
        if (!UpdateChecker.isCheckDue(this)) return
        updateLoader.load(
            // A failed check is dropped by BackgroundLoader and tried again in a day.
            produce = { UpdateChecker.check(this) },
            consume = { release ->
                refreshStatus()
                // If this screen was left mid-check, the Update button and the notification do it.
                if (release != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    showUpdatePrompt(release)
                }
            },
        )
    }

    /** Android 13 and newer: asks once to show notifications, for the update notice. Returns
     *  true if it asked. */
    private fun maybeAskForNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (ProvisioningSettings.wasAskedForNotifications(this)) return false
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) return false
        ProvisioningSettings.setAskedForNotifications(this)
        requestNotifications.launch(permission)
        return true
    }

    /** Manual counterpart to the weekly automatic check ([maybeCheckForUpdate]). */
    private fun checkForUpdate() {
        Toast.makeText(this, R.string.update_checking, Toast.LENGTH_SHORT).show()
        updateLoader.load(
            produce = {
                try {
                    Result.success(UpdateChecker.check(this))
                } catch (e: Exception) {
                    Result.failure(e)
                }
            },
            consume = { result ->
                refreshStatus()
                val release = result.getOrNull()
                when {
                    result.isFailure ->
                        Toast.makeText(this, R.string.update_check_failed, Toast.LENGTH_LONG).show()
                    release == null ->
                        Toast.makeText(this, R.string.update_up_to_date, Toast.LENGTH_SHORT).show()
                    else -> showUpdatePrompt(release)
                }
            },
        )
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = "$packageName/${TurboVoiceAccessibilityService::class.java.name}"
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }
}
