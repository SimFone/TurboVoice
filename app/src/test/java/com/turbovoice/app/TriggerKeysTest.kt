package com.turbovoice.app

import android.view.KeyEvent
import com.turbovoice.app.TriggerKeys.Choice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerKeysTest {

    @Test
    fun keysThePhoneNeedsAreRefused() {
        for (code in listOf(
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_STAR,
            KeyEvent.KEYCODE_POUND, KeyEvent.KEYCODE_CLEAR, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_CALL,
            KeyEvent.KEYCODE_ENDCALL,
        )) assertEquals("keycode $code", Choice.NEEDED_BY_PHONE, TriggerKeys.check(TriggerKey(code, 1)))
    }

    @Test
    fun otherKeysAreAllowed() {
        // 288 is the E4610's Camera key.
        for (code in listOf(
            KeyEvent.KEYCODE_F4, 287, KeyEvent.KEYCODE_F3, 288, KeyEvent.KEYCODE_CAMERA,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
        )) assertEquals("keycode $code", Choice.OK, TriggerKeys.check(TriggerKey(code)))
    }

    @Test
    fun aKeyMatchesItselfWhateverItsScanCode() {
        val camera = TriggerKey(KeyEvent.KEYCODE_CAMERA, 212)
        assertTrue(TriggerKeys.matches(camera, KeyEvent.KEYCODE_CAMERA, 0))
        assertFalse(TriggerKeys.matches(camera, KeyEvent.KEYCODE_F4, 212))
    }

    @Test
    fun bothMicCodesAreOneKey() {
        assertTrue(TriggerKeys.matches(TriggerKey(KeyEvent.KEYCODE_F4), 287, 171))
        assertTrue(TriggerKeys.matches(TriggerKey(287, 171), KeyEvent.KEYCODE_F4, 62))
        assertFalse(TriggerKeys.matches(TriggerKey(287, 171), 288, 171))
    }

    @Test
    fun buttonsWithNoKeycodeAreToldApartByScanCode() {
        val side = TriggerKey(KeyEvent.KEYCODE_UNKNOWN, 766)
        assertEquals(Choice.OK, TriggerKeys.check(side))
        assertTrue(TriggerKeys.matches(side, KeyEvent.KEYCODE_UNKNOWN, 766))
        assertFalse(TriggerKeys.matches(side, KeyEvent.KEYCODE_UNKNOWN, 763))
        assertFalse(TriggerKeys.matches(side, KeyEvent.KEYCODE_F4, 766))
    }

    @Test
    fun aButtonWithNeitherCodeNeverMatches() {
        val nothing = TriggerKey(KeyEvent.KEYCODE_UNKNOWN, 0)
        assertEquals(Choice.CANT_IDENTIFY, TriggerKeys.check(nothing))
        assertFalse(TriggerKeys.matches(nothing, KeyEvent.KEYCODE_UNKNOWN, 0))
    }
}
