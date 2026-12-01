# MHTML Explorer

A lightweight Android app for browsing and extracting resources embedded in saved MHTML (`.mhtml` / `.mht`) web pages.

## Project goals

- Android 8.0 (API 26) and newer.
- English-only app interface.
- Open MHTML files from local storage or other apps.
- Inspect embedded resources, especially images.
- Preview and extract individual resources or all resources.
- Keep the app lightweight and process files locally.

## Build status

This project is currently in the **debug development stage**. Release signing, code shrinking, obfuscation, and resource optimization are intentionally deferred until a later stage.

## Build

Open the project in Android Studio and run the `app` configuration, or build the debug APK with:

```bash
gradle assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
