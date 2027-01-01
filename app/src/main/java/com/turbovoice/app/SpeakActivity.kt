package com.turbovoice.app

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.turbovoice.app.voice.KeyShare
import com.turbovoice.app.voice.LiveProtocol
import com.turbovoice.app.voice.SpeechEnd
import com.turbovoice.app.voice.VoiceSettings
import com.turbovoice.app.voice.WEAK_SIGNAL
import com.turbovoice.app.voice.WhisperVoiceInputHelper
import kotlin.math.min

/**
 * The "speak now" screen other apps open with RecognizerIntent.ACTION_RECOGNIZE_SPEECH: a gray
 * strip over the app that asked. It listens at once, ends by itself when the talking stops (or
 * on OK), and hands the words back. Needs no accessibility. Any app may open it (the owner's
 * choice); it only ever records while it's on screen.
 */
class SpeakActivity : Activity() {

    private enum class State { WAITING, LISTENING, SENDING, FAILED, NO_KEY }

    private val handler = Handler(Looper.getMainLooper())
    private val helper by lazy { WhisperVoiceInputHelper(this, alwaysAnswers = true) }
    private lateinit var strip: StatusStrip
    private lateinit var hint: TextView
    private var state = State.WAITING
    private var lastLevel = 0
    private var watch: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        if (!VoiceSettings.servesOtherApps(this)) {
            Toast.makeText(this, R.string.speak_off, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        buildScreen()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            listen()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            say(State.WAITING, StatusStrip.Mode.NOTE, getString(R.string.speak_needs_mic), R.string.speak_hint_back)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) listen() else finish()
    }

    /** Left for another screen (Home, a call): stop recording. */
    override fun onStop() {
        super.onStop()
        if (state == State.LISTENING || state == State.SENDING) finish()
    }

    override fun onDestroy() {
        stopWatching()
        helper.cancel()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) {
            return super.onKeyDown(keyCode, event)
        }
        // Repeats come from a button still held from the app that opened this.
        if (event.repeatCount == 0) {
            when (state) {
                State.LISTENING -> send()
                State.FAILED -> listen()
                State.NO_KEY -> {
                    startActivity(Intent(this, VoiceSetupActivity::class.java))
                    finish()
                }
                State.WAITING, State.SENDING -> {}
            }
        }
        return true
    }

    private fun listen() {
        if (!VoiceSettings.hasApiKey(this)) {
            KeyShare.syncAsync(this) // another Turbo app may have one; the next try uses it
            say(State.NO_KEY, StatusStrip.Mode.NOTE, getString(R.string.toast_no_voice_key), R.string.speak_hint_set_up)
            return
        }
        val request = SpeechRequest.from(intent)
        helper.language = request.language
        val started = helper.startRecording { words ->
            if (state == State.LISTENING && words.isNotBlank()) {
                strip.show(StatusStrip.Mode.LISTENING, LiveProtocol.tail(words))
            }
        }
        if (!started) {
            say(State.FAILED, StatusStrip.Mode.NOTE, getString(R.string.speak_no_recording), R.string.speak_hint_retry)
            return
        }
        say(State.LISTENING, StatusStrip.Mode.LISTENING, getString(R.string.speak_listening), R.string.speak_hint_listening)
        watchForTheEnd(SpeechEnd(request.quietMs))
    }

    private fun watchForTheEnd(end: SpeechEnd) {
        val startedAt = SystemClock.elapsedRealtime()
        val tick = object : Runnable {
            override fun run() {
                if (state != State.LISTENING) return
                lastLevel = helper.level() // reading it resets it, so the strip gets it from here
                if (end.isOver(lastLevel, SystemClock.elapsedRealtime() - startedAt)) send()
                else handler.postDelayed(this, 100)
            }
        }
        watch = tick
        handler.postDelayed(tick, 100)
    }

    private fun stopWatching() {
        watch?.let { handler.removeCallbacks(it) }
        watch = null
    }

    private fun send() {
        stopWatching()
        say(State.SENDING, StatusStrip.Mode.WORKING, getString(R.string.speak_typing), R.string.speak_hint_back)
        helper.stopRecordingAndTranscribe(
            onResult = { text -> if (!isFinishing) deliver(text) },
            onError = { message ->
                if (!isFinishing) {
                    val mode = if (message == WEAK_SIGNAL) StatusStrip.Mode.WARNING else StatusStrip.Mode.NOTE
                    say(State.FAILED, mode, message, R.string.speak_hint_retry)
                }
            },
        )
    }

    /** The words go back as the screen's result, or through the PendingIntent if one was given. */
    private fun deliver(text: String) {
        val answer = Intent()
            .putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text))
            .putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, floatArrayOf(1f))
        setResult(RESULT_OK, answer)
        try {
            @Suppress("DEPRECATION")
            val reply = intent.getParcelableExtra<PendingIntent>(RecognizerIntent.EXTRA_RESULTS_PENDINGINTENT)
            if (reply != null) {
                intent.getBundleExtra(RecognizerIntent.EXTRA_RESULTS_PENDINGINTENT_BUNDLE)?.let { answer.putExtras(it) }
                reply.send(this, RESULT_OK, answer)
            }
        } catch (e: Exception) { // the other app's extras can be anything
            Log.w("TurboVoiceSpeech", "couldn't answer through the PendingIntent: ${e.javaClass.simpleName}")
        }
        finish()
    }

    private fun say(state: State, mode: StatusStrip.Mode, message: String, hintText: Int) {
        this.state = state
        strip.show(mode, message)
        hint.setText(hintText)
    }

    private fun buildScreen() {
        val metrics = resources.displayMetrics
        val unit = min(metrics.widthPixels, metrics.heightPixels) / 240f
        strip = StatusStrip(this) { lastLevel }
        hint = TextView(this).apply {
            setTextColor(0xFF1C1C1C.toInt())
            setBackgroundColor(0xFFE4E4E4.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 12 * unit)
            gravity = Gravity.CENTER
            val pad = (3 * unit).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val wide = ViewGroup.LayoutParams.MATCH_PARENT
            addView(strip, LinearLayout.LayoutParams(wide, strip.stripHeight))
            addView(hint, LinearLayout.LayoutParams(wide, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(column)
    }
}
