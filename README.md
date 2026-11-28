# TurboVoice

This app provides a Speech-to-text feature for non-touch flip phones. (Kyocera and Sonim phones have been tested, but not all models are guaranteed to work.) Once installed properly: with the cursor in a text field, you can simply hold a button of your choice while talking, then when you let go, it transcribes it, then types it in.

- Package name: `com.turbovoice.app`
- Repo and releases: https://github.com/Ben-Showalter/TurboVoice

## Installing (Kyocera E4610 steps)

1. Install TurboVoice by sideloading the APK, or install directly from Android Studio.
2. It should open right away with a page of settings to set. Each line at the top shows ✓ or ✗ for one setting.
3. Select **Open Accessibility Settings**, scroll to "TurboVoice", select, hit down key, then hit up key, then hit OK. Scroll down and click on the OK button.
4. Back out to TurboVoice again, select **Open Overlay Permission Settings**, scroll down and click on "Special access", select "Draw over other apps", select "TurboVoice", click up, then click back down to select "Permit drawing", and ensure that it now says "ON". (Optional: this only shows the "Listening…" indicator.)
5. Select **Grant Microphone Permission** and **Grant Storage Access**, and allow each.
6. Optional: select **Grant SMS Permission (optional)** and **Set Trusted Provisioning Number** if you want to be able to set the API key remotely. (See "Groq API key" below.)
7. Select **Set Trigger Key**, then press the button that you want to hold to start transcribing. It will automatically remember the key and return to the main screen. (**Clear Trigger Key** turns voice input off.)

**Android 10 phones (Kyocera E4811):** TurboVoice can't read the API key file on Android 10, even with storage granted, until legacy storage is turned on over adb. Run the commands in "Setup over adb" below. The `LEGACY_STORAGE` and `force-stop` lines are the ones that matter. Run them again if the "Groq API key set" line goes back to ✗ after a reboot.

## Groq API key

This app uses Groq's Whisper Speech-to-text API. You will need a Groq API key (free at https://console.groq.com/keys). There are two ways to put the key into the app:

1. Paste the key into the text file `Internal storage/Turbo Key/groq_api_key.txt`. The folder name has a space and a capital K. TurboVoice creates the folder and an empty file once storage access is granted. You may need to restart the phone for it to show up on a computer. Save the file as plain text with only the key in it. Windows Notepad's "UTF-8 with BOM" adds an invisible character at the start that breaks the key.
2. Set the key remotely by text message, sent from the phone number you entered with **Set Trusted Provisioning Number** (step 6 above). Encode the API key in Base64 (for example at base64encode.org), then put this prefix in front of it: `TURBOVOICE_SETUP:<your encoded API key>`. Send that text to the phone you are setting up. TurboVoice reads it, saves the key to the file above, and Speech-to-text should start working. This also needs storage access.

## Setup over adb

Every permission can also be set from a computer. Run these one line at a time from the computer's terminal, not inside `adb shell`. More commands and troubleshooting are in the [Flip-DumbPhoneGuide adb list](https://github.com/Ben-Showalter/Flip-DumbPhoneGuide/blob/main/docs/adb.md).

```
adb shell pm grant com.turbovoice.app android.permission.RECORD_AUDIO
adb shell pm grant com.turbovoice.app android.permission.RECEIVE_SMS
adb shell pm grant com.turbovoice.app android.permission.READ_EXTERNAL_STORAGE
adb shell pm grant com.turbovoice.app android.permission.WRITE_EXTERNAL_STORAGE
adb shell appops set --uid com.turbovoice.app LEGACY_STORAGE allow
adb shell appops set --uid com.turbovoice.app MANAGE_EXTERNAL_STORAGE allow
adb shell am force-stop com.turbovoice.app
adb shell appops set com.turbovoice.app SYSTEM_ALERT_WINDOW allow
adb shell appops set com.turbovoice.app REQUEST_INSTALL_PACKAGES allow
adb shell dumpsys deviceidle whitelist +com.turbovoice.app
adb shell "S=com.turbovoice.app/com.turbovoice.app.TurboVoiceAccessibilityService; C=$(settings get secure enabled_accessibility_services); case $C in *$S*) N=$C;; null|'') N=$S;; *) N=$C:$S;; esac; settings put secure enabled_accessibility_services $N; settings put secure accessibility_enabled 1"
```

- **"Unknown operation string" or "Unknown permission" errors:** a line that doesn't apply to the phone's Android version prints one of these. That's harmless. `MANAGE_EXTERNAL_STORAGE` is Android 11+ only, and the two storage grants are Android 10 and older.
- **Order:** keep the `force-stop` line before the accessibility line. Force-stop applies the storage change, but it also turns the accessibility service off.
- **Accessibility line:** the last line adds TurboVoice to the accessibility services that are already on, without turning the others off. It's written for Windows. On Mac/Linux, use single quotes instead of the double quotes.

For a website installer that runs commands on the phone, the same setup in installer format:

```
# TurboVoice setup, run top to bottom after installing.

# Microphone, SMS key setup, and reading the API key file
grant {package} android.permission.RECORD_AUDIO android.permission.RECEIVE_SMS android.permission.READ_EXTERNAL_STORAGE android.permission.WRITE_EXTERNAL_STORAGE

# Lets the app read Internal storage/Turbo Key on Android 10; force-stop applies it
sdk 29+: appops set --uid {package} LEGACY_STORAGE allow
# API key folder on Android 11 and newer
sdk 30+: appops set --uid {package} MANAGE_EXTERNAL_STORAGE allow
am force-stop {package}

# "Listening…" bubble, in-app updates, and staying awake in the background
appops set {package} SYSTEM_ALERT_WINDOW allow
sdk 26+: appops set {package} REQUEST_INSTALL_PACKAGES allow
dumpsys deviceidle whitelist +{package}

# Hold-to-talk key in any app - after the force-stop, which turns it off
sdk 33+: appops set {package} ACCESS_RESTRICTED_SETTINGS allow
enable-accessibility {package}/.TurboVoiceAccessibilityService
```

## In-app updates

TurboVoice updates itself from this repo's GitHub Releases, the same way FlipLaunch does. Each time you open the TurboVoice app, it checks about once a week and asks whether to install a newer version. The **Check for Updates** button at the bottom of the main screen checks right away. Wi-Fi is preferred for the download. The first time you install an update, Android asks you to allow "Install unknown apps" for TurboVoice.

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

**Back up the `.jks` file and its passwords.** Android installs an update only if it's signed with the same key as the installed app. If you lose the key, every user has to uninstall and reinstall. For the same reason, a phone running a debug build (such as an install straight from Android Studio, or the original `TurboVoice.apk`) has to uninstall it once and install a release APK before in-app updates work on it. Uninstalling clears TurboVoice's settings (trigger key, trusted number), but the API key file in Internal storage stays.

### Each release

1. In `app/build.gradle`, raise `versionCode` by 1 and set `versionName`, e.g. `"1.1"`. Then commit.
2. Build the signed APK. In Android Studio, switch the build variant to `release` and use **Build -> Build APK(s)**. From a terminal, run:
   ```bash
   gradle :app:assembleRelease
   # -> app/build/outputs/apk/release/app-release.apk
   ```
3. On GitHub, go to **Releases -> Draft a new release**. Create the tag `v<versionName>` (e.g. `v1.1`), attach `app-release.apk`, and click **Publish release**. Don't mark it as a draft or pre-release, because `releases/latest` skips those. The app compares that tag with its own `versionName`.

The repo has to stay public: the app reads releases without logging in.
