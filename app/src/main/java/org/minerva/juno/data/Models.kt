package org.minerva.juno.data

import org.json.JSONObject

/** A hit from the archive search index. */
data class SearchHit(
    val id: Long,
    val fullPath: String,
    val magnet: String,
    val soId: Int,
) {
    val fileName: String get() = fullPath.substringAfterLast('/')

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("full_path", fullPath); put("magnet", magnet); put("so_id", soId)
    }

    companion object {
        fun fromJson(o: JSONObject) = SearchHit(
            id = o.optLong("id"),
            fullPath = o.optString("full_path"),
            magnet = o.optString("magnet"),
            soId = o.optInt("so_id", -1),
        )
    }
    /** The collection folder right above the file, e.g. "Sega - Mega Drive - Genesis". */
    val consoleHint: String
        get() {
            val parts = fullPath.trimStart('.', '/').split('/')
            return when {
                parts.size >= 2 -> parts[parts.size - 2]
                else -> parts.firstOrNull() ?: ""
            }
        }

    /**
     * The system this ROM belongs to, for folder routing.
     *
     * The archive lays files out as `TOSEC/<Manufacturer>/<System>/...`, so the
     * system is segment 2. Older/other collections use `<Collection>/<Shelf>/...`
     * (e.g. `Redump/Sony - PlayStation/...`), where the shelf is segment 1.
     */
    val systemHint: String
        get() {
            val parts = fullPath.trimStart('.', '/').split('/').filter { it.isNotBlank() }
            if (parts.isEmpty()) return ""
            val collection = parts[0].lowercase()
            return when {
                collection == "tosec" && parts.size >= 3 -> parts[2]
                parts.size >= 2 -> parts[1]
                else -> parts[0]
            }
        }

    /** Clean system label for UI display, avoiding deep TOSEC format folders like [PRG]. */
    val displayConsole: String
        get() {
            val parts = fullPath.trimStart('.', '/').split('/').filter { it.isNotBlank() }
            if (parts.firstOrNull().equals("tosec", ignoreCase = true) && parts.size >= 3) {
                return parts[2]
            }
            return consoleHint
        }
}

/** Everything the detail page knows about a file. */
data class RomDetail(
    val id: Long,
    val fullPath: String,
    val fileName: String,
    val size: Long,
    val md5: String?,
    val sha1: String?,
    val sha256: String?,
    val crc32: String?,
    val group: String?,
    val console: String?,
    val region: String?,
    val manufacturer: String?,
    val soId: Int,
    val magnet: String,
    val torrentPath: String?,
) {
    /**
     * The shelf/collection folder for this file, e.g. `Sony - PlayStation` or
     * `Nintendo`. Used as a second chance when the system name does not map.
     */
    val shelfHint: String
        get() {
            val parts = fullPath.trimStart('.', '/').split('/').filter { it.isNotBlank() }
            return when {
                parts.size >= 2 -> parts[1]
                else -> ""
            }
        }

    /**
     * A console token read off the file name. Internet Archive dumps (and the
     * odd TOSEC entry) come back with `console = "Generic"`, but the name still
     * says `(3DS)` / `.cia` / `.gba` — enough to file it correctly.
     */
    val nameHint: String
        get() {
            val n = fileName.lowercase()
            return NAME_HINTS.firstOrNull { (marker, _) -> n.contains(marker) }?.second ?: ""
        }

    companion object {
        /** File-name markers -> console token, most specific first. */
        private val NAME_HINTS: List<Pair<String, String>> = listOf(
            "(3ds)" to "Nintendo 3DS", ".3ds" to "Nintendo 3DS", ".cia" to "Nintendo 3DS",
            ".cci" to "Nintendo 3DS", ".cxi" to "Nintendo 3DS",
            "(nds)" to "Nintendo DS", ".nds" to "Nintendo DS",
            "(gba)" to "Game Boy Advance", ".gba" to "Game Boy Advance",
            "(gbc)" to "Game Boy Color", ".gbc" to "Game Boy Color",
            "(gb)" to "Game Boy", ".gb" to "Game Boy",
            "(n64)" to "Nintendo 64", ".n64" to "Nintendo 64", ".z64" to "Nintendo 64",
            "(snes)" to "Super Famicom", ".sfc" to "Super Famicom", ".smc" to "Super Famicom",
            "(nes)" to "Famicom", ".nes" to "Famicom",
            "(psp)" to "PlayStation Portable", ".cso" to "PlayStation Portable",
            "(ps1)" to "PlayStation", "(psx)" to "PlayStation",
            "(wii)" to "Wii",
        )

        fun fromPageJson(o: JSONObject): RomDetail {
            val fullPath = o.optString("full_path")
            return RomDetail(
                id = o.getLong("id"),
                fullPath = fullPath,
                fileName = o.optString("file_name").ifBlank { fullPath.substringAfterLast('/') },
                size = o.optLong("size", 0),
                md5 = o.optString("md5").ifBlank { null },
                sha1 = o.optString("sha1").ifBlank { null },
                sha256 = o.optString("sha256").ifBlank { null },
                crc32 = o.optString("crc32").ifBlank { null },
                group = o.optString("group").ifBlank { null },
                console = o.optString("console").ifBlank { null },
                region = o.optString("region").ifBlank { null },
                manufacturer = o.optString("manufacturer").ifBlank { null },
                soId = o.optInt("so_id", -1),
                magnet = o.optString("magnet"),
                torrentPath = o.optString("torrents").ifBlank { null },
            )
        }
    }
}

data class Filters(
    val groups: List<String> = emptyList(),
    val consoles: List<String> = emptyList(),
    val regions: List<String> = emptyList(),
    val manufacturers: List<String> = emptyList(),
)

enum class TaskState {
    QUEUED,
    WAITING_WIFI,
    FETCHING,
    DOWNLOADING,
    VERIFYING,
    COPYING,
    EXTRACTING,
    DONE,
    PAUSED,
    FAILED,
    CANCELED;

    val isActive get() = this == QUEUED || this == WAITING_WIFI || this == FETCHING ||
        this == DOWNLOADING || this == VERIFYING || this == COPYING || this == EXTRACTING
    val isTerminal get() = this == DONE || this == FAILED || this == CANCELED
}

/** One queued or finished download. Persisted as JSON so a killed process can resume. */
data class Task(
    val id: String,
    val romId: Long,
    val fileName: String,
    val fullPath: String,
    val size: Long,
    val md5: String?,
    val torrentPath: String?,
    val magnet: String?,
    val soIndex: Int,
    val destTreeUri: String,
    val destTreeLabel: String,
    /** Console subfolder under the destination tree, e.g. `x68000` for `roms/x68000`. */
    val destSubfolder: String? = null,
    val state: TaskState = TaskState.QUEUED,
    val done: Long = 0L,
    val total: Long = 0L,
    val rate: Long = 0L,
    val peers: Int = 0,
    val error: String? = null,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val progress: Float get() = if (total <= 0L) 0f else (done.toDouble() / total).toFloat().coerceIn(0f, 1f)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("romId", romId); put("fileName", fileName); put("fullPath", fullPath)
        put("size", size); put("md5", md5); put("torrentPath", torrentPath); put("magnet", magnet); put("soIndex", soIndex)
        put("destTreeUri", destTreeUri); put("destTreeLabel", destTreeLabel); put("destSubfolder", destSubfolder); put("state", state.name)
        put("done", done); put("total", total); put("error", error); put("note", note)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = Task(
            id = o.getString("id"),
            romId = o.optLong("romId"),
            fileName = o.getString("fileName"),
            fullPath = o.optString("fullPath"),
            size = o.optLong("size"),
            md5 = o.optString("md5").ifBlank { null },
            torrentPath = o.optString("torrentPath").ifBlank { null },
            magnet = o.optString("magnet").ifBlank { null },
            soIndex = o.optInt("soIndex", -1),
            destTreeUri = o.getString("destTreeUri"),
            destTreeLabel = o.optString("destTreeLabel"),
            destSubfolder = o.optString("destSubfolder").ifBlank { null },
            state = runCatching { TaskState.valueOf(o.getString("state")) }.getOrDefault(TaskState.FAILED),
            done = o.optLong("done"),
            total = o.optLong("total"),
            error = o.optString("error").ifBlank { null },
            note = o.optString("note").ifBlank { null },
            createdAt = o.optLong("createdAt"),
        )
    }
}

fun humanBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = bytes.toDouble()
    var u = 0
    while (v >= 1024 && u < units.lastIndex) { v /= 1024; u++ }
    return if (u == 0) "${bytes} B" else String.format("%.1f %s", v, units[u])
}
