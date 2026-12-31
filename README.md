This app provides a Speech-to-text feature for non-touch flip phones. (Kyocera and Sonim phones have been tested, but not all models are guaranteed to work.) Once installed properly: with the cursor in a text field, you can simply hold a button of your choice while talking, then when you let go, it transcribes it, then types it in.
Instructions for installing on Kyocera E4610:
1.	Install TurboVoice by sideloading the APK or install directly from Android studio.
2.	It should open right away with a page of setting’s to set.
3.	Click on the “accessibility” button, scroll to “TurboVoice”, select, hit down key, then hit up key, then hit OK. Scroll down and click on the OK button.
4.	Back out to the main menu again, click on “overlay settings” scroll down and click on “Special access”, select “draw over other apps”, select “turbovoice” click up, then click back down, to select “permit drawing”, ensure that it now says “ON”.
5.	Grant microphone permission.
6.	Set the trigger key. Press the button that you want to push to start the transcribing, it will automatically remember the key, and return to the Main menu.
7.	Set the voice typing key (see below). Click on “Voice typing key”, then “Scan QR setup code” or “Paste setup link”. Check the number of characters, then click on “Save”.

 	This app is using DeepInfra’s Whisper Speech-to-text service (whisper-large-v3-turbo). One key works for TurboType, TurboVoice, TurboText and TurboTranslate, and one setup code (QR code or link) sets up all four apps.

How to get a DeepInfra key:
1.	Sign up at deepinfra.com.
2.	Add a card under Billing. It is pay-as-you-go, there is no lasting free tier, and it costs about a tenth of a cent per minute of speech.
3.	Under API Keys, make a Scoped key with the “inference” scope.

How to make the setup code: on a computer, open tools/setup-code/setup-code.html from this repo (it works offline and sends nothing anywhere). Paste the key into “Voice API key”. It shows a QR code and a setup link.

How to put it on the phone, from the TurboVoice main screen, click on “Voice typing key”:
1.	“Scan QR setup code”: answer “Yes, scan it”, allow the camera, and point it at the QR code. OK turns the light on and off.
2.	Or “Paste setup link”: copy the link on the phone first (for example from a text), then click on it. TurboVoice clears the clipboard after reading it.
If you press your trigger key in a text field before a key is set, it says “No voice key. Set it up now? OK = yes”. Press OK within 5 seconds to go straight to the setup screen.

Warning: the setup link and QR code only scramble the key so it doesn’t show as plain text. It is NOT encryption. Anyone with the link can get the key back, so treat the link and QR code like the key itself.

**Voice engine** (button on the main screen):
- **Live (Whisper backup)**, the default. While you hold the trigger key, your voice streams to
  DeepInfra's live speech model (NVIDIA streaming speech recognition). The words so far show at
  the top of the screen, and the text is pasted when you let go. It types the words you say,
  without rewriting them into full sentences, and types nothing when you said nothing. It is
  English-only: on a phone set to another language, and when your admin set another voice
  server, Whisper is used. If the live model can't be reached or fails, the same recording goes
  to Whisper, so voice typing still works.
- **Whisper only**: every clip goes to Whisper (whisper-large-v3-turbo), as before. Short guesses
  Whisper makes on silence ("Thanks for watching!", "I'm a kid.") are thrown away and show
  "Didn't catch that"; real short replies such as "Thank you." are typed. Only the silence at
  the start and end of a clip is cut.

**Microphone** (button on the main screen): **Noise filter** (the default) records through the
phone's call path, which filters background noise; **Plain** uses the ordinary microphone. Try
Plain if words get cut off or sound muffled.

**Privacy.** What leaves the phone when you use voice typing: the recording of what you said,
from pressing the trigger key to letting go, and (Whisper) the phone's language. Nothing else.
With the live engine the sound is streamed while you hold the key; with Whisper it is sent when
you let go. Both go over an encrypted connection to DeepInfra, or to your admin's server if one
is set. DeepInfra says it keeps what you send in memory only while turning it into text, deletes
it right after, and doesn't use it to train models
([DeepInfra data privacy](https://docs.deepinfra.com/account/data-privacy)); that is DeepInfra's
own statement. TurboVoice keeps nothing: the recording is deleted from the phone once the text
comes back, and the text itself is never logged.

**One key for all the Turbo apps.** Set the voice key in any one of TurboType, TurboVoice, TurboText and TurboTranslate, and the others copy it: right away if they're running, otherwise the next time they're opened. Remove it in one, and it's removed in all. The newest change always wins.

Note: so the apps can share without being signed alike, any app on the phone can ask a Turbo app for the voice key. Only install apps you trust.

**Setting it from an MDM (such as Headwind).** Add these as application settings for any one Turbo app (for example `com.turbotext.app`); the others copy them. All are text. Leave out the ones you don't need.

| Setting | What it does |
|---|---|
| `voice_key` | The voice key, or a setup link (`turbotype:add?…`) |
| `voice_server` | The voice service's address, for any service with an OpenAI-style API, e.g. `https://api.deepinfra.com/v1/openai`. Leave it out to use the built-in service |
| `speech_model` | Speech-to-text model, e.g. `openai/whisper-large-v3-turbo` |
| `translate_model` | Translation model (TurboText and TurboTranslate) |
| `photo_model` | Photo-reading model (TurboTranslate) |

In Headwind's web panel: Configurations, your configuration, Application settings, then add each one with the app, the name and the value (the menu names may differ in your version). The phone gets them at its next check-in. Headwind has to be the phone's device owner, as in its normal setup.

The MDM is just another way in: its values count when they change. A key changed on the phone afterwards stays until the MDM's value changes again.

The camera permission can also be given with ADB:
```bash
adb shell pm grant com.turbovoice.app android.permission.CAMERA
```

The old Groq key file (Internal storage/Turbo Key/groq_api_key.txt) and the TURBOVOICE_SETUP: texts no longer do anything. The file can be deleted.

## In-app updates

TurboVoice updates itself from this repo's GitHub Releases, the same way FlipLaunch does. Each time you open the TurboVoice app, it checks about once a week and asks whether to install a newer version. The "Check for Updates" button at the bottom of the main screen checks right away. Wi-Fi is preferred for the download. The first time you install an update, Android asks you to allow "Install unknown apps" for TurboVoice.

## Publishing a release

Installed copies read `https://api.github.com/repos/Ben-Showalter/TurboVoice/releases/latest` (see `UpdateChecker.kt`). Releases are published by hand: no CI is involved, and the signing key never leaves your machine.

### One-time: create the release signing key

```bash
keytool -genkeypair -v -keystore ~/turbovoice-release.jks \
  -keyalg RSA -keysize 2048 -validity 10000 -alias turbovoice
```

Then create `keystore.properties` at the repo root. It's gitignored, so never commit it:

```properties
storeFile=/absolute/path/to/turbovoice-release.jks
storePassword=...
keyAlias=turbovoice
keyPassword=...
```

**Back up the `.jks` file and its passwords.** Android installs an update only if it's signed with the same key as the installed app. If you lose the key, every user has to uninstall and reinstall. For the same reason, a phone running a debug build (such as an install straight from Android Studio, or the original `TurboVoice.apk`) has to uninstall it once and install a release APK before in-app updates work on it. Uninstalling clears TurboVoice's settings (trigger key and voice typing key), so the setup code has to be used again.

### Each release

1. In `app/build.gradle`, raise `versionCode` by 1 and set `versionName`, e.g. `"1.1"`. Then commit.
2. Build the signed APK. In Android Studio, switch the build variant to `release` and use **Build -> Build APK(s)**. From a terminal, run:
   ```bash
   gradle :app:assembleRelease
   # -> app/build/outputs/apk/release/app-release.apk
   ```
3. On GitHub, go to **Releases -> Draft a new release**. Create the tag `v<versionName>` (e.g. `v1.1`), attach `app-release.apk`, and click **Publish release**. Don't mark it as a draft or pre-release, because `releases/latest` skips those. The app compares that tag with its own `versionName`.

The repo has to stay public: the app reads releases without logging in.
