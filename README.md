# Island Expressive

Island Expressive brings an interactive, Material 3 Expressive status pill to Android. It keeps music controls and glanceable activity near the top of the screen without replacing the launcher.

**Current release: 1.0 Beta-2.** This is pre-release software; behavior varies with Android versions, device manufacturers, and the apps supplying activity.

## Highlights

- A compact media pill expands into artwork, track details, and playback controls.
- A live audio spectrum can visualize supported audio output when capture is enabled.
- Customize the pill's size, position, appearance, and spectrum colors.
- The app has indicators for activities such as charging, Bluetooth, timers, calls, and navigation. Support depends on what Android and the source app expose.

## Getting started

**Upgrading from 1.0 Beta? You must uninstall 1.0 Beta before installing 1.0 Beta-2.** The signing key changed, so installing over the old version will not work. Uninstalling removes local app data and settings; set up your permissions and connections again after installing Beta-2.

1. Install the APK from [Releases](https://github.com/Bulud-AS/island-expressive/releases), or build from source.
2. Open Island Expressive and grant permission to display over other apps.
3. Enable notification access to detect supported media sessions and activities. Audio visualization needs a separate audio permission or a system capture prompt. The app can be used without visualization.

Accessibility access is optional and supports the upper-screen overlay and app-switch behavior. Same-device wireless debugging is optional and used for status-bar integration on supported Android versions; normal media controls do not require ADB. Only enable these features if you want the corresponding behavior. Not all manufacturers expose the same status-bar behavior.

## Build from source

Use JDK 17 and Android SDK Platform 36. The app targets Android 16 and supports Android 10 (API 29) and later. Open the project in Android Studio or set your SDK location in an untracked `local.properties` file.

```sh
./gradlew :app:assembleRelease :app:testDebugUnitTest
```

On Windows, use `gradlew.bat` in place of `./gradlew`. The APK is under `app/build/outputs/apk/release/`. Local release builds are unsigned unless you configure signing via an untracked signing.properties file (storeFile, storePassword, keyAlias and keyPassword) or the corresponding ISLAND_RELEASE_STORE_FILE, ISLAND_RELEASE_STORE_PASSWORD, ISLAND_RELEASE_KEY_ALIAS and ISLAND_RELEASE_KEY_PASSWORD environment variables. Android requires a matching signing key for in-place updates.

If you modify the bundled status-bar helper, regenerate it on Windows with Android Build Tools 36.0.0:

```powershell
.\Build-Bridge.ps1 -SdkRoot '<Android SDK path>' -JdkRoot '<JDK path>'
```

## License and credits

Island Expressive's original source code is licensed under the [GNU General Public License v3.0 only (GPL-3.0-only)](LICENSE). Third-party libraries, fonts, icons, and artwork retain their respective licenses. See [asset and dependency notices](app/src/main/assets/licenses/) and [corresponding dependency sources and artwork credits](third-party-sources/README.md).
