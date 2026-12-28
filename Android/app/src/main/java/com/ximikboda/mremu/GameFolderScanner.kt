package com.ximikboda.mremu

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** A single `.vxp` game discovered inside the user-picked folder. */
data class GameItem(
    /** Display name with the `.vxp` extension removed, e.g. `Snake`. */
    val title: String,
    /** Original file name, e.g. `Snake.vxp`. */
    val fileName: String,
    /** `content://` URI of the file, valid as long as the folder grant lasts. */
    val uri: Uri,
    /** Size of the file in bytes, or `-1` when the provider does not report it. */
    val sizeBytes: Long,
    /** Name of the containing folder (the picked folder itself or a subfolder). */
    val folderName: String
)

/**
 * Scans a user-picked folder (Storage Access Framework tree URI) for games.
 *
 * The picked folder is walked recursively, so games placed in subfolders are
 * picked up as well. Only files with the `.vxp` extension are returned,
 * sorted alphabetically by title.
 */
object GameFolderScanner {

    private const val MAX_DEPTH = 8
    private const val GAME_EXTENSION = ".vxp"

    suspend fun scan(context: Context, treeUri: Uri): List<GameItem> =
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
            if (!root.canRead()) return@withContext emptyList()

            val games = mutableListOf<GameItem>()
            collectGames(root, depth = 0, games)
            games.sortedBy { it.title.lowercase(Locale.ROOT) }
        }

    private fun collectGames(dir: DocumentFile, depth: Int, out: MutableList<GameItem>) {
        val children = try {
            dir.listFiles()
        } catch (e: SecurityException) {
            return
        }
        for (child in children) {
            when {
                child.isDirectory -> {
                    if (depth < MAX_DEPTH) collectGames(child, depth + 1, out)
                }
                child.isFile -> {
                    val name = child.name ?: continue
                    if (name.lowercase(Locale.ROOT).endsWith(GAME_EXTENSION)) {
                        out += GameItem(
                            title = name.dropLast(GAME_EXTENSION.length),
                            fileName = name,
                            uri = child.uri,
                            sizeBytes = child.length().takeIf { it >= 0 } ?: -1L,
                            folderName = dir.name ?: ""
                        )
                    }
                }
            }
        }
    }

    /**
     * Turns a tree URI such as `primary:Games/MRE` into a readable label such
     * as `Internal storage / Games / MRE`.
     */
    fun readableFolderPath(treeUri: Uri): String {
        val segment = treeUri.lastPathSegment?.let(Uri::decode) ?: return ""
        return segment
            .removePrefix("tree/")
            .replaceFirst("primary:", "Internal storage/")
            .split('/')
            .joinToString(" / ")
    }

    /** Returns the display name of the picked folder itself. */
    fun folderName(context: Context, treeUri: Uri): String =
        try {
            DocumentFile.fromTreeUri(context, treeUri)?.name
                ?: readableFolderPath(treeUri).substringAfterLast(" / ")
        } catch (_: Exception) {
            // The grant may have been revoked; fall back to the URI label.
            readableFolderPath(treeUri).substringAfterLast(" / ")
        }

    fun formatSize(sizeBytes: Long): String {
        if (sizeBytes < 0) return "Unknown size"
        if (sizeBytes < 1024) return "$sizeBytes B"
        val units = arrayOf("KB", "MB", "GB")
        var value = sizeBytes.toDouble() / 1024
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[unit])
    }
}
