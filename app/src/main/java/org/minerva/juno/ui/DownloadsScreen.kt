package org.minerva.juno.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.minerva.juno.data.Downloads
import org.minerva.juno.data.Task
import org.minerva.juno.data.TaskState
import org.minerva.juno.data.humanBytes
import org.minerva.juno.service.DownloadService
import org.minerva.juno.ui.theme.Accent
import org.minerva.juno.ui.theme.Amber
import org.minerva.juno.ui.theme.Body
import org.minerva.juno.ui.theme.CardTitle
import org.minerva.juno.ui.theme.Display
import org.minerva.juno.ui.theme.Err
import org.minerva.juno.ui.theme.Hair
import org.minerva.juno.ui.theme.Ink
import org.minerva.juno.ui.theme.Label
import org.minerva.juno.ui.theme.MonoSmall
import org.minerva.juno.ui.theme.Muted
import org.minerva.juno.ui.theme.PanelHi
import org.minerva.juno.ui.theme.Sage

@Composable
fun DownloadsScreen(
    listState: LazyListState = rememberLazyListState(),
    onBrowse: () -> Unit,
) {
    val tasks by Downloads.tasks.collectAsStateWithLifecycle()
    val ordered = remember(tasks) { tasks.sortedByDescending { it.createdAt } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 14.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Downloads",
                    style = Display.copy(fontSize = 26.sp, lineHeight = 30.sp),
                    color = Ink,
                    modifier = Modifier.weight(1f),
                )
                TagChip(text = "${ordered.size} ${if (ordered.size == 1) "game" else "games"}")
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Verified and saved straight to your library",
                style = Body.copy(fontSize = 13.sp),
                color = Muted,
            )
        }
        HairLine()

        if (ordered.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.Download,
                title = "No downloads yet",
                body = "Games you download will appear here with live progress.",
            )
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PrimaryButton("Browse library", icon = Icons.Outlined.Search) { onBrowse() }
            }
            return@Column
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(ordered, key = { it.id }) { task ->
                TaskRow(task)
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

private fun statusColor(state: TaskState): Color = when (state) {
    TaskState.DONE -> Sage
    TaskState.FAILED -> Err
    TaskState.PAUSED, TaskState.WAITING_WIFI -> Amber
    TaskState.DOWNLOADING, TaskState.FETCHING, TaskState.VERIFYING,
    TaskState.COPYING, TaskState.EXTRACTING -> Accent
    TaskState.QUEUED, TaskState.CANCELED -> Muted
}

private fun statusLine(task: Task): String = when (task.state) {
    TaskState.QUEUED -> "Waiting in queue"
    TaskState.WAITING_WIFI -> "Waiting for Wi-Fi"
    TaskState.FETCHING -> "Preparing download…"
    TaskState.DOWNLOADING -> buildString {
        append("Downloading · ")
        append(humanBytes(task.rate)).append("/s · ")
        append(task.peers).append(if (task.peers == 1) " peer" else " peers")
    }
    TaskState.VERIFYING -> "Verifying checksum…"
    TaskState.COPYING -> "Saving to folder…"
    TaskState.EXTRACTING -> "Unpacking archive…"
    TaskState.DONE -> "Saved · ${task.note ?: "Verified"}"
    TaskState.PAUSED -> "Paused"
    TaskState.FAILED -> task.error ?: "Download failed"
    TaskState.CANCELED -> "Cancelled"
}

@Composable
private fun TaskRow(task: Task) {
    val context = LocalContext.current

    SoftCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Poster(
                path = task.fullPath.ifBlank { task.fileName },
                console = task.fullPath.trimStart('.', '/').split('/').let { it.getOrNull(it.size - 2) },
                modifier = Modifier.width(56.dp),
                cornerRadius = 10.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = shortTitle(task.fileName),
                    style = CardTitle.copy(fontSize = 14.5.sp),
                    color = Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = statusLine(task),
                    style = Label.copy(fontSize = 12.sp),
                    color = statusColor(task.state),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = Muted,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = task.destTreeLabel.ifBlank { "Folder" },
                        style = MonoSmall,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Actions(task, context)
            }
        }

        if (task.state.isActive || task.state == TaskState.PAUSED) {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { task.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = if (task.state == TaskState.PAUSED) Amber else Accent,
                trackColor = PanelHi,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${humanBytes(task.done)} / ${humanBytes(task.total)}",
                    style = MonoSmall,
                    color = Muted,
                )
                Text(
                    text = "${(task.progress * 100).toInt()}%",
                    style = MonoSmall,
                    color = Muted,
                )
            }
        }
    }
}

@Composable
private fun Actions(task: Task, context: Context) {
    when (task.state) {
        TaskState.DOWNLOADING, TaskState.FETCHING, TaskState.VERIFYING, TaskState.COPYING,
        TaskState.EXTRACTING ->
            RowAction(Icons.Outlined.Pause, "Pause", Ink) { DownloadService.pause(context, task.id) }

        TaskState.WAITING_WIFI ->
            RowAction(Icons.Outlined.Wifi, "Waiting for Wi-Fi", Amber) { DownloadService.pause(context, task.id) }

        TaskState.PAUSED, TaskState.QUEUED ->
            RowAction(Icons.Outlined.PlayArrow, "Resume", Accent) { DownloadService.retry(context, task.id) }

        TaskState.FAILED -> {
            RowAction(Icons.Outlined.Refresh, "Retry", Accent) { DownloadService.retry(context, task.id) }
            RowAction(Icons.Outlined.Delete, "Remove", Muted) { Downloads.remove(task.id) }
        }

        TaskState.DONE, TaskState.CANCELED ->
            RowAction(Icons.Outlined.Delete, "Remove", Muted) { Downloads.remove(task.id) }
    }
}

@Composable
private fun RowAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(PanelHi)
            .border(1.dp, Hair, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(18.dp))
    }
}
