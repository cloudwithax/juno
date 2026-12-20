package org.minerva.juno.data

import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Filters out non-game archive entries (disc keys, SBI subchannels, BIOS, soundtracks,
 * videos, manuals, scans, MAME EXTRAs, e-Reader/amiibo stubs, calculator files, bad dumps,
 * hacks/pirates) and ranks real, playable retail games to the top.
 *
 * Also enforces per-system typical game file-size floors both server-side (`min_size` in MB)
 * and client-side (exact bytes on detail records).
 */
object GameFilter {

    private val rejectedSmallIds: MutableSet<Long> =
        Collections.newSetFromMap(ConcurrentHashMap())

    fun rejectSmallId(id: Long) {
        if (id > 0L) rejectedSmallIds.add(id)
    }

    fun isRejectedSmall(id: Long): Boolean = id in rejectedSmallIds

    private val BLOCKED_GROUPS = setOf(
        "tosec-pix",
        "bitsavers",
    )

    private val BLOCKED_EXTS = setOf(
        "png", "jpg", "jpeg", "gif", "bmp", "webp", "svg", "ico", "tif", "tiff",
        "pdf", "txt", "nfo", "md", "doc", "docx", "epub", "cbr", "cbz", "html", "htm",
        "xml", "json", "csv", "dat", "ini", "cfg", "log", "rtf",
        "mp3", "flac", "ogg", "wav", "m4a", "aac", "opus", "wma", "mid", "midi",
        "spc", "nsf", "psf", "vgm", "vgz", "sid",
        "mp4", "mkv", "avi", "mov", "wmv", "webm", "m4v", "mpg", "mpeg", "flv", "srt", "sub", "idx",
        "sbi", "dkey", "key", "rap", "rif", "edat", "tik", "tmd", "cert", "sfv", "md5", "sha1",
        "partial", "part", "tmp", "crdownload", "download",
    )

    private val BLOCKED_PATH_SUBSTR = listOf(
        "disc keys", "sbi subchannels", "bios images", "audio cd", "dvd-video", "bd-video",
        "hd dvd", "dvd-audio", "moviecd", "video cd", "multi-format video", "multi-format dvd",
        "videonow", "tv series", "genius junior movie", "video game osts", "nsf music", "spc music",
        "nintendo music", "nintendo video", "sega video", "nintendo - amiibo", "/amiibo/",
        "video game scans", "video game documents", "video game magazine", "video game manual",
        "magazines", "manuals", "artbooks", "catalogs", "comics", "electronic book",
        "gameshark updates", "kiosk video", "(e-reader)", "(dlc)", "(update)", "(updates)",
        "(themes)", "(avatars)", "(videos)", "(video)", "(demos)", "(pre-install)", "(deprecated)",
        "(development kit", "(headerless)", "(test program)", "all_non-zipped_content",
        "/extras/", "/manuals_sl/", "/snap_sl/", "/titles_sl/", "/flyers/", "/cabinets/", "/marquees/",
        "/artwork/", "/cheats/", "/samples/",
        "ti-73", "ti-82", "ti-83", "ti-84", "ti-85", "ti-86", "ti-89", "ti-92",
        "cfx-9850", "fx-9860", "voyage 200", "classpad", "hp 48", "hp 49", "hp 50",
    )

    private val BLOCKED_TOSEC_BUCKETS = setOf(
        "demos", "applications", "educational", "operating systems", "various", "magazines",
        "books", "manuals", "coverdisks", "firmware", "drivers", "utilities", "multimedia",
        "samplers", "docs", "source", "audio", "video", "compilations", "homebrew",
    )

    private val BLOCKED_FILENAME_SUBSTR = listOf(
        "(dlc)", "(update)", "(theme)", "(avatar)", "(video)", "(bonus disc)", "(bonus cd)",
        "(soundtrack)", "(ost)", "(press disc)", "(press materials)", "(demo)", "(demo-playable)",
        "(demo,", "(kiosk", "(sample)", "(trial", "(promo)", "(program)", "(test program)",
        "(diagnostic", "(system)", "(firmware", "(manual)", "(e-reader)", "(subset -",
        "(specialty subset", "(interactive sampler", "sampler cd", "previews)", "(preview)",
        "preview disc", "original sound track", "original soundtrack", "bgm & sound effect",
        "saisoku & kouryaku dvd", "guide dvd", "special dvd", "bonus dvd", "promotion dvd",
        "promotional video", "sound track",
    )

    private val BAD_DUMP_RE = Regex("""\[(?:b\d*|o\d*|h(?:\d*|\s+[^\]]+)|t(?:\d*|\s+[^\]]+)|p\d*)\]""", RegexOption.IGNORE_CASE)
    private val UNOFFICIAL_SUBSTR = listOf("(pirate)", "(hack)", "(aftermarket)", "(unl)", "(proto", "(beta")
    private val REV_RE = Regex("""\((?:rev\s*|v)(\d+)""", RegexOption.IGNORE_CASE)
    private val DISC_RE = Regex("""\(disc\s*(\d+)\)""", RegexOption.IGNORE_CASE)
    private val NON_ALNUM = Regex("""[^a-z0-9]+""")

    private const val KB = 1024L
    private const val MB = 1024L * 1024L

    /** Filter out non-game archive groups in the Filter dialog. */
    fun isPlayableGroup(group: String): Boolean = group.lowercase() !in BLOCKED_GROUPS

    /** Filter out non-game consoles/categories in the Filter dialog. */
    fun isPlayableConsole(console: String): Boolean {
        val c = console.lowercase()
        if (c in setOf("various", "generic", "unknown", "audio cd", "dvd-video", "bd-video", "dvd-rom", "hd dvd")) {
            return false
        }
        return BLOCKED_PATH_SUBSTR.none { c.contains(it.trim('/')) } &&
            !c.endsWith(" books") && !c.endsWith(" magazines") && !c.endsWith(" manuals") &&
            !c.endsWith(" comics") && !c.endsWith(" catalogs")
    }

    /**
     * Server-side integer MB `min_size` floor for `/v1/api/rom/search`.
     *
     * The Minerva API parses `min_size` as an integer number of MB, so we only
     * send `min_size` for disc-based / 3DS / Redump systems whose real games are
     * always multiple megabytes. Cartridge/8-bit systems rely on path filtering
     * during search + exact byte-level validation on detail records.
     */
    fun serverMinSizeMb(group: String?, console: String?): Int? {
        val c = console?.lowercase().orEmpty()
        val g = group?.lowercase().orEmpty()
        return when {
            c.contains("playstation 3") || c.contains("ps3") ||
                c.contains("wii u") || c.contains("xbox 360") || c.contains("xbox one") -> 30
            c.contains("playstation 2") || c.contains("ps2") ||
                c.contains("wii") || c.contains("xbox") -> 15
            c.contains("gamecube") || c.contains("dreamcast") || c.contains("saturn") ||
                c.contains("playstation portable") || c.contains("psp") || c.contains("vita") ||
                c.contains("3do") || c.contains("jaguar cd") || c.contains("pc-fx") ||
                c.contains("cd32") || c.contains("cdtv") || c.contains("cd-i") -> 5
            c.contains("playstation") || c.contains("sega cd") || c.contains("mega-cd") ||
                c.contains("mega cd") || c.contains("pc engine cd") || c.contains("turbografx") && c.contains("cd") ||
                c.contains("neo geo cd") || c.contains("neo-geo cd") -> 2
            c.contains("3ds") -> 2
            g == "redump" -> 5
            else -> null
        }
    }

    /**
     * Typical minimum plausible game file size in bytes for a given console/path.
     * Any file smaller than this (e.g., 170 B / 250 B disc keys, SBI subchannels,
     * corrupt stubs) is flagged as not matching a typical game.
     */
    fun minExpectedBytes(console: String?, fullPath: String): Long {
        val token = "${console.orEmpty()} $fullPath".lowercase()
        return when {
            token.contains("playstation 3") || token.contains("ps3") ||
                token.contains("wii u") || token.contains("xbox 360") || token.contains("xbox one") -> 30 * MB
            token.contains("playstation 2") || token.contains("ps2") ||
                token.contains("nintendo - wii") || token.contains("xbox") -> 15 * MB
            token.contains("gamecube") || token.contains("dreamcast") || token.contains("saturn") ||
                token.contains("playstation portable") || token.contains("psp") || token.contains("vita") ||
                token.contains("3do") || token.contains("jaguar cd") || token.contains("pc-fx") -> 5 * MB
            token.contains("playstation") || token.contains("sega cd") || token.contains("mega-cd") ||
                token.contains("mega cd") || token.contains("pc engine cd") || token.contains("neo geo cd") -> 2 * MB
            token.contains("3ds") -> 2 * MB
            token.contains("nintendo ds") || token.contains("nintendo dsi") ||
                token.contains("nintendo 64") || token.contains("virtual boy") -> 256 * KB
            token.contains("game boy advance") || token.contains("gba") -> 64 * KB
            token.contains("super nintendo") || token.contains("super famicom") ||
                token.contains("mega drive") || token.contains("genesis") || token.contains("32x") ||
                token.contains("neo geo") || token.contains("neo-geo") || token.contains("wonderswan") -> 32 * KB
            token.contains("nintendo entertainment system") || token.contains("famicom") ||
                token.contains("game boy") || token.contains("master system") || token.contains("game gear") ||
                token.contains("pc engine") || token.contains("turbografx") || token.contains("lynx") -> 8 * KB
            token.contains("atari") || token.contains("coleco") || token.contains("intellivision") ||
                token.contains("vectrex") || token.contains("sg-1000") || token.contains("odyssey") -> 2 * KB
            else -> 4 * KB
        }
    }

    /** True when [sizeBytes] looks like a real game for its system (or when size is unknown). */
    fun isPlausibleGameSize(console: String?, fullPath: String, sizeBytes: Long): Boolean {
        if (sizeBytes <= 0L) return true
        return sizeBytes >= minExpectedBytes(console, fullPath)
    }

    /** True when a search hit looks like a real, playable game rather than junk/extras/keys/OSTs. */
    fun isPlayableGame(
        hit: SearchHit,
        query: String = "",
        allowExplicitGroup: Boolean = false,
        allowUnofficial: Boolean = false,
    ): Boolean {
        if (isRejectedSmall(hit.id)) return false
        val p = hit.fullPath.trimStart('.', '/')
        val parts = p.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return false

        val group = parts[0].lowercase()
        if (!allowExplicitGroup && group in BLOCKED_GROUPS) return false

        val fileName = parts.last()
        val fl = fileName.lowercase()
        val ext = fl.substringAfterLast('.', "")
        if (ext in BLOCKED_EXTS) return false

        val parentPath = "/" + parts.dropLast(1).joinToString("/").lowercase() + "/"
        if (BLOCKED_PATH_SUBSTR.any { it in parentPath }) return false

        if (group == "tosec") {
            if (parts.drop(1).dropLast(1).any { it.lowercase() in BLOCKED_TOSEC_BUCKETS }) {
                return false
            }
        }

        val ql = query.lowercase()
        if (BLOCKED_FILENAME_SUBSTR.any { bad ->
                val keyword = bad.trim('(', ')', ' ', ',')
                bad in fl && (keyword.isBlank() || keyword !in ql)
            }
        ) return false

        if (BAD_DUMP_RE.containsMatchIn(fileName)) return false

        if (!allowUnofficial) {
            if (UNOFFICIAL_SUBSTR.any { u ->
                    val keyword = u.trim('(', ')')
                    u in fl && keyword !in ql
                }
            ) return false
        }

        return true
    }

    /** True when a hit is a native retail dump rather than a re-wrapped Virtual Console / PSN Classic. */
    fun isNativeRetail(fullPath: String): Boolean {
        val pl = fullPath.lowercase()
        return "(virtual console)" !in pl &&
            "(digital) (cdn)" !in pl &&
            "ps one classics" !in pl
    }

    private fun shortTitleOf(fileName: String): String {
        val clean = fileName.substringAfterLast('/').substringBeforeLast('.').trim()
        return clean.substringBefore(" (").substringBefore(" [").trim().ifBlank { clean }
    }

    private fun normalize(s: String): String = NON_ALNUM.replace(s.lowercase(), " ").trim()

    /** Relevance + quality score for ordering real playable games first. */
    fun score(hit: SearchHit, query: String): Int {
        val p = hit.fullPath.trimStart('.', '/')
        val parts = p.split('/').filter { it.isNotBlank() }
        val group = parts.getOrNull(0)?.lowercase().orEmpty()
        val shelf = parts.getOrNull(1)?.lowercase().orEmpty()
        val fileName = parts.lastOrNull().orEmpty()
        val fl = fileName.lowercase()
        val st = normalize(shortTitleOf(fileName))
        val ql = normalize(query)

        var s = 0

        // 1. Title relevance
        if (ql.isNotBlank()) {
            when {
                st == ql -> s += 130
                st.startsWith("$ql ") -> s += 95
                st.startsWith(ql) -> s += 80
                else -> {
                    val words = ql.split(' ').filter { it.isNotBlank() }
                    val stWords = st.split(' ').toSet()
                    when {
                        words.isNotEmpty() && words.all { it in stWords } -> s += 60
                        ql in st -> s += 35
                    }
                }
            }
        }
        s -= st.length.coerceAtMost(60) / 4

        // 2. Collection quality
        s += when {
            group == "no-intro" -> 42
            group == "redump" -> 42
            group == "finalburn neo" -> 24
            group == "mame" -> if ("software list" in shelf) -15 else 24
            group == "t-en collection" -> 20
            group == "retroachievements" -> 16
            group == "total dos collection" -> 14
            group == "tosec" || group == "tosec-iso" -> 4
            else -> 0
        }

        // 3. Native playable format vs wrappers / encrypted / mini editions
        if ("(virtual console)" in fl) s -= 28
        if ("ps one classics" in shelf) s -= 24
        if ("(encrypted)" in shelf) s -= 22
        if ("(digital) (cdn)" in shelf && "wii u" in shelf) s -= 12
        if ("game & watch" in shelf) s -= 20
        if ("classic mini" in fl || "switch online" in fl || "gamecube edition" in fl ||
            "zelda collection" in fl || "sonic compilation" in fl
        ) s -= 14
        if ("(alt)" in fl || "(arcade)" in fl || "(competition)" in fl || "(playchoice-10)" in fl) {
            s -= 10
        }
        if ("decrypted" in shelf || "wux" in shelf || "rvz" in shelf) s += 8

        // 4. Region preference
        s += when {
            "(usa, europe)" in fl || "(world)" in fl -> 22
            "(usa)" in fl || "(usa," in fl -> 20
            "(europe)" in fl || "(europe," in fl -> 14
            "(en," in fl || "(en)" in fl -> 10
            "(japan)" in fl -> 2
            "(korea)" in fl || "(taiwan)" in fl || "(china)" in fl || "(russia)" in fl -> -8
            else -> 0
        }

        // 5. Latest revision + Disc 1 before Disc 2/3
        REV_RE.find(fl)?.groupValues?.get(1)?.toIntOrNull()?.let { rev ->
            s += rev.coerceAtMost(5)
        }
        DISC_RE.find(fl)?.groupValues?.get(1)?.toIntOrNull()?.let { disc ->
            s += if (disc == 1) 6 else -3 * (disc - 1)
        }

        // 6. Mainstream console preference
        if (MAINSTREAM_CONSOLES.any { it in shelf }) s += 14

        return s
    }

    private val MAINSTREAM_CONSOLES = listOf(
        "super nintendo", "nintendo entertainment system", "game boy advance", "game boy color",
        "game boy", "nintendo 64", "nintendo ds", "nintendo 3ds", "gamecube", "wii",
        "playstation", "mega drive", "dreamcast", "saturn", "xbox",
    )

    private fun normalizedShelfForDedup(shelf: String): String =
        shelf.lowercase()
            .replace("(decrypted)", "")
            .replace("(encrypted)", "")
            .replace("(byteswapped)", "")
            .replace("(bigendian)", "")
            .replace("(headered)", "")
            .trim()

    private fun dedupKey(hit: SearchHit, byTitleOnly: Boolean): String {
        val p = hit.fullPath.trimStart('.', '/')
        val parts = p.split('/').filter { it.isNotBlank() }
        val shelf = normalizedShelfForDedup(parts.getOrNull(1).orEmpty())
        val fileName = parts.lastOrNull().orEmpty()
        val fl = fileName.lowercase()
        val st = normalize(shortTitleOf(fileName))
        if (byTitleOnly) return "$st|$shelf"
        val disc = DISC_RE.find(fl)?.groupValues?.get(1).orEmpty()
        val region = when {
            "(usa" in fl -> "usa"
            "(world" in fl -> "world"
            "(europe" in fl -> "eur"
            "(japan" in fl -> "jpn"
            else -> "other"
        }
        return "$st|$shelf|$region|$disc"
    }

    /**
     * Filter out non-game junk, sort best playable games first, and collapse duplicate
     * revisions / encrypted duplicates while keeping distinct regions & discs.
     */
    fun filterAndRank(
        hits: List<SearchHit>,
        query: String = "",
        allowExplicitGroup: Boolean = false,
        distinctByTitle: Boolean = false,
    ): List<SearchHit> {
        var clean = hits.filter { isPlayableGame(it, query, allowExplicitGroup, allowUnofficial = false) }
        // Only surface unofficial/homebrew/proto dumps if literally zero clean retail games matched.
        if (clean.isEmpty()) {
            clean = hits.filter { isPlayableGame(it, query, allowExplicitGroup, allowUnofficial = true) }
        }
        val ranked = clean.sortedByDescending { score(it, query) }
        val seenKeys = HashSet<String>(ranked.size)
        val seenIds = HashSet<Long>(ranked.size)
        return buildList(ranked.size) {
            for (hit in ranked) {
                if (!seenIds.add(hit.id)) continue
                val key = dedupKey(hit, byTitleOnly = distinctByTitle)
                if (seenKeys.add(key)) add(hit)
            }
        }
    }
}
