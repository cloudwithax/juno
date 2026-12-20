package org.minerva.juno.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import androidx.documentfile.provider.DocumentFile

/**
 * Finds a Rocknix / JELOS / ArkOS / Batocera card and resolves the folder a
 * given console should land in.
 *
 * Detection is deliberately evidence-based rather than name-based: we look for
 * the marker files those distros ship (`systems.txt`, `roms/`, `emulators/`,
 * `bios/`, `themes/`) instead of trusting the volume label, because users
 * rename their cards all the time.
 */
object EmuCard {

    /** What we found, if anything. */
    data class Card(
        /** SAF tree of the roms folder (the grantable root), e.g. .../tree/FBD7-A44C%3Aroms */
        val treeUri: String,
        /** Volume id / display name, e.g. "FBD7-A44C". */
        val volume: String,
        /** The distro we think it is, for the UI. */
        val distro: String,
        /** Folder name -> display label, parsed from systems.txt when present. */
        val systems: Map<String, String>,
        /** Console folders that actually exist on the card. */
        val folders: Set<String>,
        /** Where ROMs live: "roms" if nested, "" if at the card root. */
        val romsPrefix: String,
        /** Absolute path of the ROMs root on disk, e.g. "/storage/FBD7-A44C". */
        val rootPath: String,
    ) {
        /** The tree URI for a specific console folder. */
        fun folderTreeUri(folder: String): String = EmuCard.treeUriFor(volume, joinPath(romsPrefix, folder))

        /** Absolute path of a specific console folder on disk. */
        fun folderPath(folder: String): String = EmuCard.joinPath(rootPath, folder)

        private fun joinPath(a: String, b: String): String =
            if (a.isBlank()) b else "$a/$b"
    }

    /** Join a filesystem dir and a child name, tolerating a blank parent. */
    fun joinPath(a: String, b: String): String = if (a.isBlank()) b else "$a/$b"

    /**
     * All-files access. The emulators on the device (PPSSPP, Dolphin, RetroArch)
     * all keep their ROMs in folders at the *root* of the SD card, and Android
     * refuses to hand out a SAF grant on a volume root — so the only way to file
     * a ROM where a frontend will see it is to hold this and use File I/O.
     */
    fun hasAllFiles(): Boolean =
        android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R ||
            Environment.isExternalStorageManager()

    private val MARKERS = listOf("systems.txt", "roms", "emulators", "bios", "themes", "splash")

    /**
     * Scan mounted volumes for a card distro. The canonical tree we record —
     * and the one we ask the user to grant — is the **roms folder**, not the
     * card root: Android refuses SAF grants on a volume root, so a root URI
     * could never actually be granted.
     */
    fun detect(context: Context): Card? {
        val sm = context.getSystemService(StorageManager::class.java) ?: return null
        val candidates = runCatching { sm.storageVolumes }.getOrDefault(emptyList())

        for (volume in candidates) {
            val dir = volume.directory ?: continue
            if (volume.isPrimary) continue
            if (!dir.canRead()) continue

            val hits = MARKERS.count { java.io.File(dir, it).exists() }
            // `roms/` plus one other marker is a confident hit; systems.txt alone is enough.
            val confident = java.io.File(dir, "systems.txt").exists() || hits >= 2
            if (!confident) continue

            val volumeId = volume.uuid ?: volume.getDescription(context)
            val distro = when {
                java.io.File(dir, "systems.txt").exists() &&
                    java.io.File(dir, "roms").exists() -> "Rocknix / JELOS"
                java.io.File(dir, "batocera.conf").exists() -> "Batocera"
                java.io.File(dir, "roms").exists() -> "Emulation card"
                else -> "Unknown"
            }

            val systems = readSystems(java.io.File(dir, "systems.txt"))

            // Pick the ROMs root. A card can carry a stray/empty `roms/` folder
            // that no emulator reads, while the real library sits at the card
            // root (that is where PPSSPP, Dolphin, RetroArch and Azahar look).
            // Choose whichever candidate actually holds more of the folders
            // systems.txt declares — evidence, not the presence of a folder.
            val nested = java.io.File(dir, "roms")
            val atRootCount = systemFoldersPresent(dir, systems)
            val inRomsCount = if (nested.isDirectory) systemFoldersPresent(nested, systems) else -1
            val romsPrefix: String
            val root: java.io.File
            if (nested.isDirectory && inRomsCount > atRootCount) {
                romsPrefix = "roms"
                root = nested
            } else {
                romsPrefix = ""
                root = dir
            }

            val folders: Set<String> = runCatching {
                root.listFiles()
                    ?.filter { it.isDirectory }
                    ?.mapNotNull { it.name }
                    ?.toSet()
                    ?: emptySet<String>()
            }.getOrDefault(emptySet<String>())

            return Card(
                treeUri = treeUriFor(volumeId, romsPrefix),
                volume = volumeId,
                distro = distro,
                systems = systems,
                folders = folders,
                romsPrefix = romsPrefix,
                rootPath = root.absolutePath,
            )
        }
        return null
    }

    /** How many of systems.txt's folder names exist as directories under [dir]. */
    private fun systemFoldersPresent(dir: java.io.File, systems: Map<String, String>): Int {
        if (!dir.isDirectory) return 0
        if (systems.isEmpty()) return dir.listFiles()?.count { it.isDirectory } ?: 0
        return systems.keys.count { java.io.File(dir, it).isDirectory }
    }

    /** Parse `folder: Display Name` lines from a JELOS systems.txt. */
    private fun readSystems(file: java.io.File): Map<String, String> = runCatching {
        if (!file.exists()) return@runCatching emptyMap()
        file.readLines().mapNotNull { line ->
            val i = line.indexOf(':')
            if (i <= 0) return@mapNotNull null
            val key = line.substring(0, i).trim()
            val label = line.substring(i + 1).trim()
            if (key.isEmpty() || label.isEmpty()) null else key to label
        }.toMap()
    }.getOrDefault(emptyMap())

    /**
     * Build a SAF tree URI for a path on a volume.
     * Matches the format the system picker itself produces.
     */
    fun treeUriFor(volume: String, path: String): String {
        val docId = if (path.isBlank()) "$volume:" else "$volume:$path"
        val encoded = Uri.encode(docId, "/")
        return "content://com.android.externalstorage.documents/tree/$encoded"
    }

    /**
     * Resolve the console folder to use, preferring folders that exist on the card.
     * Pass every token you have for the ROM (system name, shelf name); the first
     * one that maps to a folder present on the card wins.
     * Returns null when the card has no folder for this console.
     */
    fun resolveFolder(card: Card, vararg tokens: String?): String? {
        val onDisk = card.folders.associateBy { it.lowercase() }
        tokens.forEach { token ->
            val candidates = EmuSystems.foldersFor(token)
            candidates.forEach { c -> onDisk[c.lowercase()]?.let { return it } }
        }
        // An unreadable card (no folder listing) still gets the best guess.
        if (card.folders.isEmpty()) {
            tokens.firstNotNullOfOrNull { EmuSystems.foldersFor(it).firstOrNull() }?.let { return it }
        }
        return null
    }

    /**
     * Like [resolveFolder], but when the system is known and the folder simply
     * does not exist yet, return the name anyway so the caller can create it.
     * Returns null only when we have no idea what the system is.
     */
    fun folderToCreate(card: Card, vararg tokens: String?): String? {
        resolveFolder(card, *tokens)?.let { return it }
        tokens.forEach { token ->
            val candidates = EmuSystems.foldersFor(token).filter { it.isNotBlank() }
            // Prefer the candidate the card's own systems.txt names, else the
            // first — which is the conventional folder (3ds before n3ds).
            candidates.firstOrNull { card.systems.containsKey(it.lowercase()) }?.let { return it }
            candidates.firstOrNull()?.let { return it }
        }
        return null
    }

    /**
     * Does the app hold a usable write grant covering this tree? A grant on an
     * ancestor folder covers every path beneath it, so match segment-wise
     * rather than requiring exact equality.
     */
    fun hasWriteGrant(context: Context, treeUri: String): Boolean {
        val want = Uri.parse(treeUri).lastPathSegment?.let { Uri.decode(it) } ?: return false
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { p ->
                if (!p.isWritePermission) return@any false
                val have = p.uri.lastPathSegment?.let { Uri.decode(it) }
                    ?: return@any false
                have == want || want.startsWith("$have/")
            }
        }.getOrDefault(false)
    }

    /** Does the SAF tree actually open and allow writes? */
    fun canWrite(context: Context, treeUri: String): Boolean = runCatching {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) ?: return false
        tree.exists() && tree.canWrite()
    }.getOrDefault(false)

    /** True when the app can see the card at all (permission granted). */
    fun hasAccess(context: Context, treeUri: String): Boolean = runCatching {
        DocumentFile.fromTreeUri(context, Uri.parse(treeUri))?.exists() == true
    }.getOrDefault(false)
}
