package com.turbovoice.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast
import com.turbovoice.app.voice.KeyShare
import com.turbovoice.app.voice.ManagedConfig
import com.turbovoice.app.voice.VoiceSettings
import com.turbovoice.app.voice.WhisperVoiceInputHelper

/** System-wide voice-to-text: hold a hardware key from inside any app,
 *  anywhere, and whatever's said gets transcribed (via DeepInfra's Whisper
 *  API, same as TurboType's and TurboText's own voice input) and inserted into whichever
 *  text field currently has focus in that app.
 *
 *  Modeled on Google's own Voice Access app — disassembling it confirmed
 *  it's built the same underlying way this is: an AccessibilityService
 *  using findFocus(FOCUS_INPUT) + ACTION_SET_TEXT to read and write the
 *  focused field in whatever app is in front, regardless of which app
 *  that is. That part transfers directly.
 *
 *  What doesn't transfer: Voice Access's own UI is a floating button you
 *  tap to start listening. This phone has no touchscreen at all, so a
 *  tap target is a non-starter here, the same reason FlipText/TurboText
 *  couldn't use anything Google or Kyocera built with touch in mind
 *  either. This uses a hardware key instead — the exact same onKeyEvent
 *  pattern TurboText's own KeyButtonAccessibilityService already proved
 *  reliable on this device.
 *
 *  The key is taken only while a text field is in focus. Anywhere else it
 *  passes through untouched, so a Camera or volume key can be the trigger
 *  and still do its normal job.
 *
 *  Trigger: entirely user-selectable via MainActivity's "Set Trigger
 *  Key" button (see TriggerKeyStorage / KeyCaptureActivity, ported from
 *  TurboLaunch's own shortcut-key picker). No key is hardcoded and
 *  nothing is intercepted until the user picks one — onKeyEvent below
 *  is a no-op with no trigger key set. Steer users away from VOLUME_UP
 *  specifically: a real device log showed "no focused editable field —
 *  not starting recording" on every attempt, because pressing it pops
 *  up the phone's own volume UI, which apparently becomes the focused
 *  window itself (it has no editable field, so
 *  findFocusedEditableNode() correctly comes up empty), stealing focus
 *  away from whatever field was actually focused a moment earlier. This
 *  device's dedicated Mic/Assistant button (KEYCODE_F4 /
 *  KEYCODE_SPEAKER_IN) doesn't have that problem and is a good
 *  suggested default for users to pick, since nothing else on this
 *  device reacts to it and TurboText's own accessibility service
 *  listens for PTT specifically, not this button — but it's just a
 *  suggestion. Safe to consume outright and
 *  start recording immediately on press rather than requiring a
 *  long-press debounce, since there's no competing normal function to
 *  accidentally interrupt. Confirmed working already in this same
 *  repo's sibling VoiceTyper app on this exact hardware. */
class TurboVoiceAccessibilityService : AccessibilityService() {

    private var isRecording = false
    private var voiceHelper: WhisperVoiceInputHelper? = null

    /** "No voice key. Set it up now? OK = yes" is showing (TurboType's offer): OK within
     *  [SETUP_OFFER_MS] opens the setup screen; any other key dismisses it. */
    private var setupOffered = false
    private var setupOkDown = false
    private val endSetupOffer = Runnable {
        if (setupOffered) removeStatusOverlay()
        setupOffered = false
        setupOkDown = false
    }
    private var windowManager: WindowManager? = null
    private var statusOverlay: View? = null
    private var overlayAutoHides = false
    private var vibrator: Vibrator? = null

    // Set when the lead-in space (see startRecording) was actually pasted,
    // so an error/no-speech result knows to clean it back out instead of
    // leaving a stray space sitting in the field.
    private var pastedLeadingSpace = false

    private val handler = Handler(Looper.getMainLooper())

    // Mic bounce guard (as TurboType): a Kyocera Mic key sent a second press 109 ms after it was
    // released (E4810, 2026-12-23), which started a tiny second recording. A press within
    // VOICE_BOUNCE_MS of the last release is ignored, and so is its UP.
    private var lastTriggerUpAt = 0L
    private var bouncedTriggerDown = false

    // Whether this service took the trigger key's last DOWN. Its repeats and UP go the same way,
    // so no app ever sees half a press.
    private var triggerTaken = false

    private var mdmReceiver: android.content.BroadcastReceiver? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        voiceHelper = WhisperVoiceInputHelper(this)
        VoiceSettings.forgetGroqSettings(this)
        // One voice setup for all the Turbo apps: copy a newer one, and follow the MDM's.
        KeyShare.syncAsync(this)
        ManagedConfig.unregister(this, mdmReceiver)
        mdmReceiver = ManagedConfig.register(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator

        // Set programmatically as well as via the XML config — belt and
        // suspenders, since this OEM's Android build has been inconsistent
        // about honoring manifest-declared accessibility flags reliably
        // (same lesson learned building VoiceTyper on this same device).
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPES_ALL_MASK
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.DEFAULT
            notificationTimeout = 100
        }
        Log.i(TAG, "TurboVoice accessibility service connected, watching for ${currentTriggerDescription()}")
    }

    /** True if [event] is the user's chosen trigger key. False (never
     *  triggers) if the user hasn't set one yet — there is no fallback
     *  default key. */
    private fun isTriggerKeyEvent(event: KeyEvent): Boolean {
        val trigger = TriggerKeyStorage.get(this) ?: return false
        return TriggerKeys.matches(trigger, event.keyCode, event.scanCode)
    }

    private fun currentTriggerDescription(): String =
        TriggerKeyStorage.get(this)?.let { TriggerKeys.describe(it) } ?: "none set"

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (setupOffered && handleSetupOffer(event)) return true
        if (!isTriggerKeyEvent(event)) return super.onKeyEvent(event)
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) triggerTaken = handleTriggerDown(event)
            KeyEvent.ACTION_UP -> if (triggerTaken) {
                triggerTaken = false
                handleTriggerUp(event)
                return true
            }
        }
        return if (triggerTaken) true else super.onKeyEvent(event)
    }

    /** Returns true if this press is ours. It is only while a text field is in focus, so that
     *  everywhere else the key keeps its normal job (Camera, Volume Down, …). */
    private fun handleTriggerDown(event: KeyEvent): Boolean {
        if (isRecording) return true
        if (isTurboTextForeground()) {
            // TurboText has its own built-in voice-to-text (its Soft-Right
            // key). Leaving this button completely alone while TurboText is
            // the app on screen avoids the two apps fighting over
            // RECORD_AUDIO and the focused field at the same time.
            Log.i(TAG, "TurboText is foreground — not intercepting the trigger key")
            return false
        }
        if (event.eventTime - lastTriggerUpAt < VOICE_BOUNCE_MS) {
            Log.i(TAG, "ignored a trigger key bounce ${event.eventTime - lastTriggerUpAt} ms after release")
            bouncedTriggerDown = true
            return true
        }
        val field = findFocusedEditableNode()
        if (field == null) {
            Log.i(TAG, "no focused editable field — leaving the trigger key alone")
            return false
        }
        if (VoiceSettings.hasApiKey(this)) {
            startRecording(field)
        } else {
            KeyShare.syncAsync(this) // another Turbo app may have one; the next press uses it
            offerVoiceSetup()
        }
        field.recycle()
        return true
    }

    private fun handleTriggerUp(event: KeyEvent) {
        if (bouncedTriggerDown) {
            bouncedTriggerDown = false
            return
        }
        lastTriggerUpAt = event.eventTime
        if (isRecording) stopRecordingAndInsert()
    }

    /** While the setup offer shows: OK (DPAD_CENTER or ENTER) opens setup, both halves of the
     *  press consumed; any other key's DOWN dismisses it and passes through. Returns true when
     *  the key was consumed. */
    private fun handleSetupOffer(event: KeyEvent): Boolean {
        val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER
        if (ok) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0) setupOkDown = true
                return true
            }
            if (event.action == KeyEvent.ACTION_UP && setupOkDown) {
                handler.removeCallbacks(endSetupOffer)
                endSetupOffer.run()
                openVoiceSetup()
                return true
            }
            return false
        }
        if (event.action == KeyEvent.ACTION_DOWN && !isTriggerKeyEvent(event)) {
            handler.removeCallbacks(endSetupOffer)
            endSetupOffer.run()
        }
        return false
    }

    /** No voice key yet: say so on the status overlay, with a toast so it's noticed, and let
     *  OK open the setup screen for a few seconds. */
    private fun offerVoiceSetup() {
        Log.i(TAG, "no voice key — offering setup")
        showStatusOverlay(getString(R.string.no_voice_key_offer))
        Toast.makeText(this, R.string.toast_no_voice_key, Toast.LENGTH_SHORT).show()
        setupOffered = true
        setupOkDown = false
        handler.removeCallbacks(endSetupOffer)
        handler.postDelayed(endSetupOffer, SETUP_OFFER_MS)
    }

    /** Guide: an accessibility service starts activities through PendingIntent.send(). Its own
     *  task (NEW_TASK, taskAffinity=""), so Back returns to the app the user was in. */
    private fun openVoiceSetup() {
        val intent = Intent(this, VoiceSetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        try {
            PendingIntent.getActivity(this, 0, intent, flags).send()
        } catch (e: Exception) {
            Log.w(TAG, "couldn't open voice setup via PendingIntent", e)
            try {
                startActivity(intent)
            } catch (e2: Exception) {
                Log.w(TAG, "couldn't open voice setup", e2)
            }
        }
    }

    private fun startRecording(focused: AccessibilityNodeInfo) {
        // Live engine: the words so far show on the overlay while the key is held; they are
        // pasted only on release, when they're final.
        isRecording = voiceHelper?.startRecording { words ->
            if (isRecording && words.isNotBlank()) {
                showStatusOverlay("Listening… " + com.turbovoice.app.voice.LiveProtocol.tail(words))
            }
        } ?: false
        if (isRecording) {
            vibrateShort()
            // Paste a single space right away, before the voice service has even been
            // called. On this OEM, empty fields report their hint text
            // ("Type a message…") back as if it were real content, and the
            // isShowingHintText/hintText flags meant to catch that can't be
            // trusted either — so rather than trying to detect the hint,
            // this makes the field genuinely non-empty up front, which
            // makes the hint disappear the normal way. ACTION_PASTE (not
            // ACTION_SET_TEXT) is used so this lands at the cursor without
            // needing to read/reconstruct whatever's already in the field.
            pastedLeadingSpace = insertAtCursor(focused, " ")
            showStatusOverlay("Listening…")
        } else {
            showStatusOverlay("Couldn't start recording", autoHideMs = 1200)
        }
    }

    private fun stopRecordingAndInsert() {
        isRecording = false
        showStatusOverlay("Transcribing…")
        voiceHelper?.stopRecordingAndTranscribe(
            onResult = { text ->
                removeStatusOverlay()
                insertIntoFocusedField(text)
            },
            onError = { msg ->
                Log.w(TAG, "voice error: $msg")
                if (pastedLeadingSpace) removeLeadingSpace()
                pastedLeadingSpace = false
                showStatusOverlay(msg, autoHideMs = 2000)
            }
        )
    }

    /** Walks every current window looking for one with a focused,
     *  editable node — findFocus(FOCUS_INPUT) alone can return
     *  non-editable focused nodes in some apps (e.g. a focused but
     *  read-only list item), so isEditable is checked explicitly too,
     *  and every window (not just the front one) is checked in case the
     *  editable field is in a different window than the topmost one
     *  (a keyboard's own suggestion strip, for instance). */
    private fun findFocusedEditableNode(): AccessibilityNodeInfo? {
        val windowList = windows ?: return null
        for (window in windowList) {
            val root = window.root ?: continue
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focused != null && focused.isEditable) return focused
            focused?.recycle()
        }
        return null
    }

    private fun insertIntoFocusedField(text: String) {
        pastedLeadingSpace = false
        if (text.isBlank()) return
        val node = findFocusedEditableNode()
        if (node == null) {
            Log.w(TAG, "no focused editable field to insert into anymore")
            showStatusOverlay("Lost the text field — nothing inserted", autoHideMs = 2000)
            return
        }
        // Pastes at the cursor — lands right after the lead-in space from
        // startRecording, and (same as that space) doesn't need to read or
        // rebuild whatever text was already in the field.
        val success = insertAtCursor(node, text)
        if (success) vibrateShort()
        Log.i(TAG, "inserted transcribed text into focused field: success=$success")
        node.recycle()
    }

    /** Whether TurboText is the app currently on screen — checked so the
     *  mic button can be left alone for TurboText's own built-in voice
     *  input instead of TurboVoice hijacking it too. */
    private fun isTurboTextForeground(): Boolean {
        val root = rootInActiveWindow ?: return false
        val isTurboText = root.packageName == TURBOTEXT_PACKAGE
        root.recycle()
        return isTurboText
    }

    /** Brief tactile confirmation — there's no touchscreen and, outside of
     *  the small status overlay, otherwise no feedback at all that a press
     *  registered or that text actually landed. */
    private fun vibrateShort() {
        val v = vibrator ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(40)
            }
        } catch (e: Exception) {
            // Not load-bearing for voice input itself.
            Log.w(TAG, "couldn't vibrate", e)
        }
    }

    /** Puts [content] at the current cursor/selection, keeping whatever the user had copied.
     *  Normally pastes it via the clipboard, which is then restored. Android 10+ doesn't let a
     *  background app read the clipboard, so it couldn't be restored: there the field's text is
     *  set directly when it's certain what the field holds, and pasted otherwise. */
    private fun insertAtCursor(node: AccessibilityNodeInfo, content: String): Boolean {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val previousClip = clipboard.primaryClip
        if (previousClip == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            setTextAtCursor(node, content)
        ) return true
        return pasteTextAtCursor(node, content, clipboard, previousClip)
    }

    /** Returns false, changing nothing, when the field's real text isn't certain. */
    private fun setTextAtCursor(node: AccessibilityNodeInfo, content: String): Boolean {
        if (node.isPassword) return false // reports dots, not its text
        val showingHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText
        val edit = FieldEdit.insert(
            node.text?.toString(), showingHint, node.textSelectionStart, node.textSelectionEnd, content,
        ) ?: return false
        return setFieldText(node, edit.text, edit.cursor)
    }

    private fun setFieldText(node: AccessibilityNodeInfo, text: String, cursor: Int): Boolean {
        val textArgs = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, textArgs)) return false
        val selectionArgs = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selectionArgs)
        return true
    }

    private fun pasteTextAtCursor(
        node: AccessibilityNodeInfo,
        content: String,
        clipboard: ClipboardManager,
        previousClip: ClipData?,
    ): Boolean {
        clipboard.setPrimaryClip(ClipData.newPlainText("turbovoice", content))
        val success = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        if (previousClip != null) {
            clipboard.setPrimaryClip(previousClip)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                clipboard.clearPrimaryClip()
            } catch (e: Exception) {
                Log.w(TAG, "couldn't clear the clipboard", e) // some OEM builds refuse
            }
        }
        return success
    }

    /** Cleans up the lead-in space from startRecording when recording ends
     *  without any text to insert (error, no speech, etc) — otherwise a
     *  stray space would be left behind in the field. Reading node.text
     *  here is safe (unlike before pasting the space) since the field is
     *  now genuinely non-empty, not showing a hint. */
    private fun removeLeadingSpace() {
        val node = findFocusedEditableNode() ?: return
        val text = node.text?.toString()
        val cursor = node.textSelectionEnd
        if (text != null && cursor in 1..text.length && text[cursor - 1] == ' ') {
            val newText = text.removeRange(cursor - 1, cursor)
            setFieldText(node, newText, cursor - 1)
        }
        node.recycle()
    }

    /** A small, non-interactive overlay label — not a tap target, this
     *  phone has no touchscreen to tap it with anyway, just a "here's
     *  what's happening" indicator since there's otherwise no feedback
     *  at all that a press registered. FLAG_NOT_TOUCHABLE means it can
     *  never intercept input even if a future device this runs on does
     *  have a touchscreen.
     *
     *  TYPE_ACCESSIBILITY_OVERLAY on API 26+: an AccessibilityService is
     *  allowed to add this window type on its own authority, without the
     *  SYSTEM_ALERT_WINDOW "draw over other apps" permission.
     *
     *  Below API 26, TYPE_ACCESSIBILITY_OVERLAY doesn't exist, so this
     *  falls back to the older TYPE_PHONE, which *does* need
     *  SYSTEM_ALERT_WINDOW. An earlier attempt at that fallback threw
     *  BadTokenException ("permission denied for window type 2002") on a
     *  real device — not because the fallback approach is wrong, but
     *  because it never checked canDrawOverlays() first, so it was firing
     *  before the user had actually granted the permission from
     *  MainActivity's "Open Overlay Permission Settings" button. Checking
     *  first and skipping (rather than crashing/logging noise) when it's
     *  not yet granted avoids repeating that. */
    private fun showStatusOverlay(message: String, autoHideMs: Long? = null) {
        // Live words update many times a second: change the text in place instead of
        // rebuilding the window (only for a message that stays up).
        val current = statusOverlay
        if (autoHideMs == null && !overlayAutoHides && current is TextView) {
            current.text = message
            return
        }
        removeStatusOverlay()
        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else if (OverlayPermission.isGranted(this)) {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        } else {
            Log.i(TAG, "pre-API26 device without overlay permission — skipping status overlay")
            return
        }
        try {
            val tv = TextView(this).apply {
                text = message
                setBackgroundColor(0xCC000000.toInt())
                setTextColor(0xFFFFFFFF.toInt())
                setPadding(28, 14, 28, 14)
                textSize = 14f
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            )
            params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            params.y = 60
            windowManager?.addView(tv, params)
            statusOverlay = tv
            overlayAutoHides = autoHideMs != null
            if (autoHideMs != null) {
                handler.postDelayed({ if (statusOverlay === tv) removeStatusOverlay() }, autoHideMs)
            }
        } catch (e: Exception) {
            // Voice input still works either way — this is purely a
            // "what's happening" indicator, not load-bearing for the
            // actual feature.
            Log.w(TAG, "couldn't show status overlay", e)
        }
    }

    private fun removeStatusOverlay() {
        statusOverlay?.let {
            try {
                windowManager?.removeView(it)
            } catch (e: Exception) {
                // Already removed, or window gone — harmless either way.
            }
        }
        statusOverlay = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not used — everything here is driven by onKeyEvent, but the
        // base class requires this override regardless.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        ManagedConfig.unregister(this, mdmReceiver)
        mdmReceiver = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TurboVoiceService"
        private const val SETUP_OFFER_MS = 5000L
        private const val VOICE_BOUNCE_MS = 250L

        // TurboText's applicationId (see its app/build.gradle) — used to
        // detect when it's the foreground app so this service can leave
        // the mic button alone for TurboText's own built-in voice input.
        private const val TURBOTEXT_PACKAGE = "com.turbotext.app"
    }
}
