package org.minerva.juno.data

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.util.zip.ZipFile

/**
 * Unpacks downloaded archives into the console folder.
 *
 * Most game systems want a raw ROM on disk (Azahar needs a `.3ds`, Dolphin a
 * `.iso`, PPSSPP a `.iso`/`.cso`) but the archive hands them over zipped. A few
 * systems are the opposite: an arcade set *is* its zip, and PC/engine games ship
 * as archives or data folders. Those are left untouched.
 */
object ArchiveExtractor {

    /**
     * Console folders where the archive must be left alone. Arcade sets are
     * zip-native (MAME looks for the .zip itself), and PC/engine titles ship as
     * zips or already-extracted data folders.
     */
    private val KEEP_ZIPPED: Set<String> = setOf(
        // Arcade / arcade boards — the zip is the ROM set.
        "arcade", "mame", "hbmame", "mame-advmame", "mame-mame4all", "fba", "fbneo",
        "cps", "cps1", "cps2", "cps3", "neogeo", "naomi", "naomi2",
        "atomiswave", "st-v", "daphne", "model2", "model3", "pgm2", "cave",
        // PC / computer / engine titles.
        "dos", "pc", "windows", "scummvm", "ports", "easyrpg", "openbor", "lutro",
        "tic80", "tic-80", "pico8", "pico-8", "wasm4", "vircon32", "solarus",
        "doom", "quake", "gzdoom", "prboom", "raze", "j2me", "ios",
    )

    /** Does this file name look like something we can unpack? */
    fun isArchive(name: String): Boolean =
        name.endsWith(".zip", ignoreCase = true) || name.endsWith(".7z", ignoreCase = true)

    /**
     * Should an archive in [folder] be unpacked? Unknown/absent folder means yes
     * — the common case is a console ROM that needs to be raw on disk.
     */
    fun shouldExtract(folder: String?): Boolean {
        val f = folder?.trim()?.lowercase().orEmpty()
        return f.isEmpty() || f !in KEEP_ZIPPED
    }

    /** What was written, for the transfer note. */
    data class Result(val files: List<String>, val bytes: Long) {
        val summary: String
            get() {
                if (files.isEmpty()) return ""
                if (files.size > 1) return "unpacked ${files.size} files"
                val ext = files.first().substringAfterLast('.', "")
                return "unpacked " + if (ext.isNotEmpty()) ".$ext" else files.first()
            }
    }

    /**
     * Extract every file in [archive] into [dir], flattening any internal paths
     * so the ROM sits directly in the console folder. Existing files are never
     * overwritten; a ` (2)` suffix is used instead.
     */
    fun extract(archive: File, dir: File): Result {
        if (!dir.isDirectory && !dir.mkdirs()) error("cannot create ${dir.name}")

        val written = ArrayList<String>()
        var bytes = 0L

        fun write(name: String, open: (java.io.OutputStream) -> Long) {
            val base = name.substringAfterLast('/').substringAfterLast('\\')
            if (base.isBlank() || base == "." || base == "..") return
            val out = uniqueFile(dir, base)
            out.outputStream().use { os -> bytes += open(os) }
            written += out.name
        }

        if (archive.name.endsWith(".7z", ignoreCase = true)) {
            SevenZFile.builder().setFile(archive).get().use { z ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val entry = z.nextEntry ?: break
                    if (entry.isDirectory) continue
                    write(entry.name) { os ->
                        var total = 0L
                        while (true) {
                            val n = z.read(buffer)
                            if (n < 0) break
                            os.write(buffer, 0, n)
                            total += n
                        }
                        total
                    }
                }
            }
        } else {
            ZipFile(archive).use { z ->
                val entries = z.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    write(entry.name) { os ->
                        z.getInputStream(entry).use { input ->
                            input.copyTo(os, 1 shl 16)
                        }
                        entry.size.coerceAtLeast(0L)
                    }
                }
            }
        }

        return Result(written, bytes)
    }

    /** A non-clashing name in a plain directory. */
    private fun uniqueFile(dir: File, name: String): File {
        val first = File(dir, name)
        if (!first.exists()) return first
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var n = 2
        while (true) {
            val candidate = File(dir, if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext")
            if (!candidate.exists()) return candidate
            n++
        }
    }
}
