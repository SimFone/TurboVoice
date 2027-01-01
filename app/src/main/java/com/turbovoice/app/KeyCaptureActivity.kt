package com.turbovoice.app

import android.os.Bundle
import android.view.KeyEvent
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** "It would open a dialog to press any key, then it would save/memorize
 *  that key" — a plain Activity rather than an actual AlertDialog, since
 *  a Dialog's own window can behave inconsistently for raw key capture
 *  across OEM builds (a lesson learned the hard way elsewhere in this
 *  project). Back cancels. Keys the phone needs for typing and calls
 *  (TriggerKeys) are refused with a message, and the screen stays open. */
class KeyCaptureActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_key_capture)
    }

    /** Here rather than in onKeyDown, so AppCompat never sees MENU and opens its own panel. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !isFinishing) {
            capture(TriggerKey(event.keyCode, event.scanCode))
        }
        return true
    }

    private fun capture(key: TriggerKey) {
        when (TriggerKeys.check(key)) {
            TriggerKeys.Choice.NEEDED_BY_PHONE -> showPrompt(R.string.key_needed_by_phone)
            TriggerKeys.Choice.CANT_IDENTIFY -> showPrompt(R.string.key_cant_identify)
            TriggerKeys.Choice.OK -> {
                TriggerKeyStorage.set(this, key)
                var message = getString(R.string.trigger_key_saved, TriggerKeys.describe(key))
                if (key.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                    message += "\n" + getString(R.string.trigger_key_volume_up)
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun showPrompt(reason: Int) {
        findViewById<TextView>(R.id.keyCapturePrompt).text =
            getString(reason) + "\n\n" + getString(R.string.key_capture_prompt)
    }
}
