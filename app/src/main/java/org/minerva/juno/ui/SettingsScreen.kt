package org.minerva.juno.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.LibTorrent
import org.minerva.juno.app
import org.minerva.juno.data.Downloads
import org.minerva.juno.data.EmuCard
import org.minerva.juno.data.TaskState
import org.minerva.juno.ui.theme.Accent
import org.minerva.juno.ui.theme.Amber
import org.minerva.juno.ui.theme.Body
import org.minerva.juno.ui.theme.CardTitle
import org.minerva.juno.ui.theme.Display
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

@Composable
fun SettingsScreen(
    state: SettingsState = remember { SettingsState() },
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

            // 5. About
            SoftCard {
                CardSectionHeader(
                    icon = Icons.Outlined.Info,
                    tint = Muted,
                    title = "About",
                )
                Spacer(Modifier.height(10.dp))
                Text("Juno 0.1.0", style = CardTitle, color = Ink)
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
