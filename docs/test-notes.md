# Test notes

Write the date, the phone and the result next to each row.

## Voice typing on DeepInfra, key from a setup code (2026-12-15)

Not tested on a phone yet. Built from TurboType's claude/fireworks-voice branch, where the same
DeepInfra voice service and setup code were confirmed working on 2026-12-15.

| What to try | Expected | Result |
|---|---|---|
| No key set: tap into a text field, press the trigger key | "No setup code. Add it now? OK = yes" and the toast "Voice typing isn't set up yet" | |
| Then press OK within 5 seconds | "Setup code" opens | |
| Back from that screen | Back in the app you were typing in | |
| Then press any other key instead of OK | The offer goes away and the key works as usual | |
| Setup code > Scan QR setup code > Yes, scan it | Asks for the camera once, then the camera opens; OK turns the light on and off | |
| Scan the code from tools/setup-code/setup-code.html | "Save this setup code?" with one dot per character and the length; Show code shows it | |
| Save | "Setup code saved"; the main screen says "Setup code: Set" | |
| Paste setup link (link copied first) | Same confirm box; the clipboard is empty afterwards | |
| Paste something that isn't a link | "That isn't a setup link…" | |
| Hold the trigger key in a text field and speak | Text goes in at the cursor | |
| A wrong or revoked key | "Setup code not accepted" | |
| No signal / Wi-Fi off | "No internet" | |
| Remove setup code | Asks first; then "Setup code: Not set" | |
| Phone without a camera (if any) | No "Scan QR setup code" row | |

## One voice setup for all the Turbo apps, and MDM settings (2026-12-15)

Not tested on a phone yet. Install the newest build of all four apps (TurboType, TurboVoice, TurboText,
TurboTranslate) and open each once.

| What to try | Expected | Result |
|---|---|---|
| Remove the key everywhere, then set it in TurboText only | The other three show "Set" (open their setup screen or main screen) | |
| Dictate in TurboType, TurboVoice and TurboTranslate | Works with no setup in those apps | |
| Remove the key in TurboVoice | The other three show "Not set" | |
| Set a different key in TurboType | The others switch to it (try dictating in each) | |
| Build one app in Android Studio and the others from Releases | They still share | |
| MDM: give TurboText `voice_key` (the key or a setup link), let the phone check in | All four have the key | |
| Change the key on the phone, let the MDM check in again (same value) | The phone's key stays | |
| MDM: change `voice_key` to a new value | All four switch to it | |
| MDM: `voice_server` = `https://api.deepinfra.com/v1/openai`, `speech_model` = `openai/whisper-large-v3-turbo` | Dictation still works | |
| MDM: clear `voice_server` | Back to the built-in service; dictation works | |
| Look through every screen | No "DeepInfra" anywhere on the phone | |

## Trigger key rules, older phones, no backup (2027-01-01)

Not tested on a phone yet. Phones on hand: E4610, E4810, E4811, XP3800, XP3900 (XP3plus).

| What to try | Phones | Expected | Result |
|---|---|---|---|
| Update from 1.0.2, keep the trigger key set before | all | Dictation still works without choosing the key again | |
| Hold the trigger key with the cursor in a text field | all | Records and types, as before | |
| Press it on the home screen and in an app with no text field | all | Does its normal job; no TurboVoice message | |
| Set Camera as the trigger, then press it outside a text field | all | The camera opens | |
| Set Volume Down as the trigger, then press it outside a text field | all | The volume goes down | |
| Set SOS, then PTT; note the name in "Trigger key set: …" | Kyoceras, Sonims | Each records, and the other one doesn't | |
| Hold PTT for 5 seconds while talking | XP3800, XP3900 | One recording, not cut off at the start | |
| Try to set OK, a digit, Menu, a soft key, Call | all | "That key is needed for typing or calls"; the screen stays open | |
| Back on that screen | all | Leaves without changing the key | |
| Copy some text, dictate into an empty message, then paste | E4811, XP3900 | The copied text is still there (an empty field may still lose it) | |
| Copy some text, dictate into the middle of a message, then paste | E4811, XP3900 | The dictated text is at the cursor and the copied text is still there | |
| Dictate into an empty message | E4811, XP3900 | Only what you said: no "Type a message" hint in the text | |
| Open Accessibility Settings, come back without turning it on | all | "Accessibility is still off", with the computer route | |
| The README's accessibility command | E4811 | "✓ Accessibility service enabled" | |
| Scan a QR setup code (older QR library now) | all | Reads it as before | |
| Install and dictate | XP5700, if one turns up | Installs; note any "No internet" on a good connection | |

## Giving up on a weak connection (2027-01-01)

Not tested on a phone yet.

| What to try | Expected | Result |
|---|---|---|
| Dictate one sentence with one bar of signal or less | The text arrives, or "Weak signal. Try again" within about 15 seconds | |
| Dictate for 30 seconds on a good connection | The text arrives as before | |
| After "Weak signal. Try again", dictate again on a good connection | Works; the first clip's text never turns up late | |

## Microphone switch and recording fixes, merged from claude/deepinfra-voice (2027-01-01)

| What to try | Expected | Result |
|---|---|---|
| Microphone: pick Noise filter, then Plain, in the list, dictate with each | Both type what you said | |
| Whistle while holding the key, with and without talking | Whistling is never typed as a word; what you said is | |
| End a sentence right as you let go of the key | The last word is there | |
| Hold the key and say nothing | "Didn't catch that", nothing typed | |

## Status strip (2027-01-01)

| What to try | Phones | Expected | Result |
|---|---|---|---|
| Hold the trigger key, be quiet, then talk | all | A light-gray strip over the whole notification bar; bars lie flat, then move | |
| The same with "Draw over other apps" off | E4610 | The strip shows; if not, turn the permission on and try again | |
| Let go | all | "Typing" with moving dots until the text arrives | |
| Dictate with almost no signal | all | "Weak signal. Try again" in red for 2 seconds | |

## Update notification (2027-01-01)

Needs a published release newer than the installed version.

| What to try | Expected | Result |
|---|---|---|
| Install, open once, then leave the phone a day | "TurboVoice update ready"; the main screen has "Update to v…" at the top | |
| Force the daily job: `adb shell cmd jobscheduler run -f com.turbovoice.app 1` (Android 7+) | The same, at once, if a check was due | |
| Select the notification on Wi-Fi | The download starts by itself, then the Install screen opens | |
| The same on mobile data | Shows the size and waits for Download | |
| Back during the download, then open it again | Starts over and finishes | |
| After updating | The notification and the Update button are gone; trigger key and voice key are kept | |
| First open on Android 13+ | Asks once to allow notifications | |

## Voice for other apps (2027-01-01)

Test with accessibility off. Needs an app with its own voice button that uses Android's SpeechRecognizer.

| What to try | Phones | Expected | Result |
|---|---|---|---|
| Open TurboVoice after installing, and again after a restart | all | Whether "Default speech service" shows ✓ or ✗ | |
| The README's two adb commands | all | ✓ after opening TurboVoice again | |
| Use the other app's voice button, talk, stop | all | The words arrive in that app about 2 seconds after you stop, plus sending | |
| The same with TurboVoice not opened since a restart | XP3900 | Still hears you (not "no match") | |
| Voice button in the texting app (com.dpadsms), which opens the "speak now" strip | all | A gray strip opens and listens at once; the words land in the message. Before this strip existed it said voice is unavailable (log, 2027-01-01) | |
| The same: OK while talking; Back while talking | all | OK finishes at once; Back closes it and types nothing | |
| Say nothing | all | The other app says nothing was heard, after about 7 seconds | |
| Voice for other apps: Off | all | The other app says voice isn't working; hold-to-talk still works | |
| Hold-to-talk with accessibility on | all | Exactly as before | |

## Rearranged main screen (2027-01-01)

| What to try | Phones | Expected | Result |
|---|---|---|---|
| Open TurboVoice on a phone that's set up | all | "Ready. In a text field, hold … and talk." at the top | |
| Open it on a fresh install | all | "Not finished yet:" and what's missing; the Setup buttons at the bottom | |
| Arrow down to the last row and on | all | Every button can be reached and the ✓/✗ list can be read | |
| Trigger key | all | Change and Remove; only Set when there is none | |
| Microphone | all | A list with the current one marked; OK picks and closes it | |
