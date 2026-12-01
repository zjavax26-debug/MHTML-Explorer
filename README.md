# MHTML Explorer

A lightweight Android app for browsing and extracting resources embedded in saved MHTML (`.mhtml` / `.mht`) web pages.

## Features

- Android 8.0 (API 26) and newer.
- English-only app interface.
- Open MHTML files from local storage or other apps.
- Preview the saved web page and its embedded images.
- Browse all embedded MIME resources.
- Save one resource or export all resources to a selected folder.
- Process files locally without an Internet connection.

## Build a Debug APK

Open the project in Android Studio and run the `app` configuration, or build the debug APK with:

```bash
gradle assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions also builds a Debug APK automatically when changes are pushed to `main`. The artifact is named `MHTML-Explorer-debug`.

## Release optimization

Release builds use R8 for code shrinking, optimization, and name obfuscation, plus Android resource shrinking. The optimized resource-shrinking pipeline is enabled for Android Gradle Plugin 8.13. Debug builds remain unminified for easier testing.

The generated icon is included as an Android adaptive launcher icon. The app's source repository remains public; the signing key must never be committed to it.

## Configure release signing

Before publishing the first signed Release APK, add these four secrets under **GitHub repository → Settings → Secrets and variables → Actions**:

- `ANDROID_KEYSTORE_BASE64`: the Base64-encoded release keystore file.
- `ANDROID_KEYSTORE_PASSWORD`: the keystore password.
- `ANDROID_KEY_ALIAS`: the key alias inside the keystore.
- `ANDROID_KEY_PASSWORD`: the key password.

Create a permanent upload/release keystore locally. For example, with JDK 17 or newer:

```bash
keytool -genkeypair -v -keystore mhtml-explorer-release.jks -alias mhtml-explorer -keyalg RSA -keysize 2048 -validity 10000
```

When prompted, create and securely store the passwords. Do not upload the `.jks` file or its Base64 text to this public repository.

On Linux, encode the keystore without line breaks:

```bash
base64 -w 0 mhtml-explorer-release.jks
```

On macOS:

```bash
base64 mhtml-explorer-release.jks | tr -d '\n'
```

On Windows PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("mhtml-explorer-release.jks"))
```

Copy the encoded output into the `ANDROID_KEYSTORE_BASE64` secret and add the three password/alias values as their corresponding secrets. Keep a secure offline backup of the keystore and passwords. Losing the signing key can prevent future updates from using the same app signing identity.

## Publish a Release

After configuring all four secrets, publish a version tag such as `v1.0.0` or run **Actions → Build and Publish Signed Release → Run workflow** and supply the tag.

The workflow builds a minified, resource-shrunk, signed APK and attaches it to a GitHub Release. Releases are available from the repository's **Releases** page.
