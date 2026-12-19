# Yokai TV Link & Low-RAM TV Player — Integration Guide (`saimon-9898/yokai`)

This package adds **both Phone and Low-RAM Android TV support** to your real `saimon-9898/yokai` repository:

- **Account Login / Sign-up** (local salted SHA-256 via `SharedPreferences`, zero Firebase & zero Room schema migrations)
- **Hassle-free Link from Smartphone** (TV auto-starts pairing server and displays a big QR code + huge 6-digit code + Wi-Fi IP; Phone scans QR or taps discovered TV on Wi-Fi)
- **Full Account Sync** (reuses Yokai's existing `BackupRepository` with `ExportFormat.KOTOTORO` and `RestoreMode.MERGE`)
- **UPnP / DLNA Local Streaming Server** (HTTP/1.1 `206 Partial Content` range streaming, `64 KB` buffer on low-RAM TVs / `128 KB` on phones, SSDP multicast discovery, SOAP ContentDirectory `Browse`)
- **Dedicated Low-RAM TV Home (`TvLinkHomeActivity`)** — flat dark high-contrast D-pad UI, zero blur/animations, huge focus rings, instant access to Phone videos & downloads
- **Low-RAM TV Video Player (`TvVideoPlayerActivity`)**:
  - **10s, 15s, 30s backward & forward seek** buttons on the D-pad OSD
  - Hardware remote keys (`Left`/`Right` seek by default step, `Center`/`OK` play/pause, `MEDIA_REWIND`, `MEDIA_FAST_FORWARD`, `MEDIA_PLAY_PAUSE`, `MEDIA_NEXT`/`PREV`, `Back` hides OSD first)
  - Configurable D-pad quick step (**10s / 15s / 30s**) saved automatically
  - **Playback speed** (`0.75x`, `1.0x`, `1.25x`, `1.5x`, `2.0x`)
  - **Aspect ratio** (`Fit`, `Zoom`, `Stretch`)
  - **Auto-resume** from last watched position + **auto-next episode** from phone playlist
  - **1 GB RAM ExoPlayer tuning** (`12 MB` buffer cap, `0 ms` back buffer, decoder fallback enabled)
  - **4-second auto-hiding overlay** + `FLAG_KEEP_SCREEN_ON`

---

## 1. Copy the Package into Your Full GitHub Repo
Copy:
- `yokai_tvlink_patch/app/src/main/kotlin/org/skepsun/kototoro/tvlink/` → `app/src/main/kotlin/org/skepsun/kototoro/tvlink/`
- `yokai_tvlink_patch/.github/workflows/build-phone-and-tv.yml` → `.github/workflows/build-phone-and-tv.yml`

*(Do NOT overwrite your repo's root Gradle files, `settings.gradle`, or `app/build.gradle` with the truncated AI Studio workspace.)*

---

## 2. Add CameraX Unconditionally in `app/build.gradle`
`build-phone-and-tv.yml` builds **both** the **Phone (`arm64-v8a`)** and **older 32-bit TV (`armeabi-v7a`)** APKs. Add CameraX unconditionally inside `dependencies { ... }` in `app/build.gradle` so the QR scanner compiles on every build variant (even without `-PkototoroLanPairingExperimental=true`):

```groovy
implementation libs.camerax.camera2
implementation libs.camerax.lifecycle
implementation libs.camerax.view
```

---

## 3. Update `app/src/main/AndroidManifest.xml`
Add camera permission near the other `<uses-permission>` tags:
```xml
<uses-permission android:name="android.permission.CAMERA" />
<uses-feature android:name="android.hardware.camera.any" android:required="false" />
```

Register all 4 components inside `<application>`:
```xml
<!-- Account & TV Link screen (Phone + TV setup) -->
<activity
    android:name="org.skepsun.kototoro.tvlink.TvLinkActivity"
    android:exported="true"
    android:launchMode="singleTop"
    android:label="Account &amp; TV Link">
    <intent-filter>
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <category android:name="android.intent.category.BROWSABLE" />
        <data android:scheme="yokai" android:host="pair" />
    </intent-filter>
</activity>

<!-- Dedicated Low-RAM D-pad TV Home (shows on Android TV launcher) -->
<activity
    android:name="org.skepsun.kototoro.tvlink.TvLinkHomeActivity"
    android:exported="true"
    android:configChanges="orientation|screenSize|keyboardHidden|uiMode"
    android:label="Yokai TV">
    <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LEANBACK_LAUNCHER" />
    </intent-filter>
</activity>

<!-- Lightweight TV Video Player (10/15/30s seek + remote control) -->
<activity
    android:name="org.skepsun.kototoro.tvlink.TvVideoPlayerActivity"
    android:exported="false"
    android:configChanges="orientation|screenSize|keyboardHidden|smallestScreenSize|screenLayout|uiMode"
    android:screenOrientation="sensorLandscape"
    android:label="Yokai TV Player" />

<!-- Foreground UPnP/DLNA streaming & pairing server -->
<service
    android:name="org.skepsun.kototoro.tvlink.TvLinkUpnpService"
    android:exported="false"
    android:foregroundServiceType="mediaPlayback|dataSync"
    android:label="TV Link Media Server" />
```

> **Note for older Android 5.0–7.1 (API 21–25) TVs:**
> All classes in `org.skepsun.kototoro.tvlink` already use `android.util.Base64` and version-guarded `NotificationChannel` / `startForegroundService` calls so they work down to API 21. Your full `saimon-9898/yokai` repo currently sets `minSdk = 26` (Android 8.0) in `app/build.gradle`; if your old TV runs Android 7.1 or older, you will need to check whether Yokai's dependencies allow lowering `minSdk` to 21/23 in a separate TV flavor.

---

## 4. Add a Launch Button on Phone
From Settings or your main menu:
```kotlin
startActivity(Intent(context, org.skepsun.kototoro.tvlink.TvLinkActivity::class.java))
```

---

## 5. Built-in `saimon-9898/crepo` Extension (TV APK)
- **`BuiltInCrepoInstaller.kt`** automatically:
  1. Installs any `.cs3` plugin archives baked into `app/src/main/assets/crepo/` straight into Yokai's `CloudstreamRuntimeManager` on first launch (offline, zero setup).
  2. Registers `saimon-9898/crepo` in Yokai's `ExternalExtensionRepoRepository` (`ExternalExtensionType.CLOUDSTREAM`), trying `main/repo.json`, `master/repo.json`, `builds/repo.json`, `main/plugins.json`, `builds/plugins.json`, and the repo root URL.
- **TV Home (`TvLinkHomeActivity`)** displays a D-pad **Built-in Extensions — crepo** row with **Refresh** and **Install All** buttons so any plugin can be installed with the remote.
- **Build-time bundling:** `.github/workflows/build-phone-and-tv.yml` automatically clones `https://github.com/saimon-9898/crepo` (default branch, falling back to `builds`) during the **TV APK (`tv-armeabi-v7a`)** build and copies `*.cs3`, `repo.json`, and `plugins.json` into `app/src/main/assets/crepo/`.
  - If `saimon-9898/crepo` is a **private** repository, add a GitHub repo secret named `CREPO_TOKEN` with read access to `crepo`.

---

## 6. Build Both Phone & TV APKs on GitHub Actions
1. Commit and push the copied files and manifest/Gradle edits to `saimon-9898/yokai`.
2. Open your repo on GitHub → **Actions** tab.
3. Run **Build Phone & TV APKs** (`.github/workflows/build-phone-and-tv.yml`).
4. Download:
   - `phone-arm64-v8a` APK → install on your smartphone (or modern 64-bit TV)
   - `tv-armeabi-v7a` APK → install on older 32-bit 1 GB RAM Android TVs (with `crepo` built in)
