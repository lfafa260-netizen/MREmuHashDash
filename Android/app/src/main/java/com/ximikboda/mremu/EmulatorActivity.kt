package com.ximikboda.mremu

import android.app.NativeActivity
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.RoundedCorner
import android.view.Surface
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController

/**
 * Hosts the native (SFML/C++) emulator.
 *
 * The user-facing game library lives in [LauncherActivity] (Jetpack Compose,
 * Material 3). This activity only runs the emulation itself: it receives an
 * already-opened file descriptor for a `.vxp` game (via [EXTRA_VXP_FD]) or an
 * `ACTION_VIEW` intent for a `.vxp` file opened from another app, and hands
 * the descriptor to the native engine.
 *
 * No broad storage permission is required or requested: the file descriptor
 * is opened by the caller (the library's folder picker, or the system file
 * picker of the app that fired the intent) and simply transferred here.
 */
class EmulatorActivity : NativeActivity() {
    companion object {
        private const val TAG = "MREmu"

        const val EXTRA_VXP_FD = "com.ximikboda.mremu.extra.VXP_FD"
        const val EXTRA_VXP_PATH = "com.ximikboda.mremu.extra.VXP_PATH"

        init {
            System.loadLibrary("MREmu")
        }
    }

    private lateinit var displayManager: DisplayManager
    private lateinit var imeController: ImeController

    @Volatile
    private var launchConsumed = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            updateNativeRotation()
        }
    }

    private external fun nativeLoadVxpFile(fd: Int, path: String)
    private external fun nativeSetScreenRotation(rotation: Int)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        imeController = ImeController(this) { hideSystemUI() }
        hideSystemUI()
        handleIntent(intent)

        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        displayManager.registerDisplayListener(displayListener, null)

        updateNativeRotation()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemUI()
        }
    }

    override fun onDestroy() {
        displayManager.unregisterDisplayListener(displayListener)
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null || launchConsumed) return

        // Launched from the in-app library (LauncherActivity): a detached fd
        // was passed as an extra. Ownership of the fd moves to native code.
        val fd = intent.getIntExtra(EXTRA_VXP_FD, -1)
        val path = intent.getStringExtra(EXTRA_VXP_PATH)
        if (fd >= 0 && path != null) {
            launchConsumed = true
            Log.d(TAG, "Launching game from library: $path")
            // nativeLoadVxpFile waits until the native engine is ready, so it
            // must not run on the UI thread.
            Thread { nativeLoadVxpFile(fd, path) }.start()
            return
        }

        // Launched from another app ("Open with MREmu") for a .vxp file.
        if (intent.action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: return
            launchConsumed = true
            Thread {
                try {
                    contentResolver.openFileDescriptor(uri, "r")?.let { pfd ->
                        nativeLoadVxpFile(pfd.detachFd(), uri.toString())
                    } ?: Log.e(TAG, "Cannot open FileDescriptor for $uri")
                } catch (e: Exception) {
                    Log.e(TAG, "Error opening file descriptor", e)
                }
            }.start()
        }
    }

    private fun hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        }
    }

    fun triggerVibration(durationMs: Long) {
        val vibrator = defaultVibrator()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(durationMs)
        }
    }

    fun hasVibrator(): Boolean = defaultVibrator().hasVibrator()

    private fun defaultVibrator(): Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibratorManager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

    fun getScreenCornerRadius(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val insets = window.decorView.rootWindowInsets
            if (insets != null) {
                val corner = insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
                return corner?.radius ?: 0
            }
        }
        return 0
    }

    fun openIme(initialText: String, maxSize: Int, inputTypeFlags: Int) =
        imeController.open(initialText, maxSize, inputTypeFlags)

    fun closeIme() = imeController.close()

    fun setImeSelection(pos: Int) = imeController.setSelection(pos)

    fun setImeText(newText: String, cursorPos: Int) = imeController.setText(newText, cursorPos)

    fun setImeVisible(visible: Boolean) = imeController.setVisible(visible)

    private fun updateNativeRotation() {
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }
        val rotation = currentDisplay?.rotation ?: Surface.ROTATION_0
        nativeSetScreenRotation(rotation)
    }
}
