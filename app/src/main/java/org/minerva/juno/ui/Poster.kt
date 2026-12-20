package org.minerva.juno.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.minerva.juno.ui.theme.Archivo
import org.minerva.juno.ui.theme.Bg
import org.minerva.juno.ui.theme.CardTitle
import org.minerva.juno.ui.theme.Hair
import org.minerva.juno.ui.theme.Ink
import org.minerva.juno.ui.theme.Label
import org.minerva.juno.ui.theme.Muted
import org.minerva.juno.ui.theme.Panel
import org.minerva.juno.ui.theme.Tag
import org.minerva.juno.ui.theme.consoleColor
import org.minerva.juno.ui.theme.consolePanel

// ————————————————————————————————————————————————————————————————————————
// Artwork. Pulls box art and screenshots from libretro's thumbnail database,
// falling back to a warm, cozy cartridge cover tinted by console.
// ————————————————————————————————————————————————————————————————————————

private const val ART_BASE = "https://raw.githubusercontent.com/libretro-thumbnails"

private val LIBRETRO_UNSAFE = Regex("[&*/:`<>?\\\\|\"]")
private fun sanitizeLibretro(name: String): String = LIBRETRO_UNSAFE.replace(name, "_")

private val SYSTEM_ALIASES = mapOf(
    "atari - atari 2600" to "Atari - 2600",
    "atari - atari 7800" to "Atari - 7800",
    "atari - atari 8-bit" to "Atari - 8-bit",
    "sega - mega drive" to "Sega - Mega Drive - Genesis",
    "sega - master system - mark iii" to "Sega - Master System - Mark III",
    "nintendo - famicom" to "Nintendo - Nintendo Entertainment System",
    "nintendo - super famicom" to "Nintendo - Super Nintendo Entertainment System",
)

fun systemCandidates(console: String?): List<String> {
    if (console.isNullOrBlank()) return emptyList()
    val stripped = console
        .replace(Regex("\\s*\\[[^]]*]"), "")
        .replace(Regex("\\s*\\([^)]*\\)"), "")
        .replace(Regex("\\s*-\\s*(?:NKit\\s+RVZ|WUX|RVZ|WBFS|CHD|ISO|BIN|CIA).*$", RegexOption.IGNORE_CASE), "")
        .trim()
    val set = LinkedHashSet<String>()
    SYSTEM_ALIASES[stripped.lowercase()]?.let { set.add(it) }
    set.add(stripped)
    if (console != stripped) set.add(console)
    return set.filter { it.isNotBlank() }.take(3).toList()
}

fun titleCandidates(fileName: String): List<String> {
    val noExt = fileName.substringAfterLast('/').substringBeforeLast('.').replace(Regex("\\s+"), " ").trim()
    val noRev = noExt.replace(Regex("\\s*\\((?:Disc|Side|Rev|Track)[^)]*\\)"), "").trim()
    val base = noExt.substringBefore(" (").trim()
    val c = LinkedHashSet<String>()
    c.add(noExt)
    c.add(noRev)
    if (noRev.contains("(USA,")) c.add("$base (USA)")
    c.add(base)
    return c.filter { it.isNotBlank() }.take(4).toList()
}

fun artUrls(console: String?, fileName: String, snap: Boolean, max: Int = 4): List<String> {
    val systems = systemCandidates(console)
    if (systems.isEmpty()) return emptyList()
    val kind = if (snap) "Named_Snaps" else "Named_Boxarts"
    val urls = ArrayList<String>(max)
    for (t in titleCandidates(fileName)) {
        for (s in systems) {
            if (urls.size >= max) return urls
            val repo = Uri.encode(s.replace(' ', '_'))
            val png = Uri.encode(sanitizeLibretro(t))
            urls += "$ART_BASE/$repo/master/$kind/$png.png"
        }
    }
    return urls
}

@Composable
fun GameArt(
    console: String?,
    fileName: String,
    modifier: Modifier = Modifier,
    snap: Boolean = false,
    contentScale: ContentScale = ContentScale.Crop,
    group: String? = null,
    showTitle: Boolean = true,
    fallback: (@Composable BoxScope.() -> Unit)? = null,
) {
    val urls = remember(console, fileName, snap) {
        if (snap) artUrls(console, fileName, true, 2) + artUrls(console, fileName, false, 2)
        else artUrls(console, fileName, snap = false)
    }
    var step by remember(urls) { mutableIntStateOf(0) }
    Box(modifier) {
        Box(Modifier.matchParentSize()) {
            if (fallback != null) fallback()
            else LabelArt(
                fileName = fileName,
                console = console,
                group = group,
                showTitle = showTitle,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (step < urls.size) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(urls[step])
                    .crossfade(180)
                    .build(),
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.matchParentSize(),
                onError = { step++ },
            )
        }
    }
}

private val YEAR = Regex("\\((19|20)\\d{2}\\)")
private val PAREN = Regex("\\(([^)]+)\\)")

/** File name → full clean name without extension. */
fun cleanTitle(fileName: String): String =
    fileName.substringAfterLast('/').substringBeforeLast('.').replace(Regex("\\s+"), " ").trim()

/** Friendly display title without noisy region/revision parentheticals. */
fun shortTitle(fileName: String): String {
    val clean = cleanTitle(fileName)
    return clean.substringBefore(" (").substringBefore(" [").trim().ifBlank { clean }
}

/** Parenthetical tags (region, revision, disc) extracted for tidy subtitles. */
fun editionTags(fileName: String): String? {
    val clean = cleanTitle(fileName)
    val tags = PAREN.findAll(clean)
        .map { it.groupValues[1].trim() }
        .filter { it.isNotBlank() && it != "-" && it != "--" && it != "?" }
        .toList()
    if (tags.isEmpty()) return null
    return tags.joinToString(" · ")
}

private fun titleMonogram(title: String): String {
    val words = title.split(Regex("[\\s\\-:]+")).filter { it.any(Char::isLetterOrDigit) }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> "${words[0].first()}${words[1].first()}".uppercase()
    }
}

/** Wide art for heroes: snap first, then box art, then a warm console gradient + monogram. */
@Composable
fun BackdropArt(console: String?, fileName: String, modifier: Modifier = Modifier) {
    val hue = consoleColor(console)
    val monogram = remember(fileName) { titleMonogram(shortTitle(fileName)) }
    GameArt(
        console = console,
        fileName = fileName,
        snap = true,
        modifier = modifier,
        fallback = {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                consolePanel(console),
                                hue.copy(alpha = 0.24f),
                                Bg,
                            )
                        )
                    )
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(hue.copy(alpha = 0.16f), Bg.copy(alpha = 0f)),
                            )
                        )
                )
                Text(
                    text = monogram,
                    fontFamily = Archivo,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 156.sp,
                    color = hue.copy(alpha = 0.08f),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 36.dp),
                )
            }
        },
    )
}

/** Cozy fallback cover card when box art isn't in the thumbnail DB. */
@Composable
fun LabelArt(
    fileName: String,
    console: String?,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    group: String? = null,
    showTitle: Boolean = true,
) {
    val hue = consoleColor(console)
    val base = consolePanel(console)
    val title = remember(fileName) { shortTitle(fileName) }
    val monogram = remember(title) { titleMonogram(title) }
    val year = YEAR.find(fileName)?.value?.removeSurrounding("(", ")")

    BoxWithConstraints(
        modifier.background(Brush.verticalGradient(listOf(base, Bg.copy(alpha = 0.94f))))
    ) {
        val compactThumb = maxWidth < 76.dp && !big
        if (compactThumb) {
            Column(
                Modifier.fillMaxSize().padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(hue))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = consoleBadge(console),
                        style = Tag.copy(fontSize = 8.5.sp),
                        color = hue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = monogram,
                    fontFamily = Archivo,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp,
                    color = Ink.copy(alpha = 0.9f),
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (big) 18.dp else 10.dp, vertical = if (big) 14.dp else 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(hue))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = consoleBadge(console),
                        style = Tag,
                        color = hue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (showTitle) {
                    Text(
                        text = title,
                        fontFamily = Archivo,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (big) 24.sp else 12.5.sp,
                        lineHeight = if (big) 28.sp else 15.5.sp,
                        color = Ink,
                        maxLines = if (big) 4 else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(hue.copy(alpha = 0.14f))
                                .border(1.dp, hue.copy(alpha = 0.30f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = monogram,
                                fontFamily = Archivo,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 18.sp,
                                color = hue,
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!group.isNullOrBlank() || year != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = group.orEmpty(),
                            style = Tag.copy(fontSize = 10.sp),
                            color = Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (year != null) {
                            Spacer(Modifier.width(6.dp))
                            Text(year, style = Tag.copy(fontSize = 10.sp), color = Muted)
                        }
                    }
                }
            }
        }
    }
}

fun consoleBadge(console: String?): String {
    if (console.isNullOrBlank()) return "Archive"
    val c = console
    return when {
        c.contains("PlayStation 2", true) -> "PS2"
        c.contains("PSP", true) || c.contains("Portable", true) -> "PSP"
        c.contains("PlayStation", true) -> "PS1"
        c.contains("Super Nintendo", true) || c.contains("Super Famicom", true) -> "SNES"
        c.contains("Nintendo Entertainment System", true) || c.contains("Famicom", true) -> "NES"
        c.contains("Game Boy Advance", true) -> "GBA"
        c.contains("Game Boy Color", true) -> "GBC"
        c.contains("Game Boy", true) -> "GB"
        c.contains("Nintendo 64", true) -> "N64"
        c.contains("Nintendo DS", true) -> "NDS"
        c.contains("GameCube", true) -> "GameCube"
        c.contains("Wii", true) -> "Wii"
        c.contains("Mega Drive", true) || c.contains("Genesis", true) -> "Genesis"
        c.contains("Master System", true) -> "Master System"
        c.contains("Game Gear", true) -> "Game Gear"
        c.contains("Dreamcast", true) -> "Dreamcast"
        c.contains("X68000", true) -> "X68000"
        c.contains("Saturn", true) -> "Saturn"
        c.contains("SG-1000", true) -> "SG-1000"
        c.contains("PC Engine", true) || c.contains("TurboGrafx", true) -> "PC Engine"
        c.contains("Neo Geo", true) -> "Neo Geo"
        c.contains("2600", true) || c.contains("Video Computer", true) -> "Atari 2600"
        c.contains("7800", true) -> "Atari 7800"
        c.contains("5200", true) -> "Atari 5200"
        c.contains("Lynx", true) -> "Lynx"
        c.contains("Jaguar", true) -> "Jaguar"
        c.contains("Vectrex", true) -> "Vectrex"
        c.contains("3DO", true) -> "3DO"
        c.contains("PC-FX", true) -> "PC-FX"
        c.contains("Virtual Boy", true) -> "Virtual Boy"
        c.contains("Arcade", true) || c.contains("FinalBurn", true) || c.contains("MAME", true) -> "Arcade"
        c.contains("DOS", true) -> "DOS"
        c.contains("ScummVM", true) -> "ScummVM"
        else -> c.substringAfterLast(" - ").substringBefore("(").trim().take(12)
    }
}

/** Rounded 2:3 game cover tile. */
@Composable
fun Poster(
    path: String,
    console: String?,
    modifier: Modifier = Modifier,
    group: String? = null,
    cornerRadius: Dp = 12.dp,
    showTitle: Boolean = true,
) {
    val shape = RoundedCornerShape(cornerRadius)
    GameArt(
        console = console,
        fileName = path.substringAfterLast('/'),
        group = group,
        showTitle = showTitle,
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(shape)
            .border(1.dp, Hair, shape),
    )
}

/** Rounded cover card with a tidy game title and console/edition caption underneath. */
@Composable
fun GameTile(
    path: String,
    console: String?,
    modifier: Modifier = Modifier,
    group: String? = null,
) {
    val fileName = path.substringAfterLast('/')
    val badge = consoleBadge(console)
    val subtitle = remember(fileName, badge) {
        val tags = editionTags(fileName)
        if (tags != null) "$badge · $tags" else badge
    }
    Column(modifier = modifier) {
        Poster(
            path = path,
            console = console,
            group = group,
            showTitle = false,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = shortTitle(fileName),
            style = CardTitle.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
            color = Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = Label.copy(fontSize = 10.5.sp),
            color = Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Shelf skeleton — same rounded shape as a game tile. */
@Composable
fun PosterPlaceholder(modifier: Modifier = Modifier) {
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(Panel)
                .border(1.dp, Hair, RoundedCornerShape(12.dp))
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth(0.75f)
                .height(10.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Panel)
        )
    }
}
