This app provides a Speech-to-text feature for non-touch flip phones. (See [Phones](#phones) for which models work.) Once installed properly: with the cursor in a text field, you can simply hold a button of your choice while talking, then when you let go, it transcribes it, then types it in.

**Download:** [latest release](https://github.com/SimFone/TurboVoice/releases/latest). New to this? The [phone owner's guide](https://github.com/SimFone/Flip-DumbPhoneGuide/blob/main/owners/README.md) explains installing apps, permissions and using a computer.

The trigger key only records while the cursor is in a text field. Everywhere else it does its normal job, so you can pick the Camera key or Volume Down and still use it as usual. Keys needed for typing and calls (OK, the arrows, digits, `*`, `#`, Back/Clear, Menu, the soft keys, Call and End) can't be chosen.

Instructions for installing on Kyocera E4610 (for other models, check [Phones](#phones) first):
1.	Install TurboVoice by sideloading the APK or install directly from Android studio.
2.	It should open right away with a page of setting’s to set.
3.	Click on the “accessibility” button, scroll to “TurboVoice”, select, hit down key, then hit up key, then hit OK. Scroll down and click on the OK button.
4.	Back out to the main menu again, click on “overlay settings” scroll down and click on “Special access”, select “draw over other apps”, select “turbovoice” click up, then click back down, to select “permit drawing”, ensure that it now says “ON”.
5.	Grant microphone permission.
6.	Set the trigger key. Press the button that you want to push to start the transcribing, it will automatically remember the key, and return to the Main menu.
7.	Set the voice typing key (see below). Click on “Voice typing key”, then “Scan QR setup code” or “Paste setup link”. Check the number of characters, then click on “Save”.

 	This app is using DeepInfra’s Whisper Speech-to-text service (whisper-large-v3-turbo). One key works for TurboType, TurboVoice, TurboText and TurboTranslate, and one setup code (QR code or link) sets up all four apps.

## Phones

TurboVoice needs Android 5.1 or newer. "Used" means TurboVoice has run on that model. This version's checks are in [docs/test-notes.md](docs/test-notes.md). Each model name links to what we know about the phone.

| Phone | Android | Status | Suggested trigger key | What's different |
|---|---|---|---|---|
| [Kyocera E4610](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/kyocera-e4610.md) | 7 | Used | Mic | Steps above. Overlay permission may be needed for the "Listening" strip |
| [Kyocera E4810](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/kyocera-e4810.md) | 9 | Used | Mic | Steps above; skip step 4 |
| [Kyocera E4811](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/kyocera-e4811.md) | 10 | Being tested | Mic | Accessibility can't be turned on in Settings: [use a computer](#turn-on-accessibility-from-a-computer) |
| [Sonim XP3 (XP3800)](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/sonim-xp3800.md) | 8.1 | Being tested | PTT | No Mic key |
| [Sonim XP3plus (XP3900)](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/sonim-xp3plus.md) | 11 | Being tested | PTT | |
| [Sonim XP5plus](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/sonim-xp5plus.md) | 11 | Untested | PTT, if it has one | |
| [Sonim XP3plus 5G](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/sonim-xp3plus-5g.md) | 14 | Untested | PTT, if it has one | [Restricted settings](#android-13-and-newer) |
| [Sonim XP5plus 5G](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/sonim-xp5plus-5g.md) | 15 | Untested | PTT, if it has one | [Restricted settings](#android-13-and-newer) |
| [TIQ M5](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/tiq-m5.md) | 13 (some 12) | Untested | Volume Down | No Mic or PTT key. [Restricted settings](#android-13-and-newer) |
| [Sonim XP5700](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/sonim-xp5700.md) | 5.1 | Untested | PTT, if it has one | Secure connections may fail on Android this old |
| [LG Exalt LTE (VN220)](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/lg-exalt.md) | 6 (or 5) | ⚠ Probably won't install | | See below |
| [LG Classic Flip](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/lg-classic.md) | unknown | ⚠ Probably won't install | | See below |
| [Kyocera Cadence (S2720)](https://github.com/SimFone/agents-guide/blob/main/docs/profiles/kyocera-s2720.md) | unknown | ⚠ Probably won't install | | See below |

⚠ The LG Exalt, LG Classic and Kyocera S2720 reportedly only install apps whose package name starts with certain prefixes, such as `com.android.cts`. TurboVoice's is `com.turbovoice.app`, so they should refuse it. This comes from forum posts and hasn't been tried.

The "Draw over other apps" permission (step 4) only matters on Android 7 and 6, where the "Listening" strip over the notification bar may need it. Android 8 and newer don't need it, and Android 5 grants it at install.

### Android 13 and newer

The accessibility switch may be greyed out for apps you installed yourself. Go to **Settings > Apps > TurboVoice**, open the menu (the Menu key or ⋮), choose **Allow restricted settings**, then turn on accessibility. Or from a computer:
```bash
adb shell appops set com.turbovoice.app ACCESS_RESTRICTED_SETTINGS allow
```

### Set up from a computer

These do the same as the steps on the phone. [Connecting a phone to adb](https://github.com/SimFone/Flip-DumbPhoneGuide/blob/main/owners/computer-setup.md) explains how to start.

Microphone:
```bash
adb shell pm grant com.turbovoice.app android.permission.RECORD_AUDIO
```
Camera, for scanning a setup code:
```bash
adb shell pm grant com.turbovoice.app android.permission.CAMERA
```
Draw over other apps (Android 6 and 7 only):
```bash
adb shell appops set com.turbovoice.app SYSTEM_ALERT_WINDOW allow
```
Install unknown apps, for in-app updates (Android 8 and newer):
```bash
adb shell appops set com.turbovoice.app REQUEST_INSTALL_PACKAGES allow
```

### Turn on accessibility from a computer

On the Kyocera E4811 this is the only way that works. It adds TurboVoice without turning off other apps' services. Paste it as one line.

Windows:
```bat
adb shell "S=com.turbovoice.app/com.turbovoice.app.TurboVoiceAccessibilityService; C=$(settings get secure enabled_accessibility_services); case $C in *$S*) N=$C;; null|'') N=$S;; *) N=$C:$S;; esac; settings put secure enabled_accessibility_services $N; settings put secure accessibility_enabled 1"
```
Mac or Linux:
```bash
adb shell 'S=com.turbovoice.app/com.turbovoice.app.TurboVoiceAccessibilityService; C=$(settings get secure enabled_accessibility_services); case $C in *$S*) N=$C;; null|"") N=$S;; *) N=$C:$S;; esac; settings put secure enabled_accessibility_services $N; settings put secure accessibility_enabled 1'
```
Open TurboVoice afterwards: it should say "✓ Accessibility service enabled". Force-stopping the app turns the service off again. If the trigger key stops working after an update, turn the service off and on once.

## Voice key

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
- **Whisper**, the default (whisper-large-v3-turbo). It is sent the recording, the phone's
  language and nothing else: no example sentence, so it writes down what you said instead of
  tidying it into full sentences. A clip with no speech in it isn't sent at all ("Didn't catch
  that"), and any part of the answer that Whisper itself marks as "probably not speech" is left
  out, so it doesn't type phrases you never said. Real short replies such as "Thank you." are
  typed. Only the silence before you start speaking is cut, and recording goes on a quarter second after you let go, so the end is never cut off.
- **Live (test)**: your voice streams to DeepInfra's live speech model while you hold the key,
  the words so far show in the strip over the notification bar, and the text is pasted when you let go.
  English only; if it fails, the recording goes to Whisper.

**Weak connection.** If the text hasn't arrived about 15 seconds after you let go (a little longer for long recordings), it stops waiting and says "Weak signal. Try again".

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

The old Groq key file (Internal storage/Turbo Key/groq_api_key.txt) and the TURBOVOICE_SETUP: texts no longer do anything. The file can be deleted.

## Voice for other apps

TurboVoice is also a speech-to-text service that other apps can use. An app with its own voice button can listen through TurboVoice and get the words back. This doesn't need accessibility or a trigger key, only the microphone permission and a voice key. Hold-to-talk works the same as always, whether or not you use this.

- It works only in apps that have a voice button of their own. Some apps listen inside their own screen. Others open TurboVoice's "speak now" strip at the top of the screen: talk, and it finishes by itself, or press OK when done. Back cancels.
- Any app that is allowed to use the microphone can use it, and it uses your voice key's credit. **Voice for other apps** on the main screen turns it off.
- The recording ends by itself about 2 seconds after you stop talking, or after a minute at most.

Apps that open the "speak now" strip need no more setup. If more than one app on the phone offers one, Android asks which to use. Apps that listen inside their own screen use the phone's default speech service. If the phone has none, Android picks one by itself. If the main screen shows "✗ Default speech service", it can be set from a computer. First see what it is now, in case you want to put it back:
```bash
adb shell settings get secure voice_recognition_service
```
Then:
```bash
adb shell settings put secure voice_recognition_service com.turbovoice.app/com.turbovoice.app.SpeechService
```

## In-app updates

TurboVoice updates itself from this repo's GitHub Releases, the same way FlipLaunch does. It checks about once a week by itself. When there is a newer version, a notification says "TurboVoice update ready", and comes back once a week until you update. Select it, or the **Update** button at the top of the main screen. On Wi-Fi the download starts right away; on mobile data it shows the size and asks first. Then choose Install. The "Check for Updates" button at the bottom of the main screen checks right away. The first time you install an update, Android asks you to allow "Install unknown apps" for TurboVoice.

## Publishing a release

Versions up to 1.0.2 look for updates at the old address, `Ben-Showalter/TurboVoice`, and rely on GitHub redirecting it here. Never create a new repo with that name, or those phones stop getting updates.

Installed copies read `https://api.github.com/repos/SimFone/TurboVoice/releases/latest` (see `UpdateChecker.kt`). Releases are published by hand: no CI is involved, and the signing key never leaves your machine.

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
3. On GitHub, go to **Releases -> Draft a new release**. Create the tag `v<versionName>` (e.g. `v1.1`), attach `app-release.apk`, and click **Publish release**. Don't mark it as a draft or pre-release, because `releases/latest` skips those. The app compares that tag with its own `versionName`, so if the two don't match, phones keep being told about an update they already have.

The repo has to stay public: the app reads releases without logging in.

## For developers

- [Flip-DumbPhoneGuide](https://github.com/SimFone/Flip-DumbPhoneGuide/blob/main/AGENTS.md): how apps should behave on these phones. TurboVoice follows it where the two guides disagree, such as on soft keys.
- [agents-guide](https://github.com/SimFone/agents-guide/blob/main/AGENTS.md): what each phone is ([profiles](https://github.com/SimFone/agents-guide/tree/main/docs/profiles)), plus security, testing and performance rules.
- [CONTEXT.md](CONTEXT.md): the words this project uses.
