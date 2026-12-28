#pragma once

// Android entry-point helpers.
//
// The Android app is split in two:
//  - LauncherActivity (Kotlin/Jetpack Compose, Material 3): folder picker
//    based on the Storage Access Framework plus the game library UI.
//  - EmulatorActivity (Kotlin, extends NativeActivity): hosts the native
//    SFML surface created by main() in MREmu.cpp and forwards IME,
//    vibration, screen-corner and rotation callbacks through JNI.
//
// Games reach the engine as an already-opened file descriptor (see
// Android.cpp), so no storage permission handling is needed on the native
// side anymore.
