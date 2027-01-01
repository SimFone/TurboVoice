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

    /** The phone's language (e.g. Locale.getDefault().language) as Whisper names it, or null
     *  when Whisper doesn't know it (then Whisper detects the language itself). */
    fun whisperLanguage(phoneLanguage: String?): String? {
        val code = phoneLanguage?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
        val mapped = ALIASES[code] ?: code
        return mapped.takeIf { it in WHISPER_LANGUAGES }
    }

    /** The extra form fields for one clip: temperature 0 and the phone's language. No prompt:
     *  an example sentence (sent 2026-12-17 to 12-31) made Whisper rewrite speech into tidy
     *  sentences and invent text on silence; the Groq version sent none (owner, 2026-12-31). */
    fun formFields(phoneLanguage: String?): List<Pair<String, String>> {
        val fields = mutableListOf("temperature" to "0")
        val language = whisperLanguage(phoneLanguage)
        if (language != null) fields += "language" to language
        return fields
    }

    /** How long to wait for the text of a [clipMs] long recording before giving up on a weak
     *  connection: 15 seconds, plus half the clip's length for sending a longer one, 45 at most. */
    fun timeoutMs(clipMs: Long): Long = (15_000L + clipMs / 2).coerceAtMost(45_000L)

    /** One piece of Whisper's answer, with its own scores (null when the service left them out). */
    data class Segment(
        val text: String,
        val noSpeechProb: Double?,
        val avgLogprob: Double?,
        val compressionRatio: Double?,
    )

    /** True when Whisper itself marks [s] as made up: OpenAI Whisper's own no-speech rule
     *  (no_speech_prob over 0.6 with avg_logprob under -1), or text that repeats itself
     *  (compression_ratio over 2.4). Missing scores never drop a piece. */
    fun isMadeUp(s: Segment): Boolean =
        (s.noSpeechProb != null && s.avgLogprob != null && s.noSpeechProb > 0.6 && s.avgLogprob < -1.0) ||
            (s.compressionRatio != null && s.compressionRatio > 2.4)

    /** The text to type: [fullText] when there are no pieces or none is made up, otherwise the
     *  pieces that are left, joined (owner, 2026-12-31: no made-up phrases). */
    fun spokenText(fullText: String, segments: List<Segment>): String {
        if (segments.isEmpty() || segments.none(::isMadeUp)) return fullText.trim()
        return segments.filterNot(::isMadeUp).map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    }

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
        // Owner, 2027-01-01: whistling was typed as the word.
        "whistling", "whistles", "whistle", "whistling sound", "whistle blowing", "sound of whistling",
    )

    /** "*crickets*": always a sound, whatever it says (owner, 2027-01-01). */
    private val STARRED = Regex("\\*+[^*\\s](?:[^*]*[^*\\s])?\\*+")

    /** "[...]" or "(...)": a sound when it names one (SOUND). */
    private val LABEL = Regex("\\[([^\\[\\]]*)]|\\(([^()]*)\\)")

    private val SOUND = Regex(
        "\\b(whistl\\w*|music\\w*|applau\\w*|clapping|laugh\\w*|chuckl\\w*|giggl\\w*|cough\\w*|sneez\\w*|" +
            "sniff\\w*|sigh\\w*|gasp\\w*|breath\\w*|hum|hums|humming|singing|silence|noises?|sounds?|static|" +
            "beep\\w*|buzz\\w*|ringing|click\\w*|knock\\w*|bark\\w*|chirp\\w*|wind|engine|inaudible|" +
            "blank_audio|unintelligible|indistinct|speaking in foreign language|foreign)\\b"
    )

    /** [text] without Whisper's sound labels, such as "*crickets*", "(whistling)" or "[Music]". Other
     *  words in brackets stay, like the area code in "(555) 123-4567". */
    fun withoutSoundLabels(text: String): String {
        val cleaned = LABEL.replace(STARRED.replace(text, " ")) { if (SOUND.containsMatchIn(it.value.lowercase())) " " else it.value }
            .replace(Regex("[♪♫]+"), " ")
        if (cleaned == text) return text
        return cleaned.replace(Regex("\\s+([.,!?])"), "$1").replace(Regex("\\s+"), " ").trim()
    }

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
