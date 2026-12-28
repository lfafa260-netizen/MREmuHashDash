<div align="center">

# MREmuHashDash

**An Android emulator for MediaTek MRE (VXP) and VRE games, with a Material 3 game library.**

[![Android Release](https://github.com/lfafa260-netizen/MREmuHashDash/actions/workflows/release.yml/badge.svg)](https://github.com/lfafa260-netizen/MREmuHashDash/actions/workflows/release.yml)
[![Latest release](https://img.shields.io/github/v/release/lfafa260-netizen/MREmuHashDash)](https://github.com/lfafa260-netizen/MREmuHashDash/releases)
[![Platform](https://img.shields.io/badge/Platform-Android%205.0%2B-34A853?logo=android&logoColor=white)](https://developer.android.com/about/versions)
[![License](https://img.shields.io/badge/License-GPL--2.0-blue)](LICENSE)

</div>

MREmuHashDash is an Android port of the [MREmu](https://github.com/XimikBoda/MREmu) emulator for the
[MediaTek MRE](https://lpcwiki.miraheze.org/wiki/MediaTek_MRE) (VXP) and VRE platforms used by a
generation of feature phones. Pick the folder that contains your games once, and the app lists
every `.vxp` title in it — ready to play with a single tap.

> Previously, Android builds required broad “all files access” storage permission and games had
> to be browsed inside the emulated device. The current release replaces that with a native
> Material 3 library based on the Storage Access Framework: the app can only access the folder
> you explicitly pick, and no storage permission is required at all.

## Features

- **Material 3 game library** — a Jetpack Compose (Material You) interface with dynamic color,
  light/dark themes, friendly empty states, and an adaptive game grid.
- **Folder picker** — choose any folder via the system folder picker
  ([Storage Access Framework](https://developer.android.com/training/data-storage/shared/appspecificstorage));
  access is persisted, so the library is rebuilt automatically on every launch.
- **Automatic game detection** — every `.vxp` file in the picked folder, including subfolders,
  is listed alphabetically with its folder and file size. Built-in search and refresh included.
- **One-tap play** — tapping a game hands its file descriptor straight to the native emulator;
  no copying, no conversion, no broad storage permission.
- **“Open with” support** — `.vxp` files opened from a file manager or browser can be launched
  directly in MREmuHashDash via the standard `ACTION_VIEW` intent.
- **Native emulation engine** — the full MREmu/MREngine core (Unicorn-based CPU emulation,
  SFML rendering, sound, networking, touch keyboard, IME text input, vibration, and screen
  rotation handling) runs fullscreen and immersive in the single activity.
- **Android-only releases** — a single signed release APK per version, published by CI
  (Windows/Linux desktop builds have been removed).

## Requirements

| Item                    | Minimum                               |
| ----------------------- | ------------------------------------- |
| Android version         | Android 5.0 (API 21) or newer         |
| CPU architecture        | `arm64-v8a` or `armeabi-v7a`          |
| Games                   | MediaTek MRE/VRE application (`.vxp`) |

## Download

Grab the latest APK from the [Releases page](https://github.com/lfafa260-netizen/MREmuHashDash/releases):

- **Tagged releases** (`vX.Y.Z`) publish a stable, signed APK.
- **Nightly builds** (manual workflow runs) publish a pre-release APK named
  `MREmu-<version>-nightly.<hash>-android.apk`.

Install by opening the downloaded `.apk` on your device (sideloading must be allowed for your
file manager/browser).

## Usage

1. **Pick your games folder.** Launch MREmuHashDash and tap **Pick folder**
   (or the folder button in the top bar). Select the folder that contains your `.vxp` games.
2. **Browse your library.** All games in that folder — including those in subfolders — are
   listed automatically. Use the search field to filter by name or subfolder, and the refresh
   button in the top bar to rescan after adding games.
3. **Play.** Tap any game card to play it right in the same screen — the library swaps
   to the gameplay controls. The ✕ button in the top bar (or Back) returns to the library.

You can change the folder at any time with **Change folder**; the previous folder’s access is
released. Nothing outside the picked folder is read, and the emulated device’s filesystem and
saves live in the app’s private directory (`Android/data/<package>/files/MREmu`), so uninstalling
the app removes them cleanly.

## Building

Android is the only supported target. See
**[Building on Android](docs/build_instructions/android.md)** for the full instructions
(JDK 17, Android SDK platform 36, NDK 27, CMake 3.22.1, and the MediaTek MRE SDK headers).
In short:

```bash
git clone --recursive https://github.com/lfafa260-netizen/MREmuHashDash.git
cd MREmuHashDash

export MRE_SDK=/path/to/mre-sdk/app   # must contain include/vm*.h

cd Android
./gradlew assembleRelease
# → Android/app/build/outputs/apk/release/app-release.apk
```

The root `CMakeLists.txt` deliberately refuses non-Android configurations. Optional CMake
presets (`android-debug`, `android-release`) are provided for native-only development.

## Architecture

| Component            | Technology                          | Role                                                                 |
| -------------------- | ----------------------------------- | -------------------------------------------------------------------- |
| `MainActivity`       | Kotlin, `NativeActivity` + Compose  | The single activity: Material library and gameplay overlays over the SFML surface; IME, vibration, rotation |
| `GameLibraryContent` | Kotlin, Jetpack Compose, Material 3 | Folder picker (SAF), persistent grant, scanning/search/grid UI, engine log |
| `GameplayControls`   | Kotlin, Jetpack Compose, Material 3 | D-pad, soft keys, numeric keypad, volume and exit controls while playing |
| `GameFolderScanner`  | Kotlin, `DocumentFile`              | Recursively finds `.vxp` files in the picked folder                  |
| Native engine        | C++20, SFML, Unicorn                | `MREngine` + `MREmu` shared library (`libMREmu.so`)                  |

Launch flow: everything lives in one activity. The library opens the selected game with
`ContentResolver.openFileDescriptor(...)`, detaches the fd, and passes it directly to the
engine via JNI (`fd_app` launch event; the same path is used for `ACTION_VIEW` intents),
then swaps to the gameplay overlay. Exiting a game (✕ in the overlay, or Back) closes it
natively and shows the library again. Docs and references for the emulated platform are
listed in [Documentation and references](#documentation-and-references).

## Contributing

Contributions are welcome. Please open an issue to discuss larger changes first, keep pull
requests focused, and make sure Android release builds pass
(`cd Android && ./gradlew assembleRelease`). By contributing, you agree that your
contributions are licensed under the project’s GPL-2.0 license.

## License

MREmuHashDash is free software distributed under the terms of the
[GNU General Public License v2.0](LICENSE). Third-party components retain their own licenses
(see Credits).

## Credits

### Dependencies

- [QEMU](https://github.com/qemu/qemu)
- [Unicorn](https://github.com/unicorn-engine/unicorn)
- [unicorn.js](https://github.com/AlexAltea/unicorn.js)
- [SFML](https://github.com/SFML/SFML) and its [Emscripten port](https://github.com/Zombieschannel/SFML)
- [Dear ImGui](https://github.com/ocornut/imgui) / [ImGui-SFML](https://github.com/SFML/imgui-sfml)
- [Capstone](https://github.com/capstone-engine/capstone)
- [asio](https://github.com/chriskohlhoff/asio) / [asio.cmake](https://github.com/OlivierLDff/asio.cmake)
- [ELFIO](https://github.com/serge1/ELFIO)
- [CmdParser](https://github.com/FlorianRappl/CmdParser)
- [libADLMIDI](https://github.com/Wohlstand/libADLMIDI)
- [libiconv-cmake](https://github.com/winlibs/libiconv-cmake)
- [TurboStitchGIF](https://github.com/Ferki-git-creator/TurboStitchGIF-HeaderOnly-Fast-ZeroAllocation-PlatformIndependent-Embedded-C-GIF-Decoder)
- [miniz](https://github.com/richgel999/miniz)
- [lzma](https://sevenzip.sourceforge.io/sdk.html)
- [libexpat](https://github.com/libexpat/libexpat)
- AndroidX / Jetpack Compose (Material 3) for the launcher UI

### Documentation and references

> These links might be relevant and handy for MRE development. (Please archive them on the
> Wayback Machine if you mirror them — the originals may disappear.)

- https://github.com/raspiduino/mre-sdk
- https://mobileuniverse.miraheze.org/wiki/MediaTek_MRE
- https://emulation.gametechwiki.com/index.php/Cellphone_emulators#MAUI_Runtime_Environment
- https://lpcwiki.miraheze.org/wiki/MediaTek_MRE

…if you have more links, please help us expand this list by opening a PR!

### Support

Questions? Join the Discord server (MRE Development): https://discord.gg/vMEtkpnMU4
