# TurboVoice

Voice typing for keypad phones: hold a key, talk, and the words go into the text field in use.

## Language

**Trigger key**:
The phone button the user chose to hold while talking. It is only the trigger key while a text field is in focus.
_Avoid_: Shortcut key, mic button, hotkey

**Voice key**:
The secret code that lets the app use the voice service. Shared by all the Turbo apps.
_Avoid_: API key, trigger key, password

**Setup code**:
A QR code or link that carries the voice key to a phone. On the phone's screens this is the only name used, for the voice key too.
_Avoid_: Activation code

**Setup link**:
A setup code in the form of text to paste.

**Phone profile**:
The facts known about one phone model, kept in the agents-guide repo.
_Avoid_: Device profile, spec sheet

**Flagged phone**:
A phone with a profile that TurboVoice isn't expected to install on.
_Avoid_: Unsupported phone

**Hold-to-talk**:
Dictating by holding the trigger key in any app. Needs accessibility.
_Avoid_: Push-to-talk, PTT (that's a key)

**Voice for other apps**:
TurboVoice acting as the phone's speech service, so an app's own voice button uses it. Doesn't need accessibility.
_Avoid_: Recognizer, voice input

**Status strip**:
The light-gray bar over the notification bar that says what voice typing is doing.
_Avoid_: Overlay, bubble, indicator
