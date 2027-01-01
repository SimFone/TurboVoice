package com.turbovoice.app

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Downloads the update and opens Android's Install screen. On Wi-Fi the download starts by
 * itself; on mobile data it shows the size and waits for OK. Back stops it.
 */
class UpdateActivity : AppCompatActivity() {

    private val loader = BackgroundLoader()
    private val cancelled = AtomicBoolean(false)
    private lateinit var message: TextView
    private lateinit var progress: ProgressBar
    private lateinit var button: Button
    private var apk: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_update)
        message = findViewById(R.id.updateMessage)
        progress = findViewById(R.id.updateProgress)
        button = findViewById(R.id.updateButton)

        val release = ProvisioningSettings.getAvailableUpdate(this)
        if (release == null) {
            message.setText(R.string.update_up_to_date)
            offer(android.R.string.ok) { finish() }
            return
        }
        findViewById<TextView>(R.id.updateTitle).text = getString(R.string.update_to, release.versionName)
        if (intent.getBooleanExtra(EXTRA_AGREED, false) || UpdateChecker.isOnWifi(this)) {
            download(release)
        } else {
            val sizeMb = String.format(Locale.getDefault(), "%.1f", release.apkSizeBytes / 1_048_576.0)
            message.text = getString(R.string.update_ask_mobile_data, sizeMb)
            offer(R.string.update_download) { download(release) }
        }
    }

    override fun onDestroy() {
        cancelled.set(true)
        loader.cancel()
        super.onDestroy()
    }

    private fun download(release: UpdateRelease) {
        button.visibility = View.GONE
        progress.visibility = View.VISIBLE
        progress.progress = 0
        message.setText(R.string.update_downloading)
        loader.load(
            produce = {
                // BackgroundLoader drops a failed produce() silently; report it as null instead.
                try {
                    UpdateChecker.download(this, release, cancelled) { percent ->
                        runOnUiThread { progress.progress = percent }
                    }
                } catch (e: Exception) {
                    null
                }
            },
            consume = { file ->
                progress.visibility = View.GONE
                apk = file
                if (file == null) {
                    message.setText(R.string.update_failed)
                    offer(R.string.update_try_again) { download(release) }
                } else {
                    // Stays here in case the Install screen is left, or Android first asks to
                    // allow installs from TurboVoice.
                    message.setText(R.string.update_ready)
                    offer(R.string.update_install) { install() }
                    install()
                }
            },
        )
    }

    private fun install() {
        val file = apk ?: return
        try {
            startActivity(UpdateChecker.installIntent(this, file))
        } catch (e: Exception) {
            message.setText(R.string.update_install_failed)
        }
    }

    private fun offer(label: Int, action: () -> Unit) {
        button.setText(label)
        button.setOnClickListener { action() }
        button.visibility = View.VISIBLE
        button.requestFocus()
    }

    companion object {
        /** The user already chose Install in a box that gave the size. */
        const val EXTRA_AGREED = "agreed"
    }
}
