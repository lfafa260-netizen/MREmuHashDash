# Building on Android

MREmuHashDash is an **Android-only** project: the app, the CI pipeline, and
the release artifacts target Android exclusively.

## Requirements

- **JDK 17** (required by the Android Gradle Plugin)
- **Android SDK** with:
  - platform `android-36`
  - NDK `27.0.12077973`
  - CMake `3.22.1`
- **MediaTek MRE SDK 3.0 headers** (`vm*.h`), extracted so that
  `$MRE_SDK/include` exists (see below)
- Git, for cloning with submodules

The native engine is C++20 and is built through CMake as part of the Gradle
build (`externalNativeBuild`), so no manual CMake invocation is needed for
normal app builds.

## 1. Clone the repository with submodules

```bash
git clone --recursive https://github.com/lfafa260-netizen/MREmuHashDash.git
cd MREmuHashDash
```

If you already cloned without submodules:

```bash
git submodule update --init --recursive
```

## 2. Download the MediaTek MRE SDK headers

The emulator engine requires the MediaTek MRE SDK headers to compile.
Download the official SDK installer and extract only its `app/include`
directory with [`innoextract`](https://github.com/dscharrer/innoextract):

```bash
sudo apt-get install -y innoextract unzip wget   # Debian/Ubuntu

mkdir -p ~/mre-sdk && cd ~/mre-sdk
wget -q https://github.com/raspiduino/mre-sdk/releases/download/1.0.0/MRE_SDK_3.0.00.20_Normal_Eng.zip
unzip -q MRE_SDK_3.0.00.20_Normal_Eng.zip
innoextract -s -I "app/include" MRE_SDK_3.0.00.20_Normal_Eng.exe

export MRE_SDK=~/mre-sdk/app
cd -
```

## 3. Install the Android SDK components

```bash
yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses

$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager \
  "platforms;android-36" \
  "ndk;27.0.12077973" \
  "cmake;3.22.1"
```

## 4. Build the release APK

```bash
export MRE_SDK=~/mre-sdk/app   # same path as above

cd Android
./gradlew assembleRelease
```

The APK is produced at:

```
Android/app/build/outputs/apk/release/app-release.apk
```

For a nightly-style version name (`<VERSION>-nightly.<git-hash>`), add
`-PisNightly`:

```bash
./gradlew assembleRelease -PisNightly
```

## Release signing (optional)

For release builds on CI, provide the signing credentials through
environment variables; when no keystore is configured, the release build
falls back to the debug signing key:

| Variable                   | Description                              |
| -------------------------- | ---------------------------------------- |
| `KEYSTORE_FILE`            | Path to the `.jks` keystore              |
| `KEYSTORE_PASSWORD`        | Keystore password                        |
| `KEY_ALIAS`                | Key alias                                |
| `KEY_PASSWORD`             | Key password                             |

## CMake presets

For advanced/native-only development, `CMakePresets.json` provides
`android-debug` and `android-release` presets (arm64-v8a) that expect
`ANDROID_NDK_HOME` to point at the installed NDK:

```bash
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.0.12077973
export MRE_SDK=~/mre-sdk/app
cmake --preset android-release
cmake --build --preset android-release
```

> The root `CMakeLists.txt` intentionally refuses to configure for
> non-Android targets: desktop (Windows/Linux/macOS) builds are no longer
> supported.
