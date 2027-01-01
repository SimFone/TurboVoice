package com.turbovoice.app

/** Works out a text field's new contents for inserting without the clipboard. No Android state,
 *  so it's unit-tested (FieldEditTest). */
object FieldEdit {

    data class Result(val text: String, val cursor: Int)

    /**
     * [insert] put at the cursor of a field holding [text], or null when it isn't certain what
     * the field really holds. Kyocera reports an empty field's hint as its text and its
     * "showing hint" flag can be wrong, so with the cursor at the very start the text may be a
     * hint: guessing would either type the hint into the message or wipe real text.
     */
    fun insert(
        text: String?,
        showingHint: Boolean,
        selectionStart: Int,
        selectionEnd: Int,
        insert: String,
    ): Result? {
        if (text.isNullOrEmpty() || showingHint) return Result(insert, insert.length)
        val start = minOf(selectionStart, selectionEnd)
        val end = maxOf(selectionStart, selectionEnd)
        if (start < 0 || end == 0 || end > text.length) return null
        return Result(text.replaceRange(start, end, insert), start + insert.length)
    }
}
