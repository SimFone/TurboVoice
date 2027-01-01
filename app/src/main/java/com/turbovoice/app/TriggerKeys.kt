package com.turbovoice.app

import android.view.KeyEvent

/** The user's trigger key. [scanCode] is 0 when it isn't known (saved by version 1.0.2 or older). */
data class TriggerKey(val keyCode: Int, val scanCode: Int = 0)

/** Which keys may be the trigger key, and which presses count as it. No Android state, so it's
 *  unit-tested (TriggerKeysTest). */
object TriggerKeys {

    /** Kyocera's Mic key sends F4 or 287 depending on the model and on what has focus
     *  (Flip-DumbPhoneGuide docs/keys.md), so either one means "Mic". */
    private val MIC = setOf(KeyEvent.KEYCODE_F4, 287)

    /** Keys needed to type, move around and make calls while a text field is in focus. */
    private val NEEDED = setOf(
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_NUMPAD_MULTIPLY, KeyEvent.KEYCODE_POUND,
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_CLEAR, KeyEvent.KEYCODE_DEL,
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT,
        KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_ENDCALL,
        KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER,
    ) + (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) + (KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9)

    enum class Choice { OK, NEEDED_BY_PHONE, CANT_IDENTIFY }

    fun check(key: TriggerKey): Choice = when {
        key.keyCode in NEEDED -> Choice.NEEDED_BY_PHONE
        key.keyCode == KeyEvent.KEYCODE_UNKNOWN && key.scanCode == 0 -> Choice.CANT_IDENTIFY
        else -> Choice.OK
    }

    /** True if a press of [keyCode]/[scanCode] is the [saved] trigger key. Buttons without a
     *  keycode of their own all send KEYCODE_UNKNOWN, so those are told apart by scan code. */
    fun matches(saved: TriggerKey, keyCode: Int, scanCode: Int): Boolean = when (saved.keyCode) {
        KeyEvent.KEYCODE_UNKNOWN ->
            keyCode == KeyEvent.KEYCODE_UNKNOWN && saved.scanCode != 0 && scanCode == saved.scanCode
        in MIC -> keyCode in MIC
        else -> keyCode == saved.keyCode
    }

    fun describe(key: TriggerKey): String =
        if (key.keyCode == KeyEvent.KEYCODE_UNKNOWN) "button ${key.scanCode}"
        else KeyEvent.keyCodeToString(key.keyCode)
}
