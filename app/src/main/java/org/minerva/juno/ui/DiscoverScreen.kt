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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.minerva.juno.app
import org.minerva.juno.catching
import org.minerva.juno.data.AppUpdater
import org.minerva.juno.data.Downloads
import org.minerva.juno.data.GameFilter
import org.minerva.juno.data.MinervaApi
import org.minerva.juno.data.SearchHit
import org.minerva.juno.data.Task
import org.minerva.juno.data.TaskState
import org.minerva.juno.data.humanBytes
import org.minerva.juno.ui.theme.Accent
import org.minerva.juno.ui.theme.Amber
import org.minerva.juno.ui.theme.Bg
import org.minerva.juno.ui.theme.Body
import org.minerva.juno.ui.theme.CardTitle
import org.minerva.juno.ui.theme.Display
import org.minerva.juno.ui.theme.Hair
import org.minerva.juno.ui.theme.Ink
import org.minerva.juno.ui.theme.Label
import org.minerva.juno.ui.theme.MonoSmall
import org.minerva.juno.ui.theme.Muted
import org.minerva.juno.ui.theme.Panel
import org.minerva.juno.ui.theme.PanelHi
import org.minerva.juno.ui.theme.Sage
import org.minerva.juno.ui.theme.Title
import org.minerva.juno.ui.theme.Wordmark
import org.minerva.juno.ui.theme.consoleColor

private const val SHELVES_SCHEMA = 2

private data class RowDef(val title: String, val query: String, val group: String? = null)

/** Curated shelves. Queries are the archive's popular ones, so they warm quickly. */
private val rowDefs = listOf(
    RowDef("Mario & Friends", "mario", "No-Intro"),
    RowDef("Sonic the Hedgehog", "sonic", "No-Intro"),
    RowDef("Pokémon", "pokemon", "No-Intro"),
    RowDef("The Legend of Zelda", "zelda", "No-Intro"),
    RowDef("Final Fantasy", "final fantasy", "Redump"),
    RowDef("Street Fighter", "street fighter", "Redump"),
)

private fun SearchHit.groupHint(): String =
    fullPath.trimStart('.', '/').substringBefore('/').ifBlank { "Archive" }

private fun isFlagshipCandidate(hit: SearchHit): Boolean {
    val n = hit.fileName.lowercase()
    return !n.contains("pirate") && !n.contains("[b]") &&
        !n.contains("(beta") && !n.contains("(proto") &&
        !n.contains("(demo") && !n.contains("unl)")
}

private fun pickFeatured(rows: Map<String, List<SearchHit>>): SearchHit? {
    val ordered = rowDefs.mapNotNull { rows[it.title] }.flatten()
    return ordered.firstOrNull {
        isFlagshipCandidate(it) && (it.fileName.contains("(USA", true) || it.fileName.contains("(World", true))
    }
        ?: ordered.firstOrNull(::isFlagshipCandidate)
        ?: ordered.firstOrNull()
        ?: rows.values.firstOrNull()?.firstOrNull()
}

class DiscoverState {
    val rows = mutableStateMapOf<String, List<SearchHit>>()
    var featured by mutableStateOf<SearchHit?>(null)
    var refreshing by mutableStateOf(false)
    var forceRefresh by mutableStateOf(0)
    var initialized by mutableStateOf(false)
    val listState = LazyListState()
    private val shelfStates = mutableMapOf<String, LazyListState>()

    fun shelfState(key: String): LazyListState = shelfStates.getOrPut(key) { LazyListState() }
}

@Composable
fun DiscoverScreen(
    state: DiscoverState = remember { DiscoverState() },
    availableUpdate: AppUpdater.ReleaseInfo? = null,
    onOpenUpdate: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    onOpenRom: (Long) -> Unit,
    onSearch: () -> Unit,
    onTransfers: () -> Unit,
) {
    val context = LocalContext.current
    val store = context.app.store
    val tasks by Downloads.tasks.collectAsStateWithLifecycle()
    val active = tasks.filter { it.state.isActive || it.state == TaskState.PAUSED }

    LaunchedEffect(state.forceRefresh) {
        if (state.initialized && state.forceRefresh == 0 && state.rows.isNotEmpty()) {
            return@LaunchedEffect
        }
        // Render whatever we saw last time immediately (filtered through GameFilter)…
        val cached = withContext(Dispatchers.IO) { store.loadShelves() }
        val age = System.currentTimeMillis() - store.shelvesRefreshedAt
        val schemaCurrent = store.shelvesSchema >= SHELVES_SCHEMA
        cached.forEach { (title, hits) ->
            val q = rowDefs.firstOrNull { it.title == title }?.query.orEmpty()
            val clean = GameFilter.filterAndRank(hits, q, allowExplicitGroup = true, distinctByTitle = true)
            if (clean.isNotEmpty()) state.rows[title] = clean
        }
        cached.values.flatten().forEach { MinervaApi.recentHits[it.id] = it }
        state.featured = pickFeatured(state.rows)

        val stale = !schemaCurrent ||
            cached.isEmpty() ||
            rowDefs.any { state.rows[it.title].isNullOrEmpty() } ||
            age > 6 * 60 * 60 * 1000L
        if (stale || state.forceRefresh > 0) {
            // …then refresh gently; the archive dislikes a stampede.
            state.refreshing = true
            val gate = Semaphore(2)
            coroutineScope {
                rowDefs.forEach { def ->
                    launch {
                        gate.withPermit {
                            val page = catching {
                                MinervaApi.searchGames(
                                    query = def.query,
                                    offset = 0,
                                    group = def.group,
                                    distinctByTitle = true,
                                )
                            }.getOrNull()
                            val shelf = page?.hits?.filter { it.fileName.length > 3 }?.take(20).orEmpty()
                            if (shelf.isNotEmpty()) {
                                state.rows[def.title] = shelf
                                withContext(Dispatchers.IO) { store.saveShelf(def.title, shelf) }
                            }
                        }
                    }
                }
            }
            state.featured = pickFeatured(state.rows)
            store.shelvesRefreshedAt = System.currentTimeMillis()
            store.shelvesSchema = SHELVES_SCHEMA
        }
        state.refreshing = false
        state.initialized = true
    }

    LazyColumn(state = state.listState, modifier = Modifier.fillMaxSize()) {
        item {
            Hero(
                hit = state.featured,
                refreshing = state.refreshing,
                onOpen = onOpenRom,
                onSearch = onSearch,
                onRefresh = { state.forceRefresh++ },
            )
        }

        if (availableUpdate != null) {
            item(key = "update-${availableUpdate.tag}") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Accent.copy(alpha = 0.14f))
                        .border(1.dp, Accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenUpdate)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Juno ${availableUpdate.tag} is available",
                            style = CardTitle.copy(fontSize = 13.sp),
                            color = Ink,
                        )
                        Text(
                            text = "Tap to view release and update",
                            style = Body.copy(fontSize = 11.5.sp),
                            color = Muted,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Bg.copy(alpha = 0.45f))
                            .clickable(onClick = onDismissUpdate),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Close, "Dismiss", tint = Muted, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }

        if (active.isNotEmpty()) {
            item { ShelfHeader("In Progress", onTransfers) }
            item {
                LazyRow(
                    state = state.shelfState("__continue__"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(active, key = { it.id }) { ContinueCard(it, onTransfers) }
                }
            }
        }

        rowDefs.forEach { def ->
            item(key = "h-${def.title}") { ShelfHeader(def.title, onSearch) }
            item(key = "r-${def.title}") {
                val shelf = state.rows[def.title]
                LazyRow(
                    state = state.shelfState(def.title),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (shelf == null) {
                        items(6) { PosterPlaceholder(Modifier.width(114.dp)) }
                    } else {
                        items(shelf, key = { it.id }) { hit ->
                            GameTile(
                                path = hit.fullPath,
                                console = hit.displayConsole,
                                group = hit.groupHint(),
                                modifier = Modifier
                                    .width(114.dp)
                                    .clickable { onOpenRom(hit.id) },
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
private fun Hero(
    hit: SearchHit?,
    refreshing: Boolean,
    onOpen: (Long) -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
) {
    val compact = LocalConfiguration.current.screenHeightDp < 520

    Box(Modifier.fillMaxWidth()) {
        if (hit != null) {
            BackdropArt(console = hit.displayConsole, fileName = hit.fileName, modifier = Modifier.matchParentSize())
        } else {
            Box(Modifier.matchParentSize().background(Panel))
        }

        // Warm espresso scrims so text feels crisp and grounded over artwork.
        Box(
            Modifier.matchParentSize().background(
                Brush.horizontalGradient(
                    0f to Bg.copy(alpha = 0.94f),
                    0.55f to Bg.copy(alpha = 0.68f),
                    1f to Bg.copy(alpha = 0.25f),
                )
            )
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to Bg.copy(alpha = 0.35f),
                    0.5f to Color.Transparent,
                    1f to Bg,
                )
            )
        )

        Column(Modifier.fillMaxWidth()) {
            // Top bar — warm Juno mark + circular refresh & search actions.
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Accent.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Accent))
                }
                Spacer(Modifier.width(8.dp))
                Text("Juno", style = Wordmark, color = Ink)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Bg.copy(alpha = 0.55f))
                        .border(1.dp, Hair, CircleShape)
                        .clickable(onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Refresh, "Refresh shelves", tint = Muted, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Bg.copy(alpha = 0.55f))
                        .border(1.dp, Hair, CircleShape)
                        .clickable(onClick = onSearch),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Search, "Search", tint = Ink, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.height(if (compact) 14.dp else 48.dp))

            if (hit != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 14.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Bg.copy(alpha = 0.65f))
                                .border(1.dp, Hair, RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(consoleColor(hit.displayConsole)))
                            Spacer(Modifier.width(6.dp))
                            Text(consoleBadge(hit.displayConsole), style = Label, color = Ink)
                        }
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Bg.copy(alpha = 0.65f))
                                .border(1.dp, Hair, RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(hit.groupHint(), style = Label, color = Muted)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = shortTitle(hit.fileName),
                        style = Display.copy(
                            fontSize = if (compact) 26.sp else 32.sp,
                            lineHeight = if (compact) 30.sp else 36.sp,
                        ),
                        color = Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    editionTags(hit.fileName)?.let { tags ->
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = tags,
                            style = Body.copy(fontSize = 12.sp),
                            color = Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("View Game", icon = Icons.Outlined.SportsEsports) { onOpen(hit.id) }
                        GhostButton("Browse All", icon = Icons.Outlined.Search) { onSearch() }
                    }
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (compact) 110.dp else 170.dp)
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text("Warming up your shelves…", style = CardTitle, color = Ink)
                    Spacer(Modifier.height(10.dp))
                    if (refreshing) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .width(180.dp)
                                .height(5.dp)
                                .clip(CircleShape),
                            color = Accent,
                            trackColor = PanelHi,
                            strokeCap = StrokeCap.Round,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfHeader(title: String, onMore: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = Title.copy(fontSize = 17.sp),
            color = Ink,
            modifier = Modifier.weight(1f),
        )
        Row(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onMore)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("See all", style = Label, color = Accent)
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Filled.ChevronRight, null, tint = Accent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun ContinueCard(task: Task, onClick: () -> Unit) {
    Row(
        Modifier
            .width(276.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Panel)
            .border(1.dp, Hair, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Poster(
            path = task.fullPath.ifBlank { task.fileName },
            console = task.fullPath.split('/').let { it.getOrNull(it.size - 2) },
            modifier = Modifier.width(42.dp),
            cornerRadius = 8.dp,
        )
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = shortTitle(task.fileName),
                style = CardTitle.copy(fontSize = 13.sp),
                color = Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = when (task.state) {
                    TaskState.DONE -> "Saved · ${humanBytes(task.size)}"
                    TaskState.PAUSED -> "Paused · ${(task.progress * 100).toInt()}%"
                    else -> "${(task.progress * 100).toInt()}% · ${humanBytes(task.rate)}/s"
                },
                style = Label.copy(fontSize = 11.sp),
                color = when (task.state) {
                    TaskState.DONE -> Sage
                    TaskState.PAUSED -> Amber
                    else -> Accent
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { task.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape),
                color = if (task.state == TaskState.PAUSED) Amber else Accent,
                trackColor = PanelHi,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}
