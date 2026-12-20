package org.minerva.juno.data

/**
 * Maps the archive's TOSEC system names onto the folder names that
 * Rocknix / JELOS / ArkOS / Batocera use on the SD card.
 *
 * The archive stores paths as `TOSEC/<Manufacturer>/<System>/<...>/<file>`,
 * so the token we get is TOSEC's wording ("Famicom & Entertainment System"),
 * not the short folder name ("nes"). Everything here is that translation.
 */
object EmuSystems {

    /** TOSEC system name (lowercased) -> candidate folder names, best first. */
    private val BY_TOSEC: Map<String, List<String>> = mapOf(
        // ---- Nintendo ----
        "famicom & entertainment system" to listOf("nes", "famicom"),
        "famicom" to listOf("nes", "famicom"),
        "super famicom & super entertainment system" to listOf("snes"),
        "super famicom" to listOf("snes"),
        "nintendo 64" to listOf("n64"),
        "famicom disk system" to listOf("fds"),
        "game boy" to listOf("gb"),
        "game boy color" to listOf("gbc"),
        "game boy advance" to listOf("gba"),
        "virtual boy" to listOf("virtualboy", "vb"),
        "ds" to listOf("nds"),
        "nintendo ds" to listOf("nds"),
        "3ds" to listOf("3ds", "n3ds"),
        "game & watch" to listOf("gameandwatch", "gw"),
        "pokemon mini" to listOf("pokemonmini", "pokemini"),
        "sufami turbo" to listOf("sufami"),
        "satellaview" to listOf("satellaview"),
        "gamecube" to listOf("gc"),
        "wii" to listOf("wii"),

        // ---- Sega ----
        "mega drive & genesis" to listOf("megadrive", "genesis", "md"),
        "mega drive" to listOf("megadrive", "md"),
        "genesis" to listOf("genesis", "megadrive"),
        "mark iii & master system" to listOf("mastersystem", "sms"),
        "master system" to listOf("mastersystem", "sms"),
        "game gear" to listOf("gamegear", "gg"),
        "sg-1000" to listOf("sg-1000", "sg1000"),
        "mega-cd & sega cd" to listOf("megacd", "segacd", "mdcd"),
        "mega cd" to listOf("megacd", "mdcd"),
        "sega cd" to listOf("segacd"),
        "32x" to listOf("sega32x", "32x"),
        "saturn" to listOf("saturn"),
        "dreamcast" to listOf("dreamcast", "dc"),
        "pico" to listOf("pico"),
        "advanced pico beena" to listOf("pico"),

        // ---- Sony ----
        "playstation" to listOf("psx", "ps"),
        "playstation 2" to listOf("ps2"),
        "playstation 3" to listOf("ps3"),
        "playstation portable" to listOf("psp"),
        "psp" to listOf("psp"),

        // ---- Atari ----
        "2600 & vcs" to listOf("atari2600", "a2600"),
        "2600" to listOf("atari2600", "a2600"),
        "5200" to listOf("atari5200", "a5200"),
        "7800" to listOf("atari7800", "a7800"),
        "800" to listOf("atari800", "a800"),
        "st" to listOf("atarist"),
        "jaguar" to listOf("atarijaguar", "jaguar"),
        "jaguar cd" to listOf("atarijaguarcd"),
        "lynx" to listOf("atarilynx", "lynx"),
        "xe" to listOf("atarixe"),

        // ---- NEC ----
        "pc engine" to listOf("pcengine", "pce", "tg16"),
        "pc engine cd" to listOf("pcenginecd", "pcecd", "tg-cd"),
        "turbografx-16" to listOf("tg16", "pcengine"),
        "turbografx cd" to listOf("tg16cd", "pcenginecd"),
        "super grafx" to listOf("supergrafx", "sgfx"),
        "pc-fx" to listOf("pcfx"),

        // ---- SNK ----
        "neo-geo" to listOf("neogeo"),
        "neo geo" to listOf("neogeo"),
        "neo-geo cd" to listOf("neocd"),
        "neo-geo pocket" to listOf("ngp"),
        "neo-geo pocket color" to listOf("ngpc"),

        // ---- Bandai / others ----
        "wonderswan" to listOf("wonderswan", "ws"),
        "wonderswan color" to listOf("wonderswancolor", "wsc"),
        "professional arcade & astrocade" to listOf("astrocde"),
        "vectrex" to listOf("vectrex"),
        "colecovision" to listOf("coleco", "colecovision"),
        "intellivision" to listOf("intellivision"),
        "odyssey 2" to listOf("odyssey2", "o2em"),
        "game.com" to listOf("gamecom"),
        "digiblast portable" to listOf("digiblast"),

        // ---- Commodore ----
        "c64" to listOf("c64"),
        "c128" to listOf("c128"),
        "vic 20" to listOf("vic20"),
        "amiga" to listOf("amiga"),
        "cdtv" to listOf("cdtv"),
        "cd32" to listOf("amigacd32"),

        // ---- Computers ----
        "sharp x68000" to listOf("x68000"),
        "x68000" to listOf("x68000"),
        "sharp x1" to listOf("x1"),
        "x1" to listOf("x1"),
        "pc compatibles" to listOf("dos", "pc"),
        "msx" to listOf("msx"),
        "msx2" to listOf("msx2"),
        "cpc" to listOf("amstradcpc"),
        "gx4000" to listOf("gx4000"),
        "bbc" to listOf("bbc", "bbcmicro"),
        "electron" to listOf("electron"),
        "zx spectrum" to listOf("zxspectrum"),
        "zx81" to listOf("zx81"),
        "trs-80 model i" to listOf("trs-80"),
        "ti-99" to listOf("ti99"),
        "atari 8-bit" to listOf("atari800"),
        "apple ii" to listOf("apple2"),
        "apple iigs" to listOf("apple2gs"),
        "macintosh" to listOf("macintosh"),

        // ---- Arcade ----
        "arcade" to listOf("arcade", "mame", "fba"),
        "cps1" to listOf("cps1"),
        "cps2" to listOf("cps2"),
        "cps3" to listOf("cps3"),
        "naomi" to listOf("naomi"),
        "atomiswave" to listOf("atomiswave"),
        "model 2" to listOf("model2"),
        "model 3" to listOf("model3"),
    )

    /** Direct hits when the archive already gives us a short folder-style token. */
    private val KNOWN_FOLDERS = setOf(
        "nes", "snes", "n64", "gb", "gbc", "gba", "nds", "3ds", "gc", "wii",
        "genesis", "megadrive", "mastersystem", "gamegear", "saturn", "dreamcast",
        "psx", "ps2", "ps3", "psp", "psvita",
        "atari2600", "atari5200", "atari7800", "atari800", "atarilynx", "atarijaguar",
        "pcengine", "pcenginecd", "tg16", "supergrafx", "pcfx",
        "neogeo", "neocd", "ngp", "ngpc",
        "wonderswan", "wonderswancolor", "virtualboy", "fds", "sufami", "satellaview",
        "arcade", "mame", "fbneo", "cps1", "cps2", "cps3", "naomi", "atomiswave",
        "amiga", "c64", "amstradcpc", "zxspectrum", "dos", "scummvm", "ports",
        "coleco", "intellivision", "vectrex", "odyssey2", "astrocde", "gamecom",
        "x68000", "msx", "msx2", "atarixe", "atarist", "sega32x", "segacd", "megacd",
        "sg-1000", "pico", "gameandwatch", "pokemonmini", "channelf", "tic80",
    )

    /**
     * Best-guess folder names for a console token from the archive.
     * Returns candidates in preference order; the caller checks which exist on disk.
     */
    fun foldersFor(console: String?): List<String> {
        if (console.isNullOrBlank()) return emptyList()
        val raw = console.trim()
        val key = raw.lowercase()

        BY_TOSEC[key]?.let { return it }

        // Shelf-style names: "Sega - Mega Drive - Genesis", "Sony - PlayStation".
        // Try the whole string, then each dash-separated part, longest first.
        if (key.contains(" - ")) {
            BY_TOSEC[key]?.let { return it }
            key.split(" - ")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .sortedByDescending { it.length }
                .forEach { part -> BY_TOSEC[part]?.let { return it } }
        }

        // Already a folder-style token?
        val compact = key.replace(" ", "").replace("-", "")
        if (compact in KNOWN_FOLDERS) return listOf(compact)
        if (key in KNOWN_FOLDERS) return listOf(key)

        // Loose containment: "Nintendo Game Advance" style names. Word-boundary
        // only (so "800" can't match inside "X68000"), longest key wins so
        // "sharp x68000" resolves to x68000 rather than a shorter substring key.
        BY_TOSEC.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { (k, _) -> k.isNotEmpty() && Regex("\\b${Regex.escape(k)}").containsMatchIn(key) }
            ?.let { return it.value }

        // Last resort: a slug of the token itself.
        return listOf(compact)
    }

    /** Human label for a folder, from systems.txt when we have it. */
    fun labelFor(folder: String, systems: Map<String, String>): String =
        systems[folder]
            ?: FOLDER_LABELS[folder.lowercase()]
            ?: folder.uppercase()

    /**
     * Fallback display names. A card's systems.txt names the same system
     * differently from the folder the emulators actually read (the 3DS folder
     * on disk is usually `3ds`, while systems.txt calls it `n3ds`), so match on
     * our own table before falling back to the raw folder name.
     */
    private val FOLDER_LABELS: Map<String, String> = mapOf(
        "3ds" to "Nintendo 3DS", "n3ds" to "Nintendo 3DS",
        "nes" to "Nintendo Entertainment System", "famicom" to "Nintendo Family Computer",
        "snes" to "Nintendo SNES", "n64" to "Nintendo 64", "gb" to "Nintendo Game Boy",
        "gbc" to "Nintendo Game Boy Color", "gba" to "Nintendo Game Boy Advance",
        "nds" to "Nintendo DS", "gc" to "Nintendo GameCube", "wii" to "Nintendo Wii",
        "vb" to "Nintendo Virtual Boy", "virtualboy" to "Nintendo Virtual Boy",
        "genesis" to "Sega Genesis", "megadrive" to "Sega Mega Drive",
        "mastersystem" to "Sega Master System", "gamegear" to "Sega Game Gear",
        "saturn" to "Sega Saturn", "dreamcast" to "Sega Dreamcast",
        "psx" to "Sony PlayStation", "ps2" to "Sony PlayStation 2", "psp" to "Sony PSP",
        "x68000" to "Sharp X68000", "x1" to "Sharp X1",
    )
}
