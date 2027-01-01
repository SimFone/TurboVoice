package com.turbovoice.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FieldEditTest {

    private fun insert(text: String?, start: Int, end: Int, hint: Boolean = false) =
        FieldEdit.insert(text, hint, start, end, "new")

    @Test
    fun emptyOrHintFieldsGetJustTheNewText() {
        assertEquals(FieldEdit.Result("new", 3), insert(null, -1, -1))
        assertEquals(FieldEdit.Result("new", 3), insert("", 0, 0))
        assertEquals(FieldEdit.Result("new", 3), insert("Type a message", 0, 0, hint = true))
    }

    @Test
    fun insertsAtTheCursor() {
        assertEquals(FieldEdit.Result("ab new", 6), insert("ab ", 3, 3))
        assertEquals(FieldEdit.Result("anewb", 4), insert("ab", 1, 1))
    }

    @Test
    fun replacesASelectionInEitherDirection() {
        assertEquals(FieldEdit.Result("anewd", 4), insert("abcd", 1, 3))
        assertEquals(FieldEdit.Result("anewd", 4), insert("abcd", 3, 1))
    }

    @Test
    fun givesUpWhenTheTextMayBeAHintOrTheCursorIsUnknown() {
        assertNull(insert("Type a message", 0, 0))
        assertNull(insert("ab", -1, -1))
        assertNull(insert("ab", 1, 9))
    }
}
