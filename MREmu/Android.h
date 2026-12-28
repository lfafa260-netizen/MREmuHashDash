#pragma once

// Android entry-point helpers.
//
// The app is a single activity (MainActivity, a NativeActivity): it hosts
// the native SFML surface and, layered over it, the whole Material 3 UI —
// the game library (folder picker + game list) shown while no game is
// running, and the gameplay controls shown while one is. There is no
// separate launcher activity and no SFML-drawn device chrome anymore.
//
// Games reach the engine as an already-opened file descriptor (see
// Android.cpp), so no storage permission handling is needed natively.

namespace Android {
	// Installs a ring-buffer log sink on the default logger so the most
	// recent engine log lines can be shown inside the app (library screen)
	// and retrieved with the nativeGetEngineLog JNI call. Call once after
	// the Android logger has been set as the default logger.
	void install_log_sink();
}
