package org.minerva.juno.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.LibTorrent
import org.minerva.juno.BuildConfig
import org.minerva.juno.app
import org.minerva.juno.catching
import org.minerva.juno.data.AppUpdater
import org.minerva.juno.data.Downloads
import org.minerva.juno.data.EmuCard
import org.minerva.juno.data.TaskState
import org.minerva.juno.data.humanBytes
import org.minerva.juno.readable
import org.minerva.juno.ui.theme.Accent
import org.minerva.juno.ui.theme.Amber
import org.minerva.juno.ui.theme.Body
import org.minerva.juno.ui.theme.CardTitle
import org.minerva.juno.ui.theme.Display
import org.minerva.juno.ui.theme.Err
import org.minerva.juno.ui.theme.Hair
import org.minerva.juno.ui.theme.HairStrong
import org.minerva.juno.ui.theme.Ink
import org.minerva.juno.ui.theme.Label
import org.minerva.juno.ui.theme.Mono
import org.minerva.juno.ui.theme.MonoSmall
import org.minerva.juno.ui.theme.Muted
import org.minerva.juno.ui.theme.OnAccent
import org.minerva.juno.ui.theme.PanelHi
import org.minerva.juno.ui.theme.Sage
import org.minerva.juno.ui.theme.Title

class SettingsState {
    val scrollState = ScrollState(0)
    var card by mutableStateOf<EmuCard.Card?>(null)
    var scanned by mutableStateOf(false)
    var scanning by mutableStateOf(false)
    var granted by mutableStateOf(false)
}

class UpdateState {
    var checking by mutableStateOf(false)
    var latest by mutableStateOf<AppUpdater.ReleaseInfo?>(null)
    var updateAvailable by mutableStateOf(false)
    var downloading by mutableStateOf(false)
    var downloadedBytes by mutableStateOf(0L)
    var totalBytes by mutableStateOf(0L)
    var readyApk by mutableStateOf<java.io.File?>(null)
    var awaitingInstallPermission by mutableStateOf(false)
    var statusMessage by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var bannerDismissedTag by mutableStateOf<String?>(null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: SettingsState = remember { SettingsState() },
    updateState: UpdateState = remember { UpdateState() },
    destinationLabel: String? = null,
    onChooseDestination: () -> Unit,
    onGrantCardAccess: () -> Unit = {},
    onGrantAllFiles: () -> Unit = {},
) {
    val context = LocalContext.current
    val store = context.app.store
    var wifiOnly by remember { mutableStateOf(store.wifiOnly) }
    var limit by remember { mutableStateOf(store.limitKbps) }
    var autoRoute by remember { mutableStateOf(store.autoRoute) }
    var allFiles by remember { mutableStateOf(EmuCard.hasAllFiles()) }

    val scope = rememberCoroutineScope()
    fun scan() {
        state.scanning = true
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                EmuCard.detect(context)
            }
            if (found != null) {
                store.saveCard(found)
                // Ask for write access to the card root so we can create folders later.
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        Uri.parse(found.treeUri),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
                state.card = found
                state.granted = EmuCard.hasWriteGrant(context, found.treeUri)
                allFiles = EmuCard.hasAllFiles()
            } else {
                store.clearCard()
                state.card = null
                state.granted = false
            }
            state.scanning = false
            state.scanned = true
        }
    }

    LaunchedEffect(Unit) {
        if (!state.scanned) scan()
    }

    // Re-check permissions when returning from the system Settings screen.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                allFiles = EmuCard.hasAllFiles()
                state.card?.let { state.granted = EmuCard.hasWriteGrant(context, it.treeUri) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = OnAccent,
        checkedTrackColor = Accent,
        checkedBorderColor = Accent,
        uncheckedThumbColor = Muted,
        uncheckedTrackColor = PanelHi,
        uncheckedBorderColor = HairStrong,
    )

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(state.scrollState)
            .statusBarsPadding()
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text("Settings", style = Display.copy(fontSize = 26.sp, lineHeight = 30.sp), color = Ink)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Where your games go and how Juno downloads them",
                style = Body.copy(fontSize = 13.sp),
                color = Muted,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Save Folder
            SoftCard {
                CardSectionHeader(
                    icon = Icons.Outlined.FolderOpen,
                    tint = Accent,
                    title = "Save Folder",
                )
                Spacer(Modifier.height(12.dp))
                val shownDest = destinationLabel ?: store.destLabel
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(PanelHi)
                        .border(1.dp, Hair, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = shownDest ?: "No folder chosen yet",
                        style = if (shownDest != null) Mono else Body,
                        color = if (shownDest != null) Ink else Muted,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Browse internal storage or your SD card to pick or create any folder for downloads.",
                    style = Body.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                    color = Muted,
                )
                Spacer(Modifier.height(12.dp))
                GhostButton(
                    text = if (shownDest == null) "Choose a folder" else "Change folder",
                    icon = Icons.Outlined.FolderOpen,
                ) { onChooseDestination() }
            }

            // 2. SD Card Auto-Sort
            SoftCard {
                CardSectionHeader(
                    icon = Icons.Outlined.SdCard,
                    tint = Amber,
                    title = "SD Card Auto-Sort",
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto-sort to SD card", style = CardTitle, color = Ink)
                        Text(
                            text = "Put each game straight into its console folder",
                            style = Body.copy(fontSize = 12.5.sp),
                            color = Muted,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = autoRoute,
                        onCheckedChange = { autoRoute = it; store.autoRoute = it },
                        colors = switchColors,
                    )
                }

                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(PanelHi)
                        .border(1.dp, Hair, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    when {
                        state.scanning -> Text(
                            text = "Looking for an emulation card…",
                            style = Body.copy(fontSize = 13.sp),
                            color = Muted,
                        )
                        state.card != null -> {
                            val c = state.card!!
                            Text("${c.distro} · ${c.volume}", style = CardTitle, color = Sage)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "${c.folders.size} console folders found" +
                                    if (c.romsPrefix.isNotBlank()) " under /${c.romsPrefix}" else " at the card root",
                                style = Body.copy(fontSize = 12.5.sp),
                                color = Muted,
                            )
                        }
                        else -> {
                            Text("No emulation card detected", style = CardTitle, color = Ink)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "Insert a Rocknix, JELOS, ArkOS or Batocera card and rescan. " +
                                    "Until then, files go to your save folder above.",
                                style = Body.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                                color = Muted,
                            )
                        }
                    }
                }

                if (state.card != null) {
                    Spacer(Modifier.height(10.dp))
                    if (allFiles || state.granted) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                tint = Sage,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = if (allFiles) "Files access granted — ready to auto-sort"
                                else "Write access granted — ready to auto-sort",
                                style = Label,
                                color = Sage,
                            )
                        }
                    } else {
                        Text(
                            text = "Emulators read ROMs from the card root, and Android restricts folder grants there. " +
                                "Give Juno All-files access so it can sort games automatically.",
                            style = Body.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                            color = Muted,
                        )
                        Spacer(Modifier.height(10.dp))
                        PrimaryButton("Grant files access") { onGrantAllFiles() }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Or grant the roms folder instead (only works if an emulator reads it)",
                            style = Body.copy(fontSize = 12.sp),
                            color = Muted,
                        )
                        Spacer(Modifier.height(8.dp))
                        GhostButton("Grant roms folder") { onGrantCardAccess() }
                    }
                }

                Spacer(Modifier.height(12.dp))
                GhostButton("Rescan", icon = Icons.Outlined.Refresh) { scan() }
            }

            // 3. Transfers
            SoftCard {
                CardSectionHeader(
                    icon = Icons.Outlined.SwapVert,
                    tint = Accent,
                    title = "Transfers",
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Wi-Fi only", style = CardTitle, color = Ink)
                        Text(
                            text = "Wait for Wi-Fi before downloading",
                            style = Body.copy(fontSize = 12.5.sp),
                            color = Muted,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = wifiOnly,
                        onCheckedChange = { wifiOnly = it; store.wifiOnly = it },
                        colors = switchColors,
                    )
                }

                Spacer(Modifier.height(14.dp))
                HairLine()
                Spacer(Modifier.height(14.dp))

                Text(
                    text = if (limit == 0) "Unlimited speed" else "Limit · $limit KB/s",
                    style = CardTitle,
                    color = Ink,
                )
                Text(
                    text = "Keep bandwidth gentle when sharing a connection",
                    style = Body.copy(fontSize = 12.5.sp),
                    color = Muted,
                )
                Spacer(Modifier.height(4.dp))
                Slider(
                    value = limit.toFloat(),
                    onValueChange = { limit = it.toInt() },
                    onValueChangeFinished = { store.limitKbps = limit },
                    valueRange = 0f..8000f,
                    steps = 15,
                    colors = SliderDefaults.colors(
                        thumbColor = Accent,
                        activeTrackColor = Accent,
                        inactiveTrackColor = PanelHi,
                    ),
                )
            }

            // 4. Library
            SoftCard {
                CardSectionHeader(
                    icon = Icons.Outlined.DeleteSweep,
                    tint = Muted,
                    title = "Library",
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Clear finished or cancelled downloads from the list",
                    style = Body.copy(fontSize = 12.5.sp),
                    color = Muted,
                )
                Spacer(Modifier.height(12.dp))
                GhostButton("Clear finished downloads", icon = Icons.Outlined.DeleteSweep) {
                    Downloads.current()
                        .filter { it.state == TaskState.DONE || it.state == TaskState.CANCELED }
                        .forEach { Downloads.remove(it.id) }
                }
            }

            // 5. Updates (OTA)
            SoftCard {
                CardSectionHeader(
                    icon = Icons.Outlined.SystemUpdate,
                    tint = Accent,
                    title = "Updates",
                )
                Spacer(Modifier.height(12.dp))

                fun triggerInstall(apk: java.io.File) {
                    if (AppUpdater.canInstallPackages(context)) {
                        updateState.awaitingInstallPermission = false
                        runCatching { AppUpdater.installApk(context, apk) }
                            .onFailure { updateState.error = it.readable("Could not launch installer") }
                    } else {
                        updateState.awaitingInstallPermission = true
                        updateState.statusMessage = "Allow installing apps from Juno, then return to finish"
                        AppUpdater.openInstallPermissionSettings(context)
                    }
                }

                fun checkForUpdate() {
                    if (updateState.checking || updateState.downloading) return
                    updateState.checking = true
                    updateState.error = null
                    updateState.statusMessage = null
                    scope.launch {
                        catching { AppUpdater.checkLatest() }
                            .onSuccess { info ->
                                updateState.latest = info
                                val newer = AppUpdater.isNewer(info.version)
                                updateState.updateAvailable = newer
                                if (!newer) {
                                    updateState.readyApk = null
                                    updateState.statusMessage = "You're on the latest version (v${BuildConfig.VERSION_NAME})"
                                }
                            }
                            .onFailure { updateState.error = it.readable("Couldn't check for updates") }
                        updateState.checking = false
                    }
                }

                fun startDownload(info: AppUpdater.ReleaseInfo) {
                    if (updateState.downloading) return
                    updateState.downloading = true
                    updateState.error = null
                    updateState.statusMessage = null
                    updateState.downloadedBytes = 0L
                    updateState.totalBytes = info.apkSize
                    scope.launch {
                        catching {
                            AppUpdater.downloadApk(context, info) { done, total ->
                                updateState.downloadedBytes = done
                                updateState.totalBytes = total
                            }
                        }
                            .onSuccess { apk ->
                                updateState.readyApk = apk
                                updateState.downloading = false
                                triggerInstall(apk)
                            }
                            .onFailure {
                                updateState.downloading = false
                                updateState.error = it.readable("Update download failed")
                            }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(PanelHi)
                        .border(1.dp, Hair, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Text(
                        text = "Installed · v${BuildConfig.VERSION_NAME}",
                        style = CardTitle,
                        color = Ink,
                    )
                    Spacer(Modifier.height(4.dp))
                    val rel = updateState.latest
                    when {
                        updateState.downloading -> {
                            val pct = if (updateState.totalBytes > 0L) {
                                (updateState.downloadedBytes.toFloat() / updateState.totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            Text(
                                text = "Downloading ${rel?.tag ?: "update"}… ${(pct * 100).toInt()}%",
                                style = Label,
                                color = Accent,
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { pct },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                color = Accent,
                                trackColor = Hair,
                                strokeCap = StrokeCap.Round,
                                gapSize = 0.dp,
                                drawStopIndicator = {},
                            )
                            if (updateState.totalBytes > 0L) {
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = "${humanBytes(updateState.downloadedBytes)} / ${humanBytes(updateState.totalBytes)}",
                                    style = MonoSmall,
                                    color = Muted,
                                )
                            }
                        }
                        updateState.readyApk != null -> Text(
                            text = "${rel?.tag ?: "Update"} downloaded & verified — ready to install",
                            style = Label,
                            color = Sage,
                        )
                        updateState.updateAvailable && rel != null -> {
                            Text(
                                text = buildString {
                                    append("Update available · ${rel.tag}")
                                    if (rel.apkSize > 0L) append(" (${humanBytes(rel.apkSize)})")
                                },
                                style = Label,
                                color = Accent,
                            )
                            if (rel.notes.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = rel.notes,
                                    style = Body.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                    color = Muted,
                                    maxLines = 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        updateState.checking -> Text(
                            text = "Checking GitHub Releases…",
                            style = Body.copy(fontSize = 12.5.sp),
                            color = Muted,
                        )
                        updateState.error != null -> Text(
                            text = updateState.error!!,
                            style = Body.copy(fontSize = 12.5.sp),
                            color = Err,
                        )
                        updateState.statusMessage != null -> Text(
                            text = updateState.statusMessage!!,
                            style = Label,
                            color = Sage,
                        )
                        else -> Text(
                            text = "Checks ${AppUpdater.REPO} releases on GitHub for new APKs.",
                            style = Body.copy(fontSize = 12.5.sp),
                            color = Muted,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val apk = updateState.readyApk
                    val rel = updateState.latest
                    when {
                        apk != null -> PrimaryButton("Install update", icon = Icons.Outlined.Download) {
                            triggerInstall(apk)
                        }
                        updateState.updateAvailable && rel?.apkUrl != null && !updateState.downloading -> {
                            PrimaryButton("Download & Install", icon = Icons.Outlined.Download) {
                                startDownload(rel)
                            }
                        }
                    }
                    if (!updateState.downloading) {
                        GhostButton(
                            text = if (updateState.checking) "Checking…" else "Check for updates",
                            icon = Icons.Outlined.Refresh,
                        ) { checkForUpdate() }
                    }
                    GhostButton("Latest release", icon = Icons.Outlined.OpenInNew) {
                        AppUpdater.openReleasePage(context, rel?.htmlUrl ?: AppUpdater.LATEST_RELEASE_URL)
                    }
                }
            }

            // 6. About
            SoftCard {
                CardSectionHeader(
                    icon = Icons.Outlined.Info,
                    tint = Muted,
                    title = "About",
                )
                Spacer(Modifier.height(10.dp))
                Text("Juno ${BuildConfig.VERSION_NAME}", style = CardTitle, color = Ink)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "A cozy handheld client for the MiNERVA Archive. Juno pulls individual games from " +
                        "collection torrents and checks MD5 hashes before saving them to your library.",
                    style = Body.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                    color = Muted,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "libtorrent ${runCatching { LibTorrent.version() }.getOrDefault("—")} · minerva-archive.org",
                    style = MonoSmall,
                    color = Muted,
                )
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun CardSectionHeader(
    icon: ImageVector,
    tint: Color,
    title: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(text = title, style = Title.copy(fontSize = 15.5.sp), color = Ink)
    }
}
