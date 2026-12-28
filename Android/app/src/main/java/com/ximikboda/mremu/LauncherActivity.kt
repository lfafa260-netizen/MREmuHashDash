package com.ximikboda.mremu

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ximikboda.mremu.ui.theme.MREmuTheme
import java.util.Locale

/**
 * Entry point of the app: a Material 3 game library.
 *
 * The user picks a folder containing MRE/VRE games (`.vxp` files) with the
 * system folder picker (Storage Access Framework). The grant is persisted,
 * so the folder — and every game in it, including subfolders — is listed
 * automatically on the next launch. Tapping a game starts [EmulatorActivity]
 * with the game's file descriptor.
 *
 * No broad storage permission is used anywhere: access is limited to the
 * single folder the user explicitly picked.
 */
class LauncherActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MREmuTheme {
                GameLibraryRoute()
            }
        }
    }
}

private const val PREFS_NAME = "mremu_library"
private const val KEY_TREE_URI = "picked_folder_uri"

@Composable
private fun GameLibraryRoute() {
    val context = LocalContext.current

    var treeUri by remember {
        mutableStateOf(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_TREE_URI, null)
                ?.let(Uri::parse)
        )
    }
    var games by remember { mutableStateOf<List<GameItem>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }
    var rescanTick by remember { mutableIntStateOf(0) }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult

        // Release the previous folder's grant before taking the new one.
        treeUri?.let { previous ->
            try {
                context.contentResolver.releasePersistableUriPermission(
                    previous,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Nothing to worry about: the old grant is simply gone.
            }
        }

        try {
            context.contentResolver.takePersistableUriPermission(
                pickedUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // The picker may return a tree that cannot be persisted on some
            // OEM file managers; the folder will still be scanned for now.
        }

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TREE_URI, pickedUri.toString())
            .apply()

        treeUri = pickedUri
        rescanTick++
    }

    LaunchedEffect(treeUri, rescanTick) {
        val uri = treeUri
        if (uri == null) {
            games = emptyList()
            isScanning = false
            return@LaunchedEffect
        }
        isScanning = true
        games = try {
            GameFolderScanner.scan(context, uri)
        } catch (_: Exception) {
            emptyList()
        }
        isScanning = false
    }

    GameLibraryScreen(
        treeUri = treeUri,
        games = games,
        isScanning = isScanning,
        onPickFolder = { folderPicker.launch(null) },
        onRescan = { rescanTick++ },
        onGameClick = { game -> launchGame(context, game) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameLibraryScreen(
    treeUri: Uri?,
    games: List<GameItem>,
    isScanning: Boolean,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onGameClick: (GameItem) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(treeUri) {
        searchQuery = ""
    }

    val visibleGames = remember(games, searchQuery) {
        val query = searchQuery.trim().lowercase(Locale.ROOT)
        if (query.isEmpty()) {
            games
        } else {
            games.filter {
                it.title.lowercase(Locale.ROOT).contains(query) ||
                    it.folderName.lowercase(Locale.ROOT).contains(query)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = stringResource(R.string.launcher_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (treeUri != null) {
                        IconButton(onClick = onRescan, enabled = !isScanning) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.refresh)
                            )
                        }
                        IconButton(onClick = onPickFolder, enabled = !isScanning) {
                            Icon(
                                imageVector = Icons.Filled.FolderOpen,
                                contentDescription = stringResource(R.string.change_folder)
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (treeUri != null) {
                ExtendedFloatingActionButton(
                    onClick = onPickFolder,
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null
                        )
                    },
                    text = { Text(stringResource(R.string.pick_folder)) }
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (treeUri != null) {
                CurrentFolderHeader(
                    folderName = remember(treeUri) {
                        GameFolderScanner.folderName(context, treeUri)
                    },
                    folderPath = remember(treeUri) {
                        GameFolderScanner.readableFolderPath(treeUri)
                    },
                    gameCount = games.size,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            if (games.isNotEmpty()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text(stringResource(R.string.search_games_hint)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.clear_search)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp)
                )
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    treeUri == null -> EmptyState(
                        icon = Icons.Filled.FolderOpen,
                        title = stringResource(R.string.no_folder_title),
                        description = stringResource(R.string.no_folder_description),
                        primaryActionText = stringResource(R.string.pick_folder),
                        onPrimaryAction = onPickFolder,
                        secondaryActionText = null,
                        onSecondaryAction = null
                    )

                    isScanning -> ScanningState()

                    games.isEmpty() -> EmptyState(
                        icon = Icons.Filled.SportsEsports,
                        title = stringResource(R.string.no_games_title),
                        description = stringResource(R.string.no_games_description),
                        primaryActionText = stringResource(R.string.change_folder),
                        onPrimaryAction = onPickFolder,
                        secondaryActionText = stringResource(R.string.refresh),
                        onSecondaryAction = onRescan
                    )

                    visibleGames.isEmpty() -> EmptyState(
                        icon = Icons.Filled.Search,
                        title = stringResource(R.string.no_results_title),
                        description = stringResource(R.string.no_results_description, searchQuery),
                        primaryActionText = stringResource(R.string.clear_search),
                        onPrimaryAction = { searchQuery = "" },
                        secondaryActionText = null,
                        onSecondaryAction = null
                    )

                    else -> LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 164.dp),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = 96.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(visibleGames, key = { it.uri.toString() }) { game ->
                            GameCard(game = game, onClick = { onGameClick(game) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentFolderHeader(
    folderName: String,
    folderPath: String,
    gameCount: Int,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folderName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (folderPath.isNotEmpty() && folderPath != folderName) {
                    Text(
                        text = folderPath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = stringResource(R.string.games_count, gameCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun GameCard(game: GameItem, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.SportsEsports,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = game.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            if (game.folderName.isNotEmpty()) {
                Text(
                    text = game.folderName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (game.sizeBytes >= 0) {
                    GameFolderScanner.formatSize(game.sizeBytes)
                } else {
                    stringResource(R.string.unknown_size)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.play),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun ScanningState() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.scanning_folder),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    primaryActionText: String,
    onPrimaryAction: () -> Unit,
    secondaryActionText: String?,
    onSecondaryAction: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp)
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onPrimaryAction) {
            Icon(
                imageVector = Icons.Filled.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(primaryActionText)
        }
        if (secondaryActionText != null && onSecondaryAction != null) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = onSecondaryAction) {
                Text(secondaryActionText)
            }
        }
    }
}

private fun launchGame(context: Context, game: GameItem) {
    try {
        val pfd = context.contentResolver.openFileDescriptor(game.uri, "r")
        if (pfd == null) {
            Toast.makeText(context, R.string.game_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        // Ownership of the detached fd moves to the native engine.
        val fd = pfd.detachFd()
        val intent = Intent(context, EmulatorActivity::class.java).apply {
            putExtra(EmulatorActivity.EXTRA_VXP_FD, fd)
            putExtra(EmulatorActivity.EXTRA_VXP_PATH, game.uri.toString())
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, R.string.game_launch_failed, Toast.LENGTH_SHORT).show()
    }
}
