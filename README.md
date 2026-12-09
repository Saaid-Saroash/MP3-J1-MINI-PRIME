# MP3 Player — Galaxy J1 Mini Prime

A compact offline Android music player designed for older, low-memory phones such as the Samsung Galaxy J1 Mini Prime.

## Device compatibility

- **Minimum Android:** Android 6.0 Marshmallow (API 23)
- **Minimum SDK:** 23
- **Target SDK:** 28
- **Screen:** designed for small 480 × 800 class screens
- **Dependencies:** Android framework only; no third-party libraries
- **Implementation:** native Java, MediaStore, and MediaPlayer

The Galaxy J1 Mini Prime (SM-J106 family) was released with Android 6.0.1 in many markets. Check the exact model and **Settings → About phone → Android version** before installing. This app requires Android 6.0 or later; it will not install on an Android 5.1 device.

## Features

- Lists music indexed by Android on internal storage and microSD.
- Shows track title, artist, and duration.
- Play, pause, previous, next, and seek controls.
- Requests storage permission using Android's runtime permission flow.
- Works offline; no account or internet connection is required.

## Build APK

The GitHub Actions workflow builds a debug APK on every push to `main` and on manual workflow dispatch.

1. Open the repository's **Actions** tab.
2. Select **Build Android APK**.
3. Open the successful workflow run.
4. Download the artifact named `MP3-J1-MINI-PRIME-Android6-APK`.
5. Extract `app-debug.apk` and copy it to the phone.

For a local build, use JDK 17, Gradle 8.7, and Android SDK platform 35 / build-tools 35.0.0:

```bash
gradle --no-daemon assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Install and use

1. Copy `app-debug.apk` to the phone.
2. Open it from the phone's file manager. Allow installation from that source if Android asks.
3. Open **MP3 Player** and grant storage permission.
4. Place MP3 files in the phone's `Music` folder (internal storage or microSD). Android may take a short time to index newly copied files.

## Notes

- This first version keeps playback in the Activity. It does not provide a persistent background playback service or notification controls; the operating system may stop playback if it kills the app process.
- The debug APK is signed with Android's standard debug key for testing and sideloading. A production release should be signed with a private release key.
