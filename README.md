<p align="center">
  <img src="docs/thumbnail.jpg" alt="Island Expressive" width="100%" />
</p>

# Island Expressive

**Island Expressive** brings an interactive, Material 3 Expressive status pill to Android. It places live media controls, navigation cues, timers, calls, and system indicators near the top of your screen around the camera cutout—without replacing your launcher.

**Island Expressive** は、Android 向けのインタラクティブな Material 3 Expressive ステータス Island アプリです。ランチャーを置き換えることなく、カメラパンチホール周辺に音楽操作・音声スペクトラム・ナビ案内・タイマー・通話・システム通知をまとめて表示します。

- **Stable / 安定版:** `1.2.3`
- **Pre-release / ベータ版:** `1.3-Beta-2`
- **Supported Android versions / 対応 Android:** Android 10 (API 29) and later (targeting Android 16 / API 36)
- **Languages / 対応言語:** Follow device, 日本語 (Japanese), English, 简体中文 (Simplified Chinese), Español (Spanish)

> Behavior can vary depending on Android version, device manufacturer, and what information each source app exposes.  
> 動作は Android バージョン、端末メーカー（MagicOS / Motorola 等）、および各元アプリが公開する通知・メディア情報によって異なる場合があります。

---

## What's New in v1.3 Beta-2

- Improved Apple Music seek verification and reconnection after a reboot. Please test the seek bar and ±10 second controls on your device.
- Live Island hides notification text by default. Enable it per category. Finance text stays hidden. Progress, temperatures and scores can still appear.
- More notification sources can be excluded. Default priority now matches the display order, and shortcuts are removed when apps are uninstalled.

## What's New in v1.3 Beta-1

- Enable Simple UI in General for inline menus and a bottom back button.
- Try cover art backgrounds, revised playback controls and lyrics in the music Island.
- Configure Live Island in Connections, including notification progress, app shortcuts and display priority.
- Swipe between compact activities. Landscape layout and navigation visuals have been updated.
- Preview motion curves with a music Island. Hold and drag to edit. Choose alphanumeric font priority per activity.

Live alerts are off by default. They require notification access and may miss or misclassify notifications. Torch control uses camera permission. Selecting app shortcuts keeps the Island visible.

## What's New in v1.2.3

- Removed the fixed 32 MB limit for custom font imports. Larger TTF, OTF, and TTC files can be streamed to device storage, subject to available space and Android font validation.

## What's New in v1.2.2

- Faster synced lyrics lookups and more flexible title and artist matching. Previously fetched lyrics are cached on the device.
- Choose **Synced** (line timing) or **Word Synced** under **Design → Music**. The default is line timing; unreliable or unavailable word timing falls back to line timing. Japanese titles and lyrics are preferred when a verified match is available.
- Tap the live spectrum to open audio output options and, where supported by the player, the playback queue. Choose the panels under **Design → Music**.
- Adjust collapsed and expanded Island corner roundness independently under **Design → Size and position**.
- Optional notifications for new GitHub releases are under **Design → General → Update notifications**. Updates are not installed automatically.

Synced lyrics lookup uses LRCLIB and sends the track title, artist, album and/or duration as search metadata. For eligible Apple Music tracks, the app can look up a public song ID for a verified Japanese title.

---

## What's New in v1.2 / v1.2 の主な更新内容

- **Flight & Navigation UI Refresh / ナビ・飛行機 UI の刷新:**
  - Redesigned expanded flight Island with a wide golden progress arc, dynamic airplane marker gap, destination headline, flight number & distance, device-aligned 12h/24h departure/arrival times, and prominent remaining flight time.
  - Enlarged expressway (`E1` / `高速`) and toll road (`有料`) badge text in the compact Island for clearer glanceability.
  - Rebuilt in-app route movement simulation inside `IslandService` so progress stays smooth across screen switches.
- **Charging Maximum Wattage & Timing / 充電ワット数表示の改善:**
  - Displays the maximum negotiated charging wattage (`max_charging_current` × `max_charging_voltage`) after a 1.5s settle delay, falling back to measured current × voltage when unavailable.
- **Performance Modes / パフォーマンスモード（軽量・標準・高品質）:**
  - Added **Lightweight / Standard / High quality** modes under **Design → General** to control FFT capture rate, FFT resolution, blur/aurora effects, and artwork resolution.
- **Typography & Script Priority / フォント文字種優先設定:**
  - Clarified font priority settings to choose between **Alphanumeric font first** and **Other characters first** (`英数字のフォントを優先` / `それ以外の文字を優先`), alongside custom `.ttf` / `.otf` import.
- **Stability & Background Efficiency (P1 / P2) / 安定性・省電力改善:**
  - Decoupled high-frequency FFT spectrum updates from `IslandState` into dedicated `StateFlow`s to avoid unnecessary layout recalculation.
  - Improved `Visualizer` initialization/release safety, HONOR/MagicOS speaker fallback (`AS_PLAYED`), screen-off/hidden FFT pausing, and asynchronous `AudioRecord` stop.
  - Verified Apple Music playback/seek results against `PlaybackState`, strengthened `NotificationListenerService` backoff auto-recovery, dynamically updated `MediaSession` priority, and fixed navigation exit fallback.

---

## Features / 主な機能

### Music & Live Audio Spectrum / 音楽とリアルタイム音声スペクトラム
- Compact media pill displaying album artwork and a live audio visualizer, expanding into track details, seek bar, playback controls (`-10s` / `+10s`, previous/next, play/pause), audio output switcher, and an optional aurora background.
- Real-time FFT audio spectrum visualizer (output/session FFT or shared playback capture) with configurable bass, mids, and treble frequency ranges.
- Customizable Material 3 Expressive album frame shapes, angles, sizes, and playback rotation speed.
- Built-in local audio file playback for quick testing and standalone listening.
- アルバムアート、リアルタイム FFT スペクトラム（9バンド）、シークバー、±10秒スキップ、出力先切替、回転・フレーム形状・オーロラ背景のカスタマイズに対応しています。

### Dual-Island (Paired Activities) / デュアル Island（同時表示）
- Displays two concurrent activities side-by-side around the front camera cutout (for example, Music + Navigation or Music + Timer) and expands them cleanly in a stacked layout so you can switch between them with a tap.
- 音楽＋ナビ、音楽＋タイマーなど2つのアクティビティをカメラ左右に並べて同時表示し、展開時はスタック表示で切り替えられます。

### Glanceable System & App Activities / システム・アプリ連携
- **Navigation / ナビゲーション:** Syncs turn-by-turn directions, distance, road badges (National, Prefectural, Expressway, Toll), rail/Shinkansen lines, and flight progress.
- **Charging / 充電:** Shows battery percentage for 1.5s followed by the negotiated maximum charging wattage.
- **Bluetooth:** Pop-up connection indicator with device icon and battery level for supported accessories.
- **Timer & Stopwatch / タイマー・ストップウォッチ:** Live countdown and lap readout with quick controls (start/pause/resume/stop, `+1 min`, lap, reset).
- **Calls / 通話:** Incoming and ongoing call status with quick actions (answer, decline, speaker toggle, open call screen).
- **NFC & Payments / NFC・決済:** Expressive payment card animation for NFC tag scans and Google Wallet purchase notifications (with optional yen amount display and PayPay foreground pause).

### Customization & Built-in Previews / カスタマイズ・テスト機能
- **Color & Theme:** Dynamic wallpaper colors (`Match wallpaper`) plus curated palettes (Slate, Cobalt, Sage, Terracotta, Iris), with Light, Dark, or Follow-device settings appearance.
- **Performance & Motion:** Lightweight / Standard / High quality performance modes, optional animation blur (Android 12+), reduced-motion mode, and lock-screen auto-hide.
- **Geometry & Cutout Clearance:** Tune vertical offset, idle width, pill height, horizontal position, and automatic or manual camera cutout clearance.
- **Try Island:** Interactive demo switches and movement simulation for every feature right inside the app.

---

## Getting Started / はじめに

> **Upgrading from `1.0 Beta`?**
> You must **uninstall `1.0 Beta` before installing `1.0` or later**. The signing key changed between `1.0 Beta` and `1.0`, so in-place upgrades from beta will fail. Uninstalling clears local settings; grant permissions and set up connections again after installing.

1. Download and install the APK from [Releases](https://github.com/Bulud-AS/island-expressive/releases), or build from source below.
2. Open **Island Expressive** and follow the built-in setup guide (`セットアップ` ガイドに従って権限を許可).
3. Grant **Display over other apps**（「他のアプリの上に重ねて表示」）so Island can appear at the top of the screen.
4. Enable **Notification access**（「通知へのアクセス」）to detect media playback, navigation, timers, calls, and Wallet purchase notifications.
5. *(Optional)* Enable additional permissions below only for the features you want.

---

## Permissions & Privacy / 権限とプライバシー

Island Expressive processes everything locally on your device. No audio, notification content, or screen data is recorded, stored, or sent off-device.  
音声データ・通知内容・画面情報の録音・保存・外部送信は一切行いません。すべて端末内で完結します。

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

## Build from Source / ソースからのビルド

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

## License & Credits / ライセンス

Island Expressive's original source code is licensed under the [GNU General Public License v3.0 only (`GPL-3.0-only`)](LICENSE).

Third-party libraries, fonts, icons, and artwork retain their respective licenses. See:
- [Asset and dependency notices](app/src/main/assets/licenses/)
- [Corresponding dependency sources and artwork credits](third-party-sources/README.md)
