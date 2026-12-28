package com.ximikboda.mremu.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ximikboda.mremu.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Stable ids for the virtual MRE keys rendered by the gameplay overlay.
 *
 * These ids are the contract with the native side: `Android.cpp` maps them
 * to `VM_KEY_*` codes, so Kotlin never depends on SDK header values.
 */
object VmKeys {
    const val UP = 0
    const val DOWN = 1
    const val LEFT = 2
    const val RIGHT = 3
    const val OK = 4
    const val SOFT_LEFT = 5
    const val SOFT_RIGHT = 6
    const val CLEAR = 7
    const val BACK = 8
    const val NUM0 = 9
    const val NUM1 = 10
    const val NUM2 = 11
    const val NUM3 = 12
    const val NUM4 = 13
    const val NUM5 = 14
    const val NUM6 = 15
    const val NUM7 = 16
    const val NUM8 = 17
    const val NUM9 = 18
    const val STAR = 19
    const val POUND = 20
    const val VOL_UP = 21
    const val VOL_DOWN = 22
}

/** Event types sent with every [VmKeys] press, mirroring `VM_KEY_EVENT_*`. */
object VmKeyEvent {
    const val DOWN = 0
    const val UP = 1
    const val REPEAT = 2
}

/**
 * Material 3 gameplay controls rendered as Android views on top of the
 * native emulator surface. This replaces the old SFML-drawn keyboard and
 * menu bar entirely: nothing of the original device chrome is drawn.
 *
 * Two separate windows are used (installed by `MainActivity`): this
 * bottom control pad and [GameplayTopBar]. Both are sized to their content
 * so touches everywhere else keep reaching the game screen (pen input).
 */
@Composable
fun GameplayBottomControls(
    onKeyEvent: (keyId: Int, eventType: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var keypadExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (keypadExpanded) {
            KeypadGrid(onKeyEvent = onKeyEvent)
            Spacer(modifier = Modifier.size(12.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left cluster: soft keys + clear, where phone soft keys live.
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VmKeyButton(
                        keyId = VmKeys.SOFT_LEFT,
                        contentDescription = stringResource(R.string.cd_soft_left),
                        onKeyEvent = onKeyEvent
                    ) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = null)
                    }
                    VmKeyButton(
                        keyId = VmKeys.SOFT_RIGHT,
                        contentDescription = stringResource(R.string.cd_soft_right),
                        onKeyEvent = onKeyEvent
                    ) {
                        Icon(Icons.Filled.ArrowForward, contentDescription = null)
                    }
                }
                VmKeyButton(
                    keyId = VmKeys.CLEAR,
                    contentDescription = stringResource(R.string.cd_clear),
                    onKeyEvent = onKeyEvent
                ) {
                    Icon(Icons.Filled.Backspace, contentDescription = null)
                }
            }

            // Center cluster: expandable numeric keypad + Back.
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ClickCircleButton(
                    contentDescription = stringResource(R.string.cd_toggle_keypad),
                    emphasized = keypadExpanded,
                    onClick = { keypadExpanded = !keypadExpanded }
                ) {
                    Icon(Icons.Filled.Keyboard, contentDescription = null)
                }
                VmKeyButton(
                    keyId = VmKeys.BACK,
                    contentDescription = stringResource(R.string.cd_back),
                    onKeyEvent = onKeyEvent,
                    size = 52.dp
                ) {
                    Icon(Icons.Filled.Replay, contentDescription = null)
                }
            }

            DPad(onKeyEvent = onKeyEvent)
        }
    }
}

@Composable
private fun DPad(onKeyEvent: (keyId: Int, eventType: Int) -> Unit) {
    Box(modifier = Modifier.size(128.dp)) {
        VmKeyButton(
            keyId = VmKeys.UP,
            contentDescription = stringResource(R.string.cd_key_up),
            onKeyEvent = onKeyEvent,
            size = 46.dp,
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null)
        }
        VmKeyButton(
            keyId = VmKeys.DOWN,
            contentDescription = stringResource(R.string.cd_key_down),
            onKeyEvent = onKeyEvent,
            size = 46.dp,
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
        }
        VmKeyButton(
            keyId = VmKeys.LEFT,
            contentDescription = stringResource(R.string.cd_key_left),
            onKeyEvent = onKeyEvent,
            size = 46.dp,
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = null)
        }
        VmKeyButton(
            keyId = VmKeys.RIGHT,
            contentDescription = stringResource(R.string.cd_key_right),
            onKeyEvent = onKeyEvent,
            size = 46.dp,
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null)
        }
        VmKeyButton(
            keyId = VmKeys.OK,
            contentDescription = stringResource(R.string.cd_key_ok),
            onKeyEvent = onKeyEvent,
            emphasized = true,
            size = 58.dp,
            modifier = Modifier.align(Alignment.Center)
        ) {
            Text(
                text = "OK",
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun KeypadGrid(onKeyEvent: (keyId: Int, eventType: Int) -> Unit) {
    val rows: List<List<Pair<String, Int>>> = listOf(
        listOf("1" to VmKeys.NUM1, "2" to VmKeys.NUM2, "3" to VmKeys.NUM3),
        listOf("4" to VmKeys.NUM4, "5" to VmKeys.NUM5, "6" to VmKeys.NUM6),
        listOf("7" to VmKeys.NUM7, "8" to VmKeys.NUM8, "9" to VmKeys.NUM9),
        listOf("*" to VmKeys.STAR, "0" to VmKeys.NUM0, "#" to VmKeys.POUND)
    )

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        tonalElevation = 3.dp,
        shadowElevation = 3.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (row in rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, keyId) in row) {
                        VmKeyButton(
                            keyId = keyId,
                            contentDescription = label,
                            onKeyEvent = onKeyEvent,
                            size = 54.dp
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Top actions: running game name, volume keys and back to the library. */
@Composable
fun GameplayTopBar(
    appName: String,
    onKeyEvent: (keyId: Int, eventType: Int) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (appName.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 3.dp,
                shadowElevation = 3.dp
            ) {
                Text(
                    text = appName,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }
        VmKeyButton(
            keyId = VmKeys.VOL_DOWN,
            contentDescription = stringResource(R.string.cd_volume_down),
            onKeyEvent = onKeyEvent,
            size = 48.dp
        ) {
            Icon(Icons.Filled.VolumeDown, contentDescription = null)
        }
        Spacer(modifier = Modifier.width(8.dp))
        VmKeyButton(
            keyId = VmKeys.VOL_UP,
            contentDescription = stringResource(R.string.cd_volume_up),
            onKeyEvent = onKeyEvent,
            size = 48.dp
        ) {
            Icon(Icons.Filled.VolumeUp, contentDescription = null)
        }
        Spacer(modifier = Modifier.width(8.dp))
        ClickCircleButton(
            contentDescription = stringResource(R.string.cd_exit),
            size = 48.dp,
            onClick = onExit
        ) {
            Icon(Icons.Filled.Close, contentDescription = null)
        }
    }
}

/**
 * A round Material button that behaves like a physical phone key: it sends
 * DOWN while pressed, REPEAT after a short delay (for held directions),
 * and UP on release.
 */
@Composable
fun VmKeyButton(
    keyId: Int,
    contentDescription: String,
    onKeyEvent: (keyId: Int, eventType: Int) -> Unit,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    size: Dp = 56.dp,
    content: @Composable () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    Surface(
        shape = CircleShape,
        color = if (emphasized) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        },
        contentColor = if (emphasized) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        tonalElevation = 3.dp,
        shadowElevation = 3.dp,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                val scale = if (pressed) 0.92f else 1f
                scaleX = scale
                scaleY = scale
            }
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(keyId) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onKeyEvent(keyId, VmKeyEvent.DOWN)
                        val repeatJob = scope.launch {
                            delay(450)
                            while (isActive) {
                                onKeyEvent(keyId, VmKeyEvent.REPEAT)
                                delay(160)
                            }
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            repeatJob.cancel()
                            pressed = false
                            onKeyEvent(keyId, VmKeyEvent.UP)
                        }
                    }
                )
            }
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
private fun ClickCircleButton(
    contentDescription: String,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    size: Dp = 56.dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (emphasized) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        },
        contentColor = if (emphasized) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        tonalElevation = 3.dp,
        shadowElevation = 3.dp,
        modifier = modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription }
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}
