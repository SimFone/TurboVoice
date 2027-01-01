package com.turbovoice.app

import android.app.Activity
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import java.util.Locale

/**
 * Asks the user whether to install [release] (noting that Wi-Fi is preferred
 * for the download). Install opens [UpdateActivity], which downloads it and
 * hands it to the system installer.
 */
fun Activity.showUpdatePrompt(release: UpdateRelease) {
    val sizeMb = String.format(Locale.getDefault(), "%.1f", release.apkSizeBytes / 1_048_576.0)
    var message = getString(R.string.update_available_message, sizeMb)
    if (!UpdateChecker.isOnWifi(this)) {
        message += "\n\n" + getString(R.string.update_on_mobile_data)
    }
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.update_available_title, release.versionName))
        .setMessage(message)
        .setPositiveButton(R.string.update_install) { _, _ ->
            startActivity(Intent(this, UpdateActivity::class.java).putExtra(UpdateActivity.EXTRA_AGREED, true))
        }
        .setNegativeButton(R.string.update_later, null)
        .show()
}
