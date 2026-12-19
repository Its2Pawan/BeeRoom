package com.beeroom.browser.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beeroom.browser.core.ClearRange
import com.beeroom.browser.core.DownloadState

// --------------------------------------------------------------- bookmarks
@Composable
fun BookmarksScreen(state: AppState, viewModel: AppViewModel) {
    var query by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf<String?>(null) }
    val folders = state.bookmarks.map { it.folder }.distinct()
    val visible = state.bookmarks.filter {
        (folder == null || it.folder == folder) &&
            (query.isBlank() || it.title.contains(query, true) || it.url.contains(query, true))
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        SearchField(query, { query = it }, "Search bookmarks")
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = folder == null, onClick = { folder = null },
                label = { Text("All folders") })
            folders.forEach { f ->
                FilterChip(
                    selected = folder == f,
                    onClick = { folder = if (folder == f) null else f },
                    label = { Text(f) },
                    leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (visible.isEmpty()) {
            EmptyState(
                if (state.bookmarks.isEmpty()) "No bookmarks" else "No matches",
                if (state.bookmarks.isEmpty())
                    "Star a page from the browser menu to save it here."
                else "Nothing matches your search or folder filter.",
            )
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(visible, key = { it.id }) { bookmark ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FaviconCircle(bookmark.title)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            ClickableRow(
                                title = bookmark.title,
                                subtitle = "${bookmark.url} · ${bookmark.folder}",
                                onClick = { viewModel.openUrl(bookmark.url) },
                            )
                        }
                        IconButton(onClick = { viewModel.removeBookmark(bookmark.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete bookmark")
                        }
                    }
                }
            }
        }
    }
}

// ----------------------------------------------------------------- history
@Composable
fun HistoryScreen(state: AppState, viewModel: AppViewModel) {
    var query by remember { mutableStateOf("") }
    var showClear by remember { mutableStateOf(false) }
    val visible = state.history.filter {
        query.isBlank() || it.title.contains(query, true) || it.url.contains(query, true)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        SearchField(query, { query = it }, "Search history")
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${visible.size} entries",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            )
            OutlinedButton(onClick = { showClear = true }, enabled = state.history.isNotEmpty()) {
                Icon(Icons.Filled.Delete, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Clear history")
            }
        }
        Spacer(Modifier.height(8.dp))
        if (visible.isEmpty()) {
            EmptyState(
                if (state.history.isEmpty()) "No history" else "No matches",
                if (state.history.isEmpty())
                    "Pages you visit will appear here. Private tabs never do."
                else "Nothing matches your search.",
            )
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(visible, key = { it.id }) { entry ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FaviconCircle(entry.title)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            ClickableRow(
                                title = entry.title,
                                subtitle = "${entry.url} · ${formatRelativeTime(entry.visitedAtEpochMs)}" +
                                    if (entry.visitCount > 1) " · ${entry.visitCount} visits" else "",
                                onClick = { viewModel.openUrl(entry.url) },
                            )
                        }
                        IconButton(onClick = { viewModel.removeHistory(entry.id) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Remove entry")
                        }
                    }
                }
            }
        }
    }

    if (showClear) {
        var range by remember { mutableStateOf(ClearRange.ALL_TIME) }
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text("Clear history") },
            text = {
                Column {
                    Text("Choose a time range. This also clears matching " +
                        "cookies and cache when done from Privacy center.")
                    Spacer(Modifier.height(12.dp))
                    ClearRange.entries.forEach { option ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(
                                selected = range == option,
                                onClick = { range = option },
                            )
                            Text(option.label)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.clearHistory(range)
                    showClear = false
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClear = false }) { Text("Cancel") }
            },
        )
    }
}

// --------------------------------------------------------------- downloads
@Composable
fun DownloadsScreen(state: AppState, viewModel: AppViewModel) {
    var filter by remember { mutableStateOf<DownloadState?>(null) }
    val visible = state.downloads.filter { filter == null || it.state == filter }
    val context = LocalContext.current
    // Pull the real list/progress from the system DownloadManager.
    LaunchedEffect(Unit) { viewModel.updateDownloadsFromSystem() }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${state.downloads.size} downloads",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            )
            OutlinedButton(onClick = { viewModel.updateDownloadsFromSystem() }) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text("Refresh")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = filter == null, onClick = { filter = null },
                label = { Text("All") })
            listOf(DownloadState.DOWNLOADING, DownloadState.PAUSED,
                DownloadState.COMPLETED, DownloadState.FAILED).forEach { s ->
                FilterChip(
                    selected = filter == s,
                    onClick = { filter = if (filter == s) null else s },
                    label = { Text(s.name.lowercase().replaceFirstChar { it.uppercase() }) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        if (visible.isEmpty()) {
            EmptyState(
                if (state.downloads.isEmpty()) "No downloads" else "No matches",
                if (state.downloads.isEmpty())
                    "Files you download will show up here with progress."
                else "No downloads in this state.",
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(visible, key = { it.id }) { download ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Download, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(download.filename, fontWeight = FontWeight.Medium, maxLines = 1)
                                Text(
                                    download.url, fontSize = 11.sp, maxLines = 1,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                )
                            }
                            PillBadge(download.state.name)
                        }
                        Spacer(Modifier.height(10.dp))
                        when (download.state) {
                            DownloadState.DOWNLOADING, DownloadState.PAUSED,
                            DownloadState.QUEUED -> {
                                val progress = download.progress
                                if (progress != null) {
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "${formatBytes(download.receivedBytes)}" +
                                        (download.totalBytes?.let { " of ${formatBytes(it)}" } ?: "") +
                                        (progress?.let { " · ${(it * 100).toInt()}%" } ?: ""),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                )
                            }
                            DownloadState.COMPLETED -> Text(
                                "${formatBytes(download.receivedBytes)} · saved to Downloads",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                            )
                            DownloadState.FAILED -> Text(
                                "Failed: ${download.error ?: "unknown error"}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.error,
                            )
                            DownloadState.CANCELLED -> Text(
                                "Cancelled", fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            when (download.state) {
                                DownloadState.DOWNLOADING, DownloadState.QUEUED,
                                DownloadState.PAUSED -> {
                                    // System DownloadManager has no public pause API,
                                    // so no fake Pause button: Cancel is real.
                                    OutlinedButton(onClick = {
                                        cancelDownload(context, download.id)
                                        viewModel.removeDownload(download.id)
                                        viewModel.setStatus("Download cancelled: ${download.filename}")
                                    }) { Text("Cancel download") }
                                }
                                DownloadState.FAILED, DownloadState.CANCELLED -> {
                                    OutlinedButton(onClick = { viewModel.openUrl(download.url) }) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                        Spacer(Modifier.width(6.dp)); Text("Retry")
                                    }
                                    OutlinedButton(onClick = {
                                        cancelDownload(context, download.id)
                                        viewModel.removeDownload(download.id)
                                    }) { Text("Remove") }
                                }
                                DownloadState.COMPLETED -> {
                                    Button(onClick = {
                                        openDownloadedFile(context, download.id, download.filename) { msg ->
                                            viewModel.setStatus(msg)
                                        }
                                    }) { Text("Open file") }
                                    OutlinedButton(onClick = {
                                        cancelDownload(context, download.id)
                                        viewModel.removeDownload(download.id)
                                        viewModel.setStatus("Deleted: ${download.filename}")
                                    }) {
                                        Icon(Icons.Filled.Delete, contentDescription = null)
                                        Spacer(Modifier.width(6.dp)); Text("Delete file")
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

/** Remove a download (and its file) from the system DownloadManager. */
private fun cancelDownload(context: Context, downloadId: Long) {
    runCatching {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        dm.remove(downloadId)
    }
}

/** Open a completed download with the system viewer for its MIME type. */
private fun openDownloadedFile(
    context: Context,
    downloadId: Long,
    filename: String,
    onError: (String) -> Unit,
) {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val uri = runCatching { dm.getUriForDownloadedFile(downloadId) }.getOrNull()
    if (uri == null) {
        onError("File not found on device: $filename")
        return
    }
    val mime = runCatching { dm.getMimeTypeForDownloadedFile(downloadId) }.getOrNull()
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime ?: "*/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { onError("No app can open $filename") }
}
