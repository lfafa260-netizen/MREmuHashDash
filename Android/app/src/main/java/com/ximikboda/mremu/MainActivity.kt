package com.ximikboda.mremu

import android.app.NativeActivity
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.Gravity
import android.view.RoundedCorner
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.AbstractComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ximikboda.mremu.ui.GameLibraryContent
import com.ximikboda.mremu.ui.GameplayBottomControls
import com.ximikboda.mremu.ui.GameplayTopBar
import com.ximikboda.mremu.ui.theme.MREmuTheme

private const val PREFS_NAME = "mremu_library"
private const val KEY_TREE_URI = "picked_folder_uri"
private const val REQUEST_PICK_FOLDER = 1001

/**
 * The one and only activity of MREmuHashDash: library and emulator in a
 * single surface, so it is always obvious this is the emulator itself.
 *
 * [NativeActivity] hosts the SFML/C++ engine. Layered over its surface are
 * native Material 3 (Jetpack Compose) views:
 *  - the game library (folder picker + every `.vxp` game in the picked
 *    folder), shown while no game is running;
 *  - the gameplay controls (D-pad, soft keys, keypad, volume, exit),
 *    shown while a game is running.
 *
 * Tapping a game in the library opens its descriptor and hands it straight
 * to the engine in this same activity — no second activity, no intent
 * round-trip. The SFML-drawn device chrome (keyboard/menubar) is not used.
 *
 * No broad storage permission is required or requested: games are accessed
 * exclusively through the user-picked folder (Storage Access Framework) or
 * through descriptors handed over by other apps (`ACTION_VIEW`).
 *
 * This activity implements [LifecycleOwner] and [SavedStateRegistryOwner]
 * manually (a plain [NativeActivity] is neither) so the Compose overlay
 * views can live on top of the native surface.
 */
class MainActivity : NativeActivity(), LifecycleOwner, SavedStateRegistryOwner {
    companion object {
        private const val TAG = "MREmu"

        init {
            System.loadLibrary("MREmu")
        }
    }

    private lateinit var displayManager: DisplayManager
    private lateinit var imeController: ImeController

    // Lifecycle/saved-state plumbing for the Compose overlay views.
    private val overlayLifecycleRegistry = LifecycleRegistry(this)
    private val overlaySavedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = overlayLifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = overlaySavedStateController.savedStateRegistry

    // ---- Session state (one activity: library <-> gameplay) ----

    /** True while a game is running in the engine. */
    private var isPlaying by mutableStateOf(false)

    /** Name of the running game, polled from the engine while playing. */
    private var foregroundAppName by mutableStateOf("")

    /** Recent engine log lines, shown in the library for on-device debugging. */
    private var engineLog by mutableStateOf("")

    /** Folder picked in the library (persisted storage-access-framework grant). */
    private var pickedTreeUri by mutableStateOf<android.net.Uri?>(null)

    @Volatile
    private var launchConsumed = false

    @Volatile
    private var sawGameRunning = false

    private val pollHandler = Handler(Looper.getMainLooper())
    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!isPlaying) return
            val name = try {
                nativeGetForegroundAppName()
            } catch (_: Throwable) {
                ""
            }
            foregroundAppName = name
            if (name.isNotEmpty()) {
                sawGameRunning = true
            } else if (sawGameRunning) {
                // The game exited on its own: fall back to the library.
                setSessionPlaying(false)
                return
            }
            pollHandler.postDelayed(this, 700)
        }
    }

    // ---- Compose overlay views ----

    private lateinit var libraryView: AbstractComposeView
    private lateinit var topBarView: AbstractComposeView
    private lateinit var bottomControlsView: AbstractComposeView

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            updateNativeRotation()
        }
    }

    private external fun nativeLoadVxpFile(fd: Int, path: String)
    private external fun nativeSetScreenRotation(rotation: Int)
    private external fun nativeSendKey(keyId: Int, eventType: Int)
    private external fun nativeExitGame()
    private external fun nativeGetForegroundAppName(): String
    private external fun nativeGetEngineLog(): String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        overlayLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        overlaySavedStateController.performRestore(savedInstanceState)

        pickedTreeUri = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TREE_URI, null)
            ?.let(android.net.Uri::parse)

        imeController = ImeController(this) { hideSystemUI() }
        hideSystemUI()
        handleIntent(intent)
        installOverlays()

        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        displayManager.registerDisplayListener(displayListener, null)

        updateNativeRotation()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackPressedDispatcher.addCallback(
                this,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        if (isPlaying) {
                            exitGameToLibrary()
                        } else {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        overlayLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    }

    override fun onResume() {
        super.onResume()
        overlayLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onPause() {
        overlayLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        super.onPause()
    }

    override fun onStop() {
        overlayLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        overlaySavedStateController.performSave(outState)
    }

    override fun onDestroy() {
        overlayLifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        pollHandler.removeCallbacks(pollRunnable)
        if (::displayManager.isInitialized) {
            displayManager.unregisterDisplayListener(displayListener)
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isPlaying) {
            exitGameToLibrary()
        } else {
            super.onBackPressed()
        }
    }

    // ---- Overlay installation / session switching ----

    /**
     * Creates a Compose view hosting [content], wired to this activity's
     * lifecycle/saved-state registries. Subclassing [AbstractComposeView]
     * and overriding [AbstractComposeView.Content] is used instead of
     * `ComposeView.setContent`, whose extension collides with an internal
     * member on Compose UI 1.7.
     */
    private fun gameOverlayView(content: @Composable () -> Unit): AbstractComposeView =
        object : AbstractComposeView(this) {
            @Composable
            override fun Content() {
                content()
            }
        }.apply {
            setViewTreeLifecycleOwner(this@MainActivity)
            setViewTreeSavedStateRegistryOwner(this@MainActivity)
        }

    private fun installOverlays() {
        val onKeyEvent: (keyId: Int, eventType: Int) -> Unit = { keyId, eventType ->
            try {
                nativeSendKey(keyId, eventType)
            } catch (_: Throwable) {
                // Engine not up yet (or already gone): drop the key event.
            }
        }

        topBarView = gameOverlayView {
            MREmuTheme {
                GameplayTopBar(
                    appName = foregroundAppName,
                    onKeyEvent = onKeyEvent,
                    onExit = { exitGameToLibrary() }
                )
            }
        }
        addContentView(
            topBarView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            )
        )

        bottomControlsView = gameOverlayView {
            MREmuTheme {
                GameplayBottomControls(onKeyEvent = onKeyEvent)
            }
        }
        addContentView(
            bottomControlsView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        // Added last so it starts out on top of everything; hidden while
        // a game is running so pen touches reach the game screen.
        libraryView = gameOverlayView {
            MREmuTheme {
                GameLibraryContent(
                    treeUri = pickedTreeUri,
                    engineLog = engineLog,
                    onPickFolder = { pickFolder() },
                    onGameClick = { game -> launchGame(game) }
                )
            }
        }
        addContentView(
            libraryView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        applySessionVisibility()
    }

    private fun applySessionVisibility() {
        if (!::libraryView.isInitialized) return
        val playing = isPlaying
        libraryView.visibility = if (playing) View.GONE else View.VISIBLE
        topBarView.visibility = if (playing) View.VISIBLE else View.GONE
        bottomControlsView.visibility = if (playing) View.VISIBLE else View.GONE
    }

    private fun setSessionPlaying(playing: Boolean) {
        isPlaying = playing
        applySessionVisibility()
        if (playing) {
            sawGameRunning = false
            foregroundAppName = ""
            pollHandler.removeCallbacks(pollRunnable)
            pollHandler.postDelayed(pollRunnable, 700)
        } else {
            pollHandler.removeCallbacks(pollRunnable)
            foregroundAppName = ""
            try {
                engineLog = nativeGetEngineLog()
            } catch (_: Throwable) {
                // Keep the previous log text.
            }
        }
    }

    /** Stops the running game in the engine and shows the library again. */
    private fun exitGameToLibrary() {
        sawGameRunning = false
        try {
            nativeExitGame()
        } catch (_: Throwable) {
            // Engine already gone; just switch the UI back.
        }
        setSessionPlaying(false)
    }

    // ---- Game launching (same activity: library -> engine) ----

    private fun launchGame(game: GameItem) {
        try {
            val pfd = contentResolver.openFileDescriptor(game.uri, "r")
            if (pfd == null) {
                Toast.makeText(this, R.string.game_unavailable, Toast.LENGTH_SHORT).show()
                return
            }
            // Ownership of the detached fd moves to the native engine.
            val fd = pfd.detachFd()
            setSessionPlaying(true)
            Thread {
                try {
                    nativeLoadVxpFile(fd, game.uri.toString())
                } catch (t: Throwable) {
                    Log.e(TAG, "Failed to launch ${game.fileName}", t)
                    runOnUiThread {
                        setSessionPlaying(false)
                        Toast.makeText(this, R.string.game_launch_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
        } catch (_: Exception) {
            Toast.makeText(this, R.string.game_launch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null || launchConsumed) return
        if (intent.action != Intent.ACTION_VIEW) return

        val uri = intent.data ?: return
        launchConsumed = true
        Thread {
            try {
                val pfd = contentResolver.openFileDescriptor(uri, "r")
                if (pfd != null) {
                    runOnUiThread { setSessionPlaying(true) }
                    nativeLoadVxpFile(pfd.detachFd(), uri.toString())
                } else {
                    Log.e(TAG, "Cannot open FileDescriptor for $uri")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error opening file descriptor", e)
            }
        }.start()
    }

    // ---- Folder picker (classic Activity API: no ComponentActivity needed) ----

    private fun pickFolder() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                )
            }
            startActivityForResult(intent, REQUEST_PICK_FOLDER)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.pick_folder_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK_FOLDER || resultCode != RESULT_OK) return

        val uri = data?.data ?: return

        pickedTreeUri?.let { previous ->
            try {
                contentResolver.releasePersistableUriPermission(
                    previous,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Nothing to worry about: the old grant is simply gone.
            }
        }
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Some OEM file managers return non-persistable trees; the
            // folder still scans for the rest of this session.
        }

        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TREE_URI, uri.toString())
            .apply()

        pickedTreeUri = uri
    }

    // ---- Native surface / IME / vibration plumbing ----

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
