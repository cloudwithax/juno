package org.minerva.juno.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.minerva.juno.catching
import org.minerva.juno.data.Filters
import org.minerva.juno.data.GameFilter
import org.minerva.juno.data.MinervaApi
import org.minerva.juno.data.SearchHit
import org.minerva.juno.readable
import org.minerva.juno.ui.theme.Accent
import org.minerva.juno.ui.theme.Body
import org.minerva.juno.ui.theme.CardTitle
import org.minerva.juno.ui.theme.Hair
import org.minerva.juno.ui.theme.HairStrong
import org.minerva.juno.ui.theme.Ink
import org.minerva.juno.ui.theme.Label
import org.minerva.juno.ui.theme.Muted
import org.minerva.juno.ui.theme.Panel
import org.minerva.juno.ui.theme.PanelHi
import org.minerva.juno.ui.theme.Title

private val suggestions = listOf(
    "Mario", "Zelda", "Sonic", "Pokémon", "Final Fantasy",
    "Metroid", "Castlevania", "Street Fighter", "Chrono Trigger", "Tetris",
)

class SearchState {
    var query by mutableStateOf("")
    var filters by mutableStateOf(Filters())
    var filtersLoaded by mutableStateOf(false)
    var group by mutableStateOf<String?>(null)
    var console by mutableStateOf<String?>(null)
    var region by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<SearchHit>>(emptyList())
    var offset by mutableStateOf(0)
    var nextOffset by mutableStateOf(0)
    var hasMore by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var showFilters by mutableStateOf(false)
    var lastSearchKey by mutableStateOf<String?>(null)
    val gridState = LazyGridState()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    state: SearchState = remember { SearchState() },
    onOpenRom: (Long) -> Unit,
) {
    val focus = LocalFocusManager.current

    LaunchedEffect(Unit) {
        if (!state.filtersLoaded) {
            catching { MinervaApi.filters() }.onSuccess {
                state.filters = it
                state.filtersLoaded = true
            }
        }
    }

    LaunchedEffect(state.query, state.group, state.console, state.region, state.offset) {
        val q = state.query.trim()
        val key = "$q|${state.group}|${state.console}|${state.region}|${state.offset}"
        if (key == state.lastSearchKey) return@LaunchedEffect

        state.error = null
        if (q.length < 3) {
            state.results = emptyList()
            state.hasMore = false
            state.nextOffset = 0
            state.loading = false
            state.lastSearchKey = key
            return@LaunchedEffect
        }
        state.loading = true
        delay(300)
        catching { MinervaApi.searchGames(q, state.offset, state.group, state.console, state.region) }
            .onSuccess { page ->
                state.results = if (state.offset == 0) {
                    page.hits
                } else {
                    (state.results + page.hits).distinctBy { it.id }
                }
                state.hasMore = page.hasMore
                state.nextOffset = page.nextOffset
                state.lastSearchKey = key
            }
            .onFailure { state.error = it.readable("Search failed") }
        state.loading = false
    }

    val activeFilterCount = listOfNotNull(state.group, state.console, state.region).size

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // Rounded search bar + filter pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Panel)
                    .border(
                        1.dp,
                        if (state.query.isNotEmpty()) Accent.copy(alpha = 0.55f) else HairStrong,
                        RoundedCornerShape(16.dp),
                    )
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = if (state.query.isNotEmpty()) Accent else Muted,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.query.isEmpty()) {
                        Text(
                            text = "Search games, consoles…",
                            style = Body,
                            color = Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = state.query,
                        onValueChange = { state.query = it; state.offset = 0 },
                        singleLine = true,
                        textStyle = Body.copy(color = Ink, fontSize = 14.5.sp),
                        cursorBrush = SolidColor(Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.query.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(PanelHi)
                            .clickable {
                                state.query = ""
                                state.offset = 0
                                state.results = emptyList()
                                state.lastSearchKey = null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Close, "Clear", tint = Muted, modifier = Modifier.size(15.dp))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (activeFilterCount > 0) Accent.copy(alpha = 0.18f) else Panel)
                    .border(
                        1.dp,
                        if (activeFilterCount > 0) Accent.copy(alpha = 0.5f) else HairStrong,
                        RoundedCornerShape(16.dp),
                    )
                    .clickable { state.showFilters = true }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "Filters",
                    tint = if (activeFilterCount > 0) Accent else Ink,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (activeFilterCount > 0) "Filters ($activeFilterCount)" else "Filters",
                    style = Label,
                    color = if (activeFilterCount > 0) Accent else Ink,
                )
            }
        }

        val activeFilters = buildList {
            state.group?.let { add("Collection · $it" to { state.group = null; state.offset = 0 }) }
            state.console?.let { add(consoleBadge(it) to { state.console = null; state.offset = 0 }) }
            state.region?.let { add("Region · $it" to { state.region = null; state.offset = 0 }) }
        }
        if (activeFilters.isNotEmpty()) {
            FlowRow(
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                activeFilters.forEach { (label, clear) ->
                    TagChip(text = "$label  ×", selected = true, onClick = clear)
                }
            }
        }

        val visibleResults = state.results.filterNot { GameFilter.isRejectedSmall(it.id) }

        Box(Modifier.fillMaxSize()) {
            when {
                state.query.isBlank() -> Suggestions { state.query = it; state.offset = 0 }
                state.query.length < 3 -> EmptyState(
                    icon = Icons.Outlined.Search,
                    title = "Keep typing…",
                    body = "Enter at least 3 letters to search the library.",
                )
                state.loading && visibleResults.isEmpty() -> Column(
                    Modifier.fillMaxSize().padding(top = 64.dp, start = 32.dp, end = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.width(180.dp).height(5.dp).clip(CircleShape),
                        color = Accent,
                        trackColor = PanelHi,
                        strokeCap = StrokeCap.Round,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("Looking through the library…", style = CardTitle, color = Ink)
                    Spacer(Modifier.height(4.dp))
                    Text("The archive can take a moment when busy", style = Body, color = Muted)
                }
                state.error != null -> EmptyState(
                    icon = Icons.Outlined.WarningAmber,
                    title = "Couldn't search right now",
                    body = state.error!!,
                )
                visibleResults.isEmpty() -> EmptyState(
                    icon = Icons.Outlined.Search,
                    title = "No games found",
                    body = "Try another title or clear a filter.",
                )
                else -> LazyVerticalGrid(
                    state = state.gridState,
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(visibleResults, key = { it.id }) { hit ->
                        GameTile(
                            path = hit.fullPath,
                            console = hit.displayConsole,
                            group = hit.fullPath.trimStart('.', '/').substringBefore("/"),
                            modifier = Modifier.clickable { onOpenRom(hit.id) },
                        )
                    }
                    if (state.hasMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                                GhostButton(if (state.loading) "Loading…" else "Load more games") {
                                    state.offset = state.nextOffset
                                }
                            }
                        }
                    }
                }
            }

            if (state.loading && visibleResults.isNotEmpty()) {
                CircularProgressIndicator(
                    color = Accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(14.dp)
                        .size(18.dp),
                )
            }
        }
    }

    if (state.showFilters) {
        FilterDialog(
            filters = state.filters,
            group = state.group,
            console = state.console,
            region = state.region,
            onApply = { g, c, r ->
                state.group = g
                state.console = c
                state.region = r
                state.offset = 0
                state.showFilters = false
            },
            onDismiss = { state.showFilters = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(onPick: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
        Text("Popular searches", style = Title.copy(fontSize = 16.sp), color = Ink)
        Spacer(Modifier.height(4.dp))
        Text("Pick a series or search any title above", style = Body.copy(fontSize = 13.sp), color = Muted)
        Spacer(Modifier.height(14.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            suggestions.forEach { name ->
                TagChip(text = name, onClick = { onPick(name) })
            }
        }
    }
}

@Composable
private fun FilterDialog(
    filters: Filters,
    group: String?,
    console: String?,
    region: String?,
    onApply: (String?, String?, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var g by remember { mutableStateOf(group) }
    var c by remember { mutableStateOf(console) }
    var r by remember { mutableStateOf(region) }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = Panel,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, HairStrong),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Filter Library", style = Title, color = Ink)
                PickerField("Collection", filters.groups, g) { g = it }
                PickerField("Console", filters.consoles, c) { c = it }
                PickerField("Region", filters.regions, r) { r = it }
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    GhostButton("Reset") { g = null; c = null; r = null }
                    PrimaryButton("Apply") { onApply(g, c, r) }
                }
            }
        }
    }
}

@Composable
private fun PickerField(label: String, options: List<String>, value: String?, onChange: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PanelHi)
                .border(1.dp, if (value == null) Hair else Accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                .clickable { open = true }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = Label.copy(fontSize = 11.sp), color = Muted)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = value ?: "Any",
                    style = Body,
                    color = if (value == null) Muted else Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = Muted, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = Panel,
            modifier = Modifier.background(Panel),
        ) {
            DropdownMenuItem(
                text = { Text("Any", style = Body, color = Muted) },
                onClick = { onChange(null); open = false },
            )
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option,
                            style = Body,
                            color = Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = { onChange(option); open = false },
                )
            }
        }
    }
}
