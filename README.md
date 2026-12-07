<p align="center">
  <img src="docs/thumbnail.jpg" alt="Island Expressive" width="100%" />
</p>

# Island Expressive

**Island Expressive** brings an interactive, Material 3 Expressive status pill to Android. It places live media controls, navigation cues, timers, calls, and system indicators near the top of your screen around the camera cutout—without replacing your launcher.

- **Current version:** `1.1.1`
- **Supported Android versions:** Android 10 (API 29) and later (targeting Android 16 / API 36)
- **Languages:** Follow device, 日本語 (Japanese), English, 简体中文 (Simplified Chinese), Español (Spanish)

> Behavior can vary depending on Android version, device manufacturer, and what information each source app exposes.

---

## Features

### Music & Live Audio Spectrum
- Compact media pill displaying album artwork and a live audio visualizer, expanding into track details, seek bar, playback controls (`-10s` / `+10s`, previous/next, play/pause), audio output switcher, and an optional aurora background.
- Real-time FFT audio spectrum visualizer (output/session FFT or shared playback capture) with configurable bass, mids, and treble frequency ranges.
- Customizable Material 3 Expressive album frame shapes, angles, sizes, and playback rotation speed.
- Built-in local audio file playback for quick testing and standalone listening.

### Dual-Island (Paired Activities)
- Displays two concurrent activities side-by-side around the front camera cutout (for example, Music + Navigation or Music + Timer) and expands them cleanly in a stacked layout so you can switch between them with a tap.

### Glanceable System & App Activities
- **Navigation:** Syncs turn-by-turn directions, distance, and transit details from navigation notifications.
- **Charging:** Shows battery percentage and charging wattage when plugged in.
- **Bluetooth:** Pop-up connection indicator with device icon and battery level for supported accessories.
- **Timer & Stopwatch:** Live countdown and lap readout with quick controls (start/pause/resume/stop, `+1 min`, lap, reset).
- **Calls:** Incoming and ongoing call status with quick actions (answer, decline, speaker toggle, open call screen).
- **NFC & Payments:** Expressive payment card animation for NFC tag scans and Google Wallet purchase notifications (with optional yen amount display and customizable background shape/size/position). Automatically pauses overlay interference while PayPay is open.

### Customization & Built-in Previews
- **Color & Theme:** Dynamic wallpaper colors (`Match wallpaper`) plus curated palettes (Slate, Cobalt, Sage, Terracotta, Iris), with Light, Dark, or Follow-device settings appearance.
- **Geometry & Cutout Clearance:** Tune vertical offset, idle width, pill height, horizontal position, and automatic or manual camera cutout clearance.
- **Motion & Privacy:** Optional animation blur (Android 12+), reduced-motion mode, and lock-screen auto-hide.
- **Try Island:** Interactive demo switches for every feature right inside the app so you can preview layouts and tune sizing without waiting for real events.

---

## Getting Started

> **Upgrading from `1.0 Beta`?**
> You must **uninstall `1.0 Beta` before installing `1.0` or later**. The signing key changed between `1.0 Beta` and `1.0`, so in-place upgrades from beta will fail. Uninstalling clears local settings; grant permissions and set up connections again after installing.

1. Download and install the APK from [Releases](https://github.com/Bulud-AS/island-expressive/releases), or build from source below.
2. Open **Island Expressive** and follow the built-in setup guide.
3. Grant **Display over other apps** so Island can appear at the top of the screen.
4. Enable **Notification access** to detect media playback, navigation, timers, calls, and Wallet purchase notifications.
5. *(Optional)* Enable additional permissions below only for the features you want.

---

## Permissions & Privacy

Island Expressive processes everything locally on your device. No audio, notification content, or screen data is recorded, stored, or sent off-device.

| Permission / Feature | Required? | Purpose |
| :--- | :---: | :--- |
| **Display over other apps** | Required | Draws the Island pill near the top of the screen. |
| **Notification access** | Recommended | Reads active media sessions, navigation instructions, timers/stopwatches, calls, and Wallet purchase notifications. |
| **Audio analysis (Visualizer)** | Optional | Animates the live spectrum using on-device FFT analysis. Does not record from the microphone. |
| **Nearby devices (Bluetooth)** | Optional | Detects Bluetooth headphone/device connections and battery levels (Android 12+). |
| **Usage access** | Optional | Hides Island while the active media source app is in the foreground. |
| **Accessibility service (`Island top overlay`)** | Optional | Places Island cleanly over the status bar and detects app switches (including pausing while PayPay is open). Does not read screen text/input or control other apps. |
| **On-device Wireless ADB** | Optional | Status-bar icon management via local wireless debugging on Android 11+. Not required for normal media or activity features. |

---

## Build from Source

### Requirements
- **JDK 17**
- **Android SDK Platform 36** (Android 16)
- Android Studio, or a local untracked `local.properties` pointing to your Android SDK

### Build & Test
```sh
./gradlew :app:assembleRelease :app:testDebugUnitTest
```

On Windows, use `gradlew.bat` instead of `./gradlew`. The built APK is written to `app/build/outputs/apk/release/`.

### Release Signing
Local release builds are unsigned unless you provide signing credentials via an untracked `signing.properties` file (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) or the corresponding environment variables:
- `ISLAND_RELEASE_STORE_FILE`
- `ISLAND_RELEASE_STORE_PASSWORD`
- `ISLAND_RELEASE_KEY_ALIAS`
- `ISLAND_RELEASE_KEY_PASSWORD`

Android requires a matching signing key for in-place updates.

### Rebuilding the Status-Bar Bridge (Windows)
If you modify the bundled status-bar helper under `bridge/`, regenerate `app/src/main/assets/island-statusbar.jar` using Android Build Tools `36.0.0`:

```powershell
.\Build-Bridge.ps1 -SdkRoot '<Android SDK path>' -JdkRoot '<JDK path>'
```

---

## License & Credits

Island Expressive's original source code is licensed under the [GNU General Public License v3.0 only (`GPL-3.0-only`)](LICENSE).

Third-party libraries, fonts, icons, and artwork retain their respective licenses. See:
- [Asset and dependency notices](app/src/main/assets/licenses/)
- [Corresponding dependency sources and artwork credits](third-party-sources/README.md)
