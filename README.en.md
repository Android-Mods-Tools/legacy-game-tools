# Legacy Game Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/legacy-game-tools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/legacy-game-tools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases/latest)
![Android 16+](https://img.shields.io/badge/Android-16%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](README.md) · English · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

**Requires** a rooted ARM64 device running Android 16 (API 36) or later and a framework that supports `Xposed API 102`, such as Vector.

Legacy Game Tools is a compatibility module that fixes startup crashes in the D4DJ D4U and SEKAI demos on modern Android devices. You can enable the fix separately for each game. SEKAI also has options for life loss and wait times.

## Supported games

| Game | Supported version | Package name |
| --- | --- | --- |
| D4DJ D4U demo | 1.2.1 / code 8 | `com.bushiroad.d4djddedition` |
| SEKAI demo | 1.0.0 / code 200005 | `com.sega.pjsekai.re` |

The startup fix applies only to the specific `arm64-v8a` Unity engine builds in these demos. It does not apply to other apps with the same name, full releases, or versions using a different engine build.

You can save settings in Legacy Game Tools before installing a game. With the game selected in the framework, those settings apply on the first launch after installation.

## Main features

### Startup compatibility fix for both games

Older versions of Unity can run out of space in their memory tracking table and crash when Android spreads allocations across a wide range of addresses. The module tracks only the addresses that do not fit in the original table. The game still allocates and frees memory itself.

### SEKAI demo options

These features require **1.0.0 / code 200005** with **Enable compatibility fix** turned on. Changes on the SEKAI card take effect the next time the game process starts.

- **[Two-character alphanumeric BPM IDs](docs/sekai-bpm.md)** are supported automatically with the startup fix. The game can read IDs such as `0A` and `ZZ` without changing BPM values, note timing, or audio.
- **Prevent life loss during lives** is on by default. It prevents life deductions while preserving miss judgments, scores, combos, and life recovery. Finishing a song and reaching the results screen remain unverified on a physical device. [Life loss implementation details](docs/sekai-life.md)

**[Shorter waits at the title screen and live start](docs/sekai-flow.md)** are controlled by two independent switches. Both are on by default. Data loading, authentication, and synchronization between music and notes stay intact.

- **Tap to skip the title call** lets you continue without waiting for the voice clip to finish. Tap while the clip is queued or playing.
- **Shorten live loading transitions** removes the delay before the white fade, preserving the fade duration and particle effects. In solo play, once audio is ready, the module checks that both the fade and the game's own transition display have finished. It then ends the fixed six-second wait on the next frame. If it cannot confirm completion, the game waits about six seconds as usual.

### App controls, appearance, and licenses

- Each game card lets you configure the game in advance and check the status of the compatibility fix on the last launch. Use **Open game** to launch an installed game.
- Turn on **Material You (Dynamic Color)** in the Material 3 interface to match the app colors to your wallpaper. The app uses the default blue theme when the switch is off or the device does not support Dynamic Color.
- The full-screen **Open source licenses** view lists licenses and attribution notices for the app and individual components. Search by name, license, or ID and copy the displayed license text or notice.

## Supported languages

The app supports all 10 languages and integrates with Android 13+ per-app language settings (`android:localeConfig`):

- 日本語 (`ja`)
- English (`en`)
- 한국어 (`ko`)
- 简体中文 (`zh-CN`)
- 繁體中文 (`zh-TW`)
- Русский (`ru`)
- Português (Brasil) (`pt-BR`)
- Bahasa Indonesia (`id`)
- Türkçe (`tr`)
- Español (`es`)

## Safety and performance

### Crash protection (CrashGuard)

CrashGuard ignores crashes while the compatibility fix is off. If a game crashes or otherwise fails to complete startup three times in a row, CrashGuard automatically pauses compatibility hooks for that game starting on the next launch. It checks `ApplicationExitInfo` so benign process exits are not mistakenly counted as crashes, and when counting failures it ignores earlier attempts if more than 10 minutes have passed since the previous launch.

If the app shows **Paused by crash protection**, select **Reset crash protection** for that game and confirm. The hooks are re-enabled on the next game launch. Protection also resets automatically when the module, game, or OS build changes.

### Dynamic hook discovery and caching

The module scans for Unity's window focus handler in the background only when **Tap to skip the title call** is enabled in SEKAI. It saves results by game APK, module version, and OS build, skipping further scans while the cache is valid.

### First unlock after boot

Hooks that need settings or cached results wait for the [first unlock after boot](docs/first-unlock.md) before initializing. The module listens for Android's unlock event without polling or running a resident service. Locking the screen again does not repeat initialization.

### Size optimizations and hot reload

Release builds use R8 to optimize code and limit DEX memory use in the game process. Packaging native libraries only for `arm64-v8a` and keeping only the 10 supported locales (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`) also reduces APK size.

Once the game loads the native compatibility library, the module declines hot reloads. Close the game completely and reopen it to apply an update.

## Installation and use

1. Install the signed release APK from [GitHub Releases](https://github.com/Android-Mods-Tools/legacy-game-tools/releases) or [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager). You can check for and install stable updates in Android Mods Manager.
2. On your rooted device, enable Legacy Game Tools in Vector or another framework that supports `Xposed API 102`. Select only the two demos listed above. You do not need to select SystemUI or the system framework.
3. In Legacy Game Tools, make sure **Enable compatibility fix** is on for the game you want to use. Adjust the SEKAI options as needed.
4. If the game is running, close it completely and reopen it. You do not need to modify the game APK or saved data, or reboot the device.

**To disable the fix**, turn off **Enable compatibility fix** for that game. To disable the entire module, turn it off in the framework. In either case, restart the game to restore its original startup behavior and, in SEKAI, the original behavior of all affected features. You do not need to delete game data.

## Verification and limitations

Online services for both demos have ended. The module does not restore server connectivity or distribute game data. Progress beyond network waits and full game functionality are not guaranteed.

The following behavior was verified on a **Galaxy S26 Ultra running Android 17**.

| Game | Verified behavior |
| --- | --- |
| D4DJ D4U | The game reached the network wait screen (Connecting…). |
| SEKAI | The game displayed the startup notice. Tapping during the title call opened the live menu, and a live session started after the white transition. [Device test notes](docs/sekai-flow-validation.md) |

Other OS versions and devices remain unverified. Legacy Game Tools is an unofficial compatibility module with no affiliation to the games' rights holders.

## License and related documentation

Legacy Game Tools is distributed under the [MIT License](LICENSE). It includes no game binaries, game images or audio, or Unity libraries.

### Developer documentation

- [Startup crash analysis and implementation](docs/development.md)
- [Build environment](docs/build-environment.md)
- [Signing and release process](docs/releasing.md)
- [CPU and memory optimizations and their test coverage](docs/efficiency.md)

## Support development

If this project helps you, consider supporting my work on [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Support development](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
