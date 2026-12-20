package org.minerva.juno.ui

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull
import org.minerva.juno.catching
import org.minerva.juno.data.GameFilter
import org.minerva.juno.data.MinervaApi
import org.minerva.juno.data.RomDetail
import org.minerva.juno.data.SearchHit
import org.minerva.juno.data.humanBytes
import org.minerva.juno.readable
import org.minerva.juno.ui.theme.Accent
import org.minerva.juno.ui.theme.Amber
import org.minerva.juno.ui.theme.Archivo
import org.minerva.juno.ui.theme.Bg
import org.minerva.juno.ui.theme.Body
import org.minerva.juno.ui.theme.CardTitle
import org.minerva.juno.ui.theme.Display
import org.minerva.juno.ui.theme.Err
import org.minerva.juno.ui.theme.Hair
import org.minerva.juno.ui.theme.Ink
import org.minerva.juno.ui.theme.Label
import org.minerva.juno.ui.theme.MonoSmall
import org.minerva.juno.ui.theme.Muted
import org.minerva.juno.ui.theme.OnAccent
import org.minerva.juno.ui.theme.Panel
import org.minerva.juno.ui.theme.PanelHi
import org.minerva.juno.ui.theme.Sage
import org.minerva.juno.ui.theme.Title
import org.minerva.juno.ui.theme.consoleColor

@Composable
fun DetailScreen(
    romId: Long,
    destinationLabel: String?,
    onBack: () -> Unit,
    onChooseDestination: () -> Unit,
    onDownload: (RomDetail) -> Unit,
    onOpenRom: (Long) -> Unit,
    /** When auto-routing is on, the console folder the ROM will land in. */
    autoTarget: (RomDetail) -> String? = { null },
) {
    var detail by remember { mutableStateOf<RomDetail?>(null) }
    var similar by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmLarge by remember { mutableStateOf(false) }
    var confirmSmall by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var stale by remember { mutableStateOf(false) }

    LaunchedEffect(romId, reload) {
        detail = null
        stale = false
        similar = emptyList()
        catching {
            withTimeoutOrNull(30_000) { MinervaApi.detail(romId) }
        }.onSuccess { rom ->
            if (rom == null) {
                // The record page is the archive's fragile part; fall back to
                // what search already told us — the download still works.
                val hit = MinervaApi.recentHits[romId]
                if (hit != null) {
                    detail = MinervaApi.partialDetail(hit)
                    stale = true
                } else {
                    error = "The archive didn't answer in time — it gets slow when busy."
                }
                return@onSuccess
            }
            detail = rom
            val words = rom.fileName
                .substringBefore(" (")
                .replace(Regex("[^A-Za-z0-9 ]"), " ")
                .split(' ')
                .filter { it.length > 2 }
                .take(2)
                .joinToString(" ")
            if (words.length >= 3) {
                similar = catching {
                    MinervaApi.searchGames(
                        query = words,
                        offset = 0,
                        group = rom.group,
                        console = rom.console,
                        distinctByTitle = true,
                    ).hits
                }.getOrDefault(emptyList()).filter { it.id != rom.id }.take(18)
            }
        }.onFailure {
            val hit = MinervaApi.recentHits[romId]
            if (hit != null) {
                detail = MinervaApi.partialDetail(hit)
                stale = true
            } else {
                error = it.readable("Could not read this game's record")
            }
        }
    }

    val rom = detail
    if (rom == null) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                BackButton(onBack)
            }
            if (error != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EmptyState(
                        icon = Icons.Outlined.WarningAmber,
                        title = "Couldn't open game",
                        body = error!!,
                    )
                    GhostButton("Try again") { error = null; reload++ }
                    Spacer(Modifier.height(20.dp))
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(top = 84.dp, start = 32.dp, end = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.width(180.dp).height(5.dp).clip(CircleShape),
                        color = Accent,
                        trackColor = PanelHi,
                        strokeCap = StrokeCap.Round,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("Opening game details…", style = CardTitle, color = Ink)
                }
            }
        }
        return
    }

    var showHashes by remember { mutableStateOf(false) }
    val minExpected = remember(rom.console, rom.fullPath) {
        GameFilter.minExpectedBytes(rom.console, rom.fullPath)
    }
    val suspiciouslySmall = rom.size > 0L && rom.size < minExpected
    LaunchedEffect(rom.id, suspiciouslySmall) {
        if (suspiciouslySmall) GameFilter.rejectSmallId(rom.id)
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item { TitleHero(rom, onBack) }

        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (stale) {
                    RecordNotice { reload++ }
                    Spacer(Modifier.height(14.dp))
                }

                if (suspiciouslySmall) {
                    SmallFileNotice(
                        actualSize = rom.size,
                        minExpected = minExpected,
                        consoleLabel = consoleBadge(rom.console),
                    )
                    Spacer(Modifier.height(14.dp))
                }

                // Where this ROM would land right now (card routing or manual).
                val routed = autoTarget(rom)
                val ready = routed != null || destinationLabel != null

                // Primary Download CTA
                val getLabel = when {
                    !ready -> "Choose a save folder"
                    rom.size > 0 -> "Download · ${humanBytes(rom.size)}"
                    else -> "Download Game"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .then(
                            if (!ready) {
                                Modifier
                                    .background(Accent.copy(alpha = 0.15f))
                                    .border(1.dp, Accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            } else {
                                Modifier.background(Accent)
                            }
                        )
                        .clickable {
                            if (!ready) onChooseDestination()
                            else if (suspiciouslySmall) confirmSmall = true
                            else if (rom.size > 2L * 1024 * 1024 * 1024) confirmLarge = true
                            else onDownload(rom)
                        }
                        .padding(vertical = 15.dp, horizontal = 18.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (!ready) Icons.Outlined.FolderOpen else Icons.Outlined.Download,
                        contentDescription = null,
                        tint = if (!ready) Accent else OnAccent,
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = getLabel,
                        fontFamily = Archivo,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = if (!ready) Accent else OnAccent,
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Save-to destination card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Panel)
                        .border(1.dp, Hair, RoundedCornerShape(14.dp))
                        .clickable(onClick = onChooseDestination)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(PanelHi),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = if (routed != null) Sage else Accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Saves to", style = Label.copy(fontSize = 11.sp), color = Muted)
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = routed ?: destinationLabel ?: "No folder chosen yet",
                            style = CardTitle,
                            color = if (routed != null) Sage else Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Accent.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text("Change", style = Label.copy(fontSize = 11.5.sp), color = Accent)
                    }
                }

                Spacer(Modifier.height(22.dp))

                // Friendly Game Details SoftCard
                Text("Game Details", style = Title.copy(fontSize = 16.sp), color = Ink)
                Spacer(Modifier.height(10.dp))

                val infoRows = buildList {
                    rom.group?.let { add("Collection" to it) }
                    rom.console?.let { add("Console" to it) }
                    rom.region?.let { add("Region" to it) }
                    rom.manufacturer?.let { add("Publisher" to it) }
                    if (rom.size > 0) add("File size" to humanBytes(rom.size))
                    if (rom.fileName.isNotBlank()) add("File" to rom.fileName)
                }
                val hashRows = buildList {
                    rom.crc32?.let { add("CRC32" to it.uppercase()) }
                    rom.md5?.let { add("MD5" to it) }
                    rom.sha1?.let { add("SHA-1" to it) }
                }

                SoftCard {
                    infoRows.forEachIndexed { idx, (label, value) ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = label,
                                style = Label,
                                color = Muted,
                                modifier = Modifier.width(96.dp).padding(top = 1.dp),
                            )
                            Text(
                                text = value,
                                style = Body,
                                color = Ink,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (idx < infoRows.lastIndex || hashRows.isNotEmpty()) {
                            HairLine()
                        }
                    }

                    if (hashRows.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showHashes = !showHashes }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Verification hashes",
                                style = Label,
                                color = Accent,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = if (showHashes) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                contentDescription = if (showHashes) "Hide hashes" else "Show hashes",
                                tint = Accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (showHashes) {
                            hashRows.forEachIndexed { idx, (label, value) ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = label,
                                        style = Label,
                                        color = Muted,
                                        modifier = Modifier.width(96.dp),
                                    )
                                    Text(
                                        text = value,
                                        style = MonoSmall,
                                        color = Ink,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (idx < hashRows.lastIndex) HairLine()
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VerifiedUser,
                        contentDescription = null,
                        tint = Sage,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Juno pulls just this game from the collection and checks its checksum before saving.",
                        style = Body.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                        color = Muted,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        if (similar.isNotEmpty()) {
            item {
                Text(
                    text = "More like this",
                    style = Title.copy(fontSize = 17.sp),
                    color = Ink,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 12.dp),
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(similar, key = { it.id }) { hit ->
                        GameTile(
                            path = hit.fullPath,
                            console = hit.displayConsole,
                            group = hit.fullPath.trimStart('.', '/').substringBefore("/").ifBlank { null },
                            modifier = Modifier
                                .width(114.dp)
                                .clickable { onOpenRom(hit.id) },
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(28.dp)) }
    }

    if (confirmSmall) {
        AlertDialog(
            onDismissRequest = { confirmSmall = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = Panel,
            titleContentColor = Ink,
            textContentColor = Muted,
            title = {
                Text("Unusually small file (${humanBytes(rom.size)})", style = Title, color = Ink)
            },
            text = {
                Text(
                    "Typical ${consoleBadge(rom.console)} games are at least ${humanBytes(minExpected)}. " +
                        "This file may be a disc key, patch, or metadata stub instead of a playable game. Download anyway?",
                    style = Body,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmSmall = false; onDownload(rom) }) {
                    Text("Download anyway", style = Label, color = Err)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmSmall = false }) {
                    Text("Cancel", style = Label, color = Muted)
                }
            },
        )
    }

    if (confirmLarge) {
        AlertDialog(
            onDismissRequest = { confirmLarge = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = Panel,
            titleContentColor = Ink,
            textContentColor = Muted,
            title = {
                Text("Large download (over 2 GB)", style = Title, color = Ink)
            },
            text = {
                Text(
                    "Make sure you have enough free space before starting.",
                    style = Body,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmLarge = false; onDownload(rom) }) {
                    Text("Download", style = Label, color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLarge = false }) {
                    Text("Cancel", style = Label, color = Muted)
                }
            },
        )
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Bg.copy(alpha = 0.65f))
            .border(1.dp, Hair, CircleShape)
            .clickable(onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Ink, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SmallFileNotice(actualSize: Long, minExpected: Long, consoleLabel: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Err.copy(alpha = 0.13f))
            .border(1.dp, Err.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Outlined.WarningAmber,
            contentDescription = null,
            tint = Err,
            modifier = Modifier.size(18.dp).padding(top = 1.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = "Unusually small file (${humanBytes(actualSize)}) — typical $consoleLabel games are at least " +
                "${humanBytes(minExpected)}. This looks like a key, patch, or stub rather than the full game.",
            style = Body.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = Err,
        )
    }
}

@Composable
private fun RecordNotice(onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Amber.copy(alpha = 0.12f))
            .border(1.dp, Amber.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(14.dp),
    ) {
        Text(
            text = "Showing cached search info because the record page didn't respond. Downloads still verify using torrent piece hashes.",
            style = Body.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            color = Amber,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Try again",
            style = Label,
            color = Accent,
            modifier = Modifier.clickable(onClick = onRetry),
        )
    }
}

@Composable
private fun TitleHero(rom: RomDetail, onBack: () -> Unit) {
    val compact = LocalConfiguration.current.screenHeightDp < 520

    Box(Modifier.fillMaxWidth()) {
        BackdropArt(console = rom.console, fileName = rom.fileName, modifier = Modifier.matchParentSize())
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to Bg.copy(alpha = 0.45f),
                    0.45f to Bg.copy(alpha = 0.25f),
                    1f to Bg,
                )
            )
        )
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                BackButton(onBack)
            }
            Spacer(Modifier.height(if (compact) 12.dp else 44.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Bg.copy(alpha = 0.65f))
                        .border(1.dp, Hair, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(consoleColor(rom.console)))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = buildString {
                            append(consoleBadge(rom.console))
                            rom.region?.let { append(" · ").append(it) }
                        },
                        style = Label,
                        color = Ink,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = shortTitle(rom.fileName),
                    style = Display.copy(
                        fontSize = if (compact) 25.sp else 29.sp,
                        lineHeight = if (compact) 29.sp else 33.sp,
                    ),
                    color = Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                editionTags(rom.fileName)?.let { tags ->
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = tags,
                        style = Body.copy(fontSize = 12.5.sp),
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (rom.size > 0) TagChip(humanBytes(rom.size))
                    rom.group?.let { TagChip(it) }
                }
            }
        }
    }
}
