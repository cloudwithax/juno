package org.minerva.juno.ui

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.minerva.juno.data.EmuCard
import org.minerva.juno.ui.theme.Accent
import org.minerva.juno.ui.theme.Amber
import org.minerva.juno.ui.theme.Archivo
import org.minerva.juno.ui.theme.Bg
import org.minerva.juno.ui.theme.Body
import org.minerva.juno.ui.theme.CardTitle
import org.minerva.juno.ui.theme.Err
import org.minerva.juno.ui.theme.Faint
import org.minerva.juno.ui.theme.Hair
import org.minerva.juno.ui.theme.HairStrong
import org.minerva.juno.ui.theme.Ink
import org.minerva.juno.ui.theme.Label
import org.minerva.juno.ui.theme.Mono
import org.minerva.juno.ui.theme.MonoSmall
import org.minerva.juno.ui.theme.Muted
import org.minerva.juno.ui.theme.Panel
import org.minerva.juno.ui.theme.PanelHi
import org.minerva.juno.ui.theme.SurfaceBar
import org.minerva.juno.ui.theme.Title
import java.io.File

@Immutable
private data class StorageVolumeEntry(
    val path: String,
    val label: String,
    val isRemovable: Boolean,
    val icon: ImageVector,
)

@Immutable
private data class DirEntry(
    val file: File,
    val name: String,
    val childCount: Int,
)

private fun detectStorageVolumes(context: Context): List<StorageVolumeEntry> {
    val volumes = mutableListOf<StorageVolumeEntry>()
    val seen = mutableSetOf<String>()

    fun add(path: String, label: String, isRemovable: Boolean, icon: ImageVector) {
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return
        val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        if (!seen.add(canonical)) return
        volumes.add(StorageVolumeEntry(dir.absolutePath, label, isRemovable, icon))
    }

    val internal = Environment.getExternalStorageDirectory()
    add(internal.absolutePath, "Internal Storage", false, Icons.Filled.Smartphone)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val sm = context.getSystemService(StorageManager::class.java)
        sm?.storageVolumes?.forEach { vol ->
            val dir = vol.directory ?: return@forEach
            val desc = vol.getDescription(context).orEmpty().ifBlank { dir.name }
            val removable = vol.isRemovable || !vol.isPrimary
            val label = if (vol.isPrimary) "Internal Storage" else desc
            val icon = if (removable) Icons.Filled.SdCard else Icons.Filled.Smartphone
            add(dir.absolutePath, label, removable, icon)
        }
    }

    listOf("/storage/sdcard1", "/storage/extSdCard", "/storage/SD_CARD").forEach { sdPath ->
        add(sdPath, "SD Card", true, Icons.Filled.SdCard)
    }

    val storageDir = File("/storage")
    if (storageDir.exists() && storageDir.canRead()) {
        storageDir.listFiles()
            ?.filter { it.isDirectory && it.canRead() && it.name != "emulated" && it.name != "self" }
            ?.sortedBy { it.name.lowercase() }
            ?.forEach { dir ->
                val isSd = dir.name.contains("sd", ignoreCase = true) ||
                    dir.name.matches(Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}"))
                add(
                    dir.absolutePath,
                    if (isSd) "SD Card (${dir.name})" else dir.name,
                    isSd,
                    if (isSd) Icons.Filled.SdCard else Icons.Filled.Storage,
                )
            }
    }

    return volumes
}

/** Short human-readable label for a filesystem destination path. */
fun formatDestinationPath(path: String): String {
    val internal = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
    return when {
        path == internal -> "Internal Storage"
        path.startsWith("$internal/") -> "Internal/${path.removePrefix("$internal/")}"
        path.startsWith("/storage/") -> path.removePrefix("/storage/")
        else -> path
    }
}

@Composable
fun FolderPickerDialog(
    initialPath: String? = null,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    onRequestAllFiles: () -> Unit,
) {
    val context = LocalContext.current
    var hasAllFiles by remember { mutableStateOf(EmuCard.hasAllFiles()) }

    val startPath = remember(initialPath) {
        val candidate = initialPath?.takeIf { it.isNotBlank() }?.let(::File)
        if (candidate != null && candidate.isDirectory && candidate.canRead()) candidate.absolutePath
        else null
    }

    var currentPath by rememberSaveable {
        mutableStateOf(startPath ?: Environment.getExternalStorageDirectory().absolutePath)
    }
    var showingVolumes by rememberSaveable { mutableStateOf(startPath == null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderError by remember { mutableStateOf<String?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = EmuCard.hasAllFiles()
                if (now != hasAllFiles) {
                    hasAllFiles = now
                    refreshTick++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    var storageVolumes by remember { mutableStateOf<List<StorageVolumeEntry>>(emptyList()) }
    LaunchedEffect(hasAllFiles, refreshTick) {
        storageVolumes = withContext(Dispatchers.IO) { detectStorageVolumes(context) }
    }

    val volumePaths = remember(storageVolumes) { storageVolumes.map { it.path }.toSet() }
    val isAtRoot = showingVolumes || currentPath == "/"

    var directories by remember { mutableStateOf<List<DirEntry>>(emptyList()) }
    var loadingDirs by remember { mutableStateOf(false) }

    LaunchedEffect(currentPath, showingVolumes, hasAllFiles, refreshTick) {
        if (showingVolumes || !hasAllFiles) {
            directories = emptyList()
            return@LaunchedEffect
        }
        loadingDirs = true
        directories = withContext(Dispatchers.IO) {
            val dir = File(currentPath)
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()
                    ?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.map { file ->
                        val childDirs = file.listFiles()?.count {
                            it.isDirectory && !it.name.startsWith(".")
                        } ?: 0
                        DirEntry(file, file.name, childDirs)
                    }
                    ?.sortedBy { it.name.lowercase() }
                    ?: emptyList()
            } else {
                emptyList()
            }
        }
        loadingDirs = false
    }

    fun navigateUp() {
        if (showingVolumes) {
            onDismiss()
            return
        }
        if (currentPath in volumePaths || currentPath == "/storage") {
            showingVolumes = true
            return
        }
        val parent = File(currentPath).parentFile
        if (parent != null && parent.canRead() && parent.path != "/") {
            currentPath = parent.absolutePath
        } else {
            showingVolumes = true
        }
    }

    BackHandler { navigateUp() }

    val parentFile = remember(currentPath, volumePaths) {
        if (currentPath in volumePaths || currentPath == "/storage") null
        else File(currentPath).parentFile?.takeIf { it.canRead() && it.path != "/" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .navigationBarsPadding(),
    ) {
        // Warm SurfaceBar header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceBar)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(PanelHi)
                    .border(1.dp, Hair, CircleShape)
                    .clickable { navigateUp() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = if (showingVolumes) "Close" else "Back",
                    tint = Ink,
                    modifier = Modifier.size(18.dp),
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Select Folder",
                    style = Title.copy(fontSize = 17.sp),
                    color = Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isAtRoot) "Choose a storage volume" else currentPath,
                    style = MonoSmall,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!isAtRoot && hasAllFiles && currentPath != "/storage") {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(PanelHi)
                        .border(1.dp, Hair, CircleShape)
                        .clickable {
                            newFolderError = null
                            showNewFolderDialog = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.CreateNewFolder,
                        contentDescription = "New folder",
                        tint = Accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onDismiss) {
                Text("Cancel", style = Label, color = Muted)
            }
        }

        HairLine()

        if (!hasAllFiles) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                SoftCard {
                    Text("Storage access required", style = Label, color = Amber)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Allow Juno to browse device storage",
                        style = Title,
                        color = Ink,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Grant All-files access so Juno can browse internal storage and SD cards " +
                            "and save games directly to any folder you choose.",
                        style = Body,
                        color = Muted,
                    )
                    Spacer(Modifier.height(18.dp))
                    PrimaryButton("Grant files access") { onRequestAllFiles() }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                item { Spacer(Modifier.height(8.dp)) }

                if (isAtRoot) {
                    item { SectionLabel("Storage Devices") }

                    items(storageVolumes, key = { it.path }) { volume ->
                        VolumeRow(
                            volume = volume,
                            onClick = {
                                currentPath = volume.path
                                showingVolumes = false
                            },
                        )
                    }

                    item { SectionLabel("Browse") }

                    item {
                        VolumeRow(
                            volume = StorageVolumeEntry(
                                path = "/storage",
                                label = "File System Root",
                                isRemovable = false,
                                icon = Icons.Filled.Storage,
                            ),
                            onClick = {
                                currentPath = "/storage"
                                showingVolumes = false
                            },
                        )
                    }
                } else {
                    item {
                        GoUpRow(
                            label = if (parentFile != null) "Go to parent folder" else "Storage devices",
                            subtitle = parentFile?.let { it.name.ifEmpty { it.absolutePath } }
                                ?: "Switch internal storage / SD card",
                            onClick = { navigateUp() },
                        )
                    }

                    item {
                        SectionLabel(File(currentPath).name.ifEmpty { currentPath })
                    }

                    if (loadingDirs) {
                        item {
                            Text(
                                text = "Reading folder…",
                                style = Body,
                                color = Muted,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
                            )
                        }
                    } else if (directories.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "No subfolders here",
                                    style = Body,
                                    color = Muted,
                                )
                            }
                        }
                    } else {
                        items(directories, key = { it.file.absolutePath }) { entry ->
                            DirectoryRow(
                                entry = entry,
                                onClick = { currentPath = entry.file.absolutePath },
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }

            if (!isAtRoot && currentPath != "/storage") {
                HairLine()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceBar)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Save here", style = Label.copy(fontSize = 11.sp), color = Muted)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = formatDestinationPath(currentPath),
                            style = CardTitle,
                            color = Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PrimaryButton("Use Folder", icon = Icons.Filled.Check) {
                        onSelect(currentPath)
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = Panel,
            titleContentColor = Ink,
            textContentColor = Muted,
            title = { Text("New folder", style = Title, color = Ink) },
            text = {
                Column {
                    Text(currentPath, style = MonoSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PanelHi)
                            .border(1.dp, HairStrong, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                    ) {
                        if (folderName.isEmpty()) {
                            Text("roms", style = Mono, color = Faint)
                        }
                        BasicTextField(
                            value = folderName,
                            onValueChange = {
                                folderName = it.replace("/", "")
                                newFolderError = null
                            },
                            singleLine = true,
                            textStyle = Mono.copy(color = Ink),
                            cursorBrush = SolidColor(Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    newFolderError?.let { err ->
                        Spacer(Modifier.height(6.dp))
                        Text(err, style = Body.copy(fontSize = 12.sp), color = Err)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = folderName.trim()
                        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") {
                            newFolderError = "Enter a valid folder name"
                            return@TextButton
                        }
                        val target = File(currentPath, trimmed)
                        if (target.exists()) {
                            if (target.isDirectory) {
                                currentPath = target.absolutePath
                                showNewFolderDialog = false
                            } else {
                                newFolderError = "A file with that name already exists"
                            }
                        } else if (target.mkdirs()) {
                            currentPath = target.absolutePath
                            refreshTick++
                            showNewFolderDialog = false
                        } else {
                            newFolderError = "Could not create folder here"
                        }
                    },
                ) {
                    Text("Create", style = Label, color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) {
                    Text("Cancel", style = Label, color = Muted)
                }
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = Label,
        color = Muted,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

@Composable
private fun GoUpRow(
    label: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Panel)
            .border(1.dp, Hair, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(PanelHi),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Go up",
                tint = Ink,
                modifier = Modifier.size(19.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = CardTitle, color = Ink)
            Text(
                text = subtitle,
                style = MonoSmall,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VolumeRow(
    volume: StorageVolumeEntry,
    onClick: () -> Unit,
) {
    val tint = if (volume.isRemovable) Amber else Accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Panel)
            .border(1.dp, Hair, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = volume.icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = volume.label,
                style = CardTitle.copy(fontSize = 14.5.sp),
                color = Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = volume.path,
                style = MonoSmall,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = "Open",
            tint = Faint,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun DirectoryRow(
    entry: DirEntry,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Panel)
            .border(1.dp, Hair, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = "Folder",
                tint = Accent,
                modifier = Modifier.size(20.dp),
            )
        }

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                fontFamily = Archivo,
                fontWeight = FontWeight.Medium,
                fontSize = 14.5.sp,
                color = Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.childCount > 0) {
                Text(
                    text = "${entry.childCount} subfolder${if (entry.childCount != 1) "s" else ""}",
                    style = MonoSmall,
                    color = Muted,
                )
            }
        }

        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = "Open",
            tint = Faint,
            modifier = Modifier.size(18.dp),
        )
    }
}
