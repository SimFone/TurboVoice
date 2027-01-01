// From TurboType (github.com/Ben-Showalter/TurboType), branch claude/fireworks-voice; same rules
// in both apps (package line only).
package com.turbovoice.app.voice

/**
 * What TurboVoice (like TurboType) sends with each clip besides the audio, and what it throws away from the
 * answer (owner's request, 2026-12-17: make DeepInfra's results as clean as Groq's). Pure
 * Kotlin, so it is unit-tested; the same rules are meant to be copied into TurboVoice,
 * TurboText and TurboTranslate.
 */
object WhisperRequest {

    /** Whisper's language codes (its tokenizer's list). */
    private val WHISPER_LANGUAGES = setOf(
        "en", "zh", "de", "es", "ru", "ko", "fr", "ja", "pt", "tr", "pl", "ca", "nl", "ar", "sv",
        "it", "id", "hi", "fi", "vi", "he", "uk", "el", "ms", "cs", "ro", "da", "hu", "ta", "no",
        "th", "ur", "hr", "bg", "lt", "la", "mi", "ml", "cy", "sk", "te", "fa", "lv", "bn", "sr",
        "az", "sl", "kn", "et", "mk", "br", "eu", "is", "hy", "ne", "mn", "bs", "kk", "sq", "sw",
        "gl", "mr", "pa", "si", "km", "sn", "yo", "so", "af", "oc", "ka", "be", "tg", "sd", "gu",
        "am", "yi", "lo", "uz", "fo", "ht", "ps", "tk", "nn", "mt", "sa", "lb", "my", "bo", "tl",
        "mg", "as", "tt", "haw", "ln", "ha", "ba", "jw", "su", "yue",
    )

    /** Java's old codes and other spellings that Whisper names differently. */
    private val ALIASES = mapOf("iw" to "he", "in" to "id", "ji" to "yi", "nb" to "no", "jv" to "jw", "fil" to "tl")

    /** A well-punctuated English sentence. Whisper copies the style of its prompt, so this
     *  brings back full stops, commas, question marks and capitals. English only. */
    const val ENGLISH_PROMPT = "Hi, I'm texting you. Is that okay? Yes, see you at 5:30."

    /** The phone's language (e.g. Locale.getDefault().language) as Whisper names it, or null
     *  when Whisper doesn't know it (then Whisper detects the language itself). */
    fun whisperLanguage(phoneLanguage: String?): String? {
        val code = phoneLanguage?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
        val mapped = ALIASES[code] ?: code
        return mapped.takeIf { it in WHISPER_LANGUAGES }
    }

    /** The prompt: the English sentence, in English only. The user's names and words were
     *  sent here too (2026-12-23) but made DeepInfra answer every clip with nothing, even at
     *  200 characters (2026-12-28), so they were removed (owner's choice). */
    fun prompt(phoneLanguage: String?): String? =
        if (whisperLanguage(phoneLanguage) == "en") ENGLISH_PROMPT else null

    /** The extra form fields for one clip. */
    fun formFields(phoneLanguage: String?): List<Pair<String, String>> {
        val fields = mutableListOf("temperature" to "0")
        val language = whisperLanguage(phoneLanguage)
        if (language != null) fields += "language" to language
        prompt(phoneLanguage)?.let { fields += "initial_prompt" to it }
        return fields
    }

    /** How long to wait for the text before giving up on a weak connection: 15 seconds, plus
     *  half the clip's length for sending a longer one, 45 at most. Clips are recorded at
     *  64 kbps, so 8 bytes are one millisecond. */
    fun timeoutMs(clipBytes: Long): Long = (15_000L + clipBytes / 8 / 2).coerceAtMost(45_000L)

    /** True when [text] reads the whole English prompt sentence back, as Whisper sometimes does
     *  on near-silence: every word of the result is from the prompt and all of its words are
     *  there. Real replies made of some of its words ("Yes, see you") are kept. */
    fun isPromptEcho(text: String, phoneLanguage: String?): Boolean {
        val prompt = prompt(phoneLanguage) ?: return false
        val promptWords = wordsOf(prompt).toHashSet()
        val result = wordsOf(text).toHashSet()
        return result.isNotEmpty() && promptWords.containsAll(result) && result.containsAll(promptWords)
    }

    private fun wordsOf(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).map { it.trim('\'') }.filter { it.isNotEmpty() }

    /** What Whisper is known to "hear" in noise, silence or a pause. A result that is only one
     *  of these is dropped. Compared lower-case, without punctuation or spaces at the ends.
     *  Short words people really text ("Thank you.", "Okay.", "Bye.") are NOT here: the owner
     *  wants them typed (2026-12-28, after a dictated "Thank you." was dropped). Odd guesses
     *  the owner saw typed on silence ("I'm a kid.", 2026-12-28) are. */
    private val HALLUCINATIONS = setOf(
        "", "you", "thanks for watching", "thank you for watching", "thank you for watching!",
        "please subscribe", "subscribe", "like and subscribe", "uh", "um", "hmm",
        "music", "applause", "silence", "blank_audio", "inaudible",
        "i'm a kid", "the end",
    )

    /** True when [text] is nothing but a noise/silence hallucination (or empty punctuation). */
    fun isHallucination(text: String): Boolean {
        val core = text.trim()
            .trim { !it.isLetterOrDigit() }
            .removePrefix("[").removeSuffix("]")
            .lowercase()
            .replace(Regex("[.,!?]+"), "")
            .replace(Regex("\\s+"), " ")
        return core in HALLUCINATIONS
    }
}
