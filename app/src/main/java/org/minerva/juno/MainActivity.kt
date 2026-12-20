package org.minerva.juno

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import org.minerva.juno.data.AppUpdater
import org.minerva.juno.data.Downloads
import org.minerva.juno.data.MinervaApi
import org.minerva.juno.data.RomDetail
import org.minerva.juno.data.Task
import org.minerva.juno.service.DownloadService
import org.minerva.juno.ui.DetailScreen
import org.minerva.juno.data.EmuCard
import org.minerva.juno.data.EmuSystems
import org.minerva.juno.ui.DiscoverScreen
import org.minerva.juno.ui.DiscoverState
import org.minerva.juno.ui.DownloadsScreen
import org.minerva.juno.ui.FolderPickerDialog
import org.minerva.juno.ui.SearchScreen
import org.minerva.juno.ui.SearchState
import org.minerva.juno.ui.SettingsScreen
import org.minerva.juno.ui.SettingsState
import org.minerva.juno.ui.UpdateState
import org.minerva.juno.ui.formatDestinationPath
import org.minerva.juno.ui.theme.Accent
import org.minerva.juno.ui.theme.Archivo
import org.minerva.juno.ui.theme.Bg
import org.minerva.juno.ui.theme.Ink
import org.minerva.juno.ui.theme.JunoTheme
import org.minerva.juno.ui.theme.Label
import org.minerva.juno.ui.theme.Muted
import org.minerva.juno.ui.theme.OnAccent
import org.minerva.juno.ui.theme.SurfaceBar
import org.minerva.juno.ui.HairLine

class MainActivity : ComponentActivity() {

    private lateinit var nav: NavHostController

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLink(intent.data?.toString())
    }

    private val pendingRoute = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            JunoTheme {
                nav = rememberNavController()
                var pendingDownload by remember { mutableStateOf<RomDetail?>(null) }
                var destLabel by remember { mutableStateOf(app.store.destLabel) }
                var showFolderPicker by remember { mutableStateOf(false) }
                val discoverState = remember { DiscoverState() }
                val searchState = remember { SearchState() }
                val downloadsListState = remember { LazyListState() }
                val settingsState = remember { SettingsState() }
                val updateState = remember { UpdateState() }

                fun chooseDestination(thenDownload: RomDetail? = null) {
                    pendingDownload = thenDownload
                    showFolderPicker = true
                }

                // Granting write access to the detected card. Separate from the
                // manual picker so we can tell the two flows apart on return.
                var pendingCardDownload by remember { mutableStateOf<RomDetail?>(null) }
                val cardPicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocumentTree()
                ) { uri: Uri? ->
                    if (uri != null) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                            )
                        }
                        // Re-scan so the folder list matches the tree we can now write.
                        val found = EmuCard.detect(this)
                        if (found != null) app.store.saveCard(found)
                        pendingCardDownload?.let { enqueue(it) }
                    }
                    pendingCardDownload = null
                }

                // The All-files grant is a Settings screen, not an activity
                // result, so finish the interrupted download when we come back.
                val lifecycleOwner = LocalLifecycleOwner.current
                androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                    val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            val queued = pendingCardDownload
                            if (queued != null && cardRoutingReady()) {
                                pendingCardDownload = null
                                enqueue(queued)
                            }
                            val readyApk = updateState.readyApk
                            if (updateState.awaitingInstallPermission && readyApk != null &&
                                AppUpdater.canInstallPackages(this@MainActivity)
                            ) {
                                updateState.awaitingInstallPermission = false
                                runCatching { AppUpdater.installApk(this@MainActivity, readyApk) }
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(obs)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(obs)
                    }
                }

                val route by pendingRoute.collectAsStateWithLifecycle()
                LaunchedEffect(route) {
                    route?.let {
                        nav.navigate(it)
                        pendingRoute.value = null
                    }
                }
                LaunchedEffect(Unit) { handleLink(intent?.data?.toString()) }
                LaunchedEffect(Unit) {
                    if (updateState.latest == null && !updateState.checking) {
                        updateState.checking = true
                        catching { AppUpdater.checkLatest() }
                            .onSuccess { info ->
                                updateState.latest = info
                                updateState.updateAvailable = AppUpdater.isNewer(info.version)
                            }
                        updateState.checking = false
                    }
                }

                Box(Modifier.fillMaxSize()) {
                    Shell(nav, hasUpdate = updateState.updateAvailable) { padding ->
                        NavHost(
                            navController = nav,
                            startDestination = "home",
                            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
                        ) {
                            composable("home") {
                                val banner = updateState.latest?.takeIf {
                                    updateState.updateAvailable && updateState.bannerDismissedTag != it.tag
                                }
                                DiscoverScreen(
                                    state = discoverState,
                                    availableUpdate = banner,
                                    onOpenUpdate = { navigateTab(nav, "settings") },
                                    onDismissUpdate = { updateState.bannerDismissedTag = banner?.tag },
                                    onOpenRom = { id -> nav.navigate("detail/$id") },
                                    onSearch = { navigateTab(nav, "search") },
                                    onTransfers = { navigateTab(nav, "downloads") },
                                )
                            }
                            composable("search") {
                                SearchScreen(
                                    state = searchState,
                                    onOpenRom = { id -> nav.navigate("detail/$id") },
                                )
                            }
                            composable("detail/{id}") { entry ->
                                val id = entry.arguments?.getString("id")?.toLongOrNull() ?: 0L
                                DetailScreen(
                                    romId = id,
                                    destinationLabel = destLabel,
                                    onBack = { nav.popBackStack() },
                                    onChooseDestination = { chooseDestination() },
                                    onDownload = { rom ->
                                        when {
                                            // Card detected + write access: file it silently.
                                            cardRoutingReady() -> enqueue(rom)
                                            // Card detected but no access yet: the SAF
                                            // picker can't reach a card root, so ask for
                                            // All-files access and finish on return.
                                            app.store.autoRoute && cachedCard() != null -> {
                                                pendingCardDownload = rom
                                                requestAllFilesAccess()
                                            }
                                            // No card: fall back to the manual folder.
                                            destinationFor(rom) == null -> chooseDestination(rom)
                                            else -> enqueue(rom)
                                        }
                                    },
                                    onOpenRom = { other -> nav.navigate("detail/$other") },
                                    autoTarget = { rom ->
                                        if (!cardRoutingReady()) null
                                        else cachedCard()?.let { card ->
                                            EmuCard.resolveFolder(card, *tokensFor(rom))?.let { folder ->
                                                EmuSystems.labelFor(folder, card.systems)
                                            }
                                        }
                                    },
                                )
                            }
                            composable("downloads") {
                                DownloadsScreen(
                                    listState = downloadsListState,
                                    onBrowse = { navigateTab(nav, "search") },
                                )
                            }
                            composable("settings") {
                                SettingsScreen(
                                    state = settingsState,
                                    updateState = updateState,
                                    destinationLabel = destLabel,
                                    onChooseDestination = { chooseDestination() },
                                    onGrantCardAccess = {
                                        pendingCardDownload = null
                                        cardPicker.launch(cachedCard()?.treeUri?.let { Uri.parse(it) })
                                    },
                                    onGrantAllFiles = { requestAllFilesAccess() },
                                )
                            }
                        }
                    }

                    if (showFolderPicker) {
                        val initialPath = app.store.destTreeUri
                            ?.let { Uri.parse(it) }
                            ?.takeIf { it.scheme == "file" }
                            ?.path
                        FolderPickerDialog(
                            initialPath = initialPath,
                            onSelect = { path ->
                                val uri = Uri.fromFile(java.io.File(path)).toString()
                                val label = formatDestinationPath(path)
                                app.store.destTreeUri = uri
                                app.store.destLabel = label
                                destLabel = label
                                showFolderPicker = false
                                pendingDownload?.let { enqueue(it) }
                                pendingDownload = null
                            },
                            onDismiss = {
                                showFolderPicker = false
                                pendingDownload = null
                            },
                            onRequestAllFiles = { requestAllFilesAccess() },
                        )
                    }
                }
            }
        }
    }

    private fun enqueue(rom: RomDetail) {
        val (tree, label) = destinationFor(rom) ?: return
        // When the tree IS the console folder, the ROM goes straight into it.
        val subfolder = if (app.store.autoRoute) {
            cachedCard()?.let { card -> EmuCard.folderToCreate(card, *tokensFor(rom)) }
        } else null
        val task = Task(
            id = DownloadService.newTaskId(),
            romId = rom.id,
            fileName = rom.fileName,
            fullPath = rom.fullPath,
            size = rom.size,
            md5 = rom.md5,
            torrentPath = rom.torrentPath,
            magnet = rom.magnet,
            soIndex = rom.soId,
            destTreeUri = tree,
            destTreeLabel = label,
            destSubfolder = subfolder,
        )
        Downloads.put(task)
        DownloadService.start(this, task.id)
        navigateTab(nav, "downloads")
    }

    /**
     * Where this ROM should land.
     *
     * With auto-routing on and a card detected, this is the console folder on
     * the card (`.../roms/snes`), so the ROM is playable the moment it lands.
     * Otherwise it falls back to the folder the user picked by hand.
     */
    private fun destinationFor(rom: RomDetail): Pair<String, String>? {
        val store = app.store
        if (store.autoRoute) {
            val card = cachedCard()
            val direct = card != null && EmuCard.hasAllFiles() && card.rootPath.isNotBlank()
            val saf = card != null && EmuCard.hasWriteGrant(this, card.treeUri)
            if (card != null && (direct || saf)) {
                // Prefer a folder that already exists; otherwise take the best
                // guess and let the service create it. Never fall through to
                // the bare ROMs root — that hides the ROM from every emulator.
                // If we truly can't tell what the system is, return null so the
                // UI asks the user for a destination instead of lying.
                val folder = EmuCard.folderToCreate(card, *tokensFor(rom))
                    ?: return null
                val label = EmuSystems.labelFor(folder, card.systems)
                // Direct access targets the card root; `destSubfolder` is the
                // console folder. SAF targets the granted roms tree.
                val base = if (direct) "file://${card.rootPath}" else card.treeUri
                return base to label
            }
        }
        val tree = store.destTreeUri ?: return null
        return tree to (store.destLabel ?: "folder")
    }

    /** Every console token we know for a ROM: the record's, the shelf, the file name. */
    private fun tokensFor(rom: RomDetail): Array<String?> =
        arrayOf(rom.console, rom.shelfHint, rom.nameHint)

    /**
     * True when auto-routing is on, a card is detected, and we can actually
     * write into it — either via All-files access (the normal case: the card
     * root holds the emulators' folders) or a legacy SAF grant.
     */
    private fun cardRoutingReady(): Boolean {
        val store = app.store
        if (!store.autoRoute) return false
        val card = cachedCard() ?: return false
        return (EmuCard.hasAllFiles() && card.rootPath.isNotBlank()) ||
            EmuCard.hasWriteGrant(this, card.treeUri)
    }

    /** Open the system page where the user toggles "All files access" for Juno. */
    private fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val app = Intent(
            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(app) }.onFailure {
            runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }


    /** Rebuild the cached card descriptor from prefs, verifying it still exists. */
    private fun cachedCard(): EmuCard.Card? {
        val store = app.store
        val volume = store.cardVolume ?: return null
        val uri = store.cardTreeUri
        val rootPath = store.cardRootPath
        // With All-files access we don't need (and can't get) a SAF grant on the
        // card root; otherwise fall back to requiring the granted roms tree.
        val direct = EmuCard.hasAllFiles() && !rootPath.isNullOrBlank()
        if (!direct && (uri == null || !EmuCard.hasAccess(this, uri))) return null
        return EmuCard.Card(
            treeUri = uri ?: "",
            volume = volume,
            distro = store.cardDistro ?: "Emulation card",
            systems = store.cardSystems(),
            folders = store.cardFolders(),
            romsPrefix = store.cardRomsPrefix,
            rootPath = rootPath ?: "",
        )
    }

    /** Handles juno://rom/<id> and bare magnet links from outside the app. */
    private fun handleLink(link: String?) {
        if (link == null || link == lastHandledLink) return
        lastHandledLink = link
        Regex("""juno://rom/(\d+)""").find(link)?.groupValues?.get(1)?.toLongOrNull()?.let { id ->
            pendingRoute.value = "detail/$id"
            return
        }
        handleMagnet(link)
    }

    /** Bare magnet links carry no file name, so they ride the swarm metadata path. */
    private fun handleMagnet(magnet: String) {
        if (!magnet.startsWith("magnet:")) return
        if (sentMagnet == magnet) return
        sentMagnet = magnet
        val so = Regex("""[?&]so=(\d+)""").find(magnet)?.groupValues?.get(1)?.toIntOrNull() ?: -1
        val tree = app.store.destTreeUri ?: return
        val task = Task(
            id = DownloadService.newTaskId(),
            romId = 0L,
            fileName = "Magnet ${magnet.substringAfter("btih:").take(8)}",
            fullPath = "",
            size = 0L,
            md5 = null,
            torrentPath = null,
            magnet = magnet,
            soIndex = so,
            destTreeUri = tree,
            destTreeLabel = app.store.destLabel ?: "folder",
        )
        Downloads.put(task)
        DownloadService.start(this, task.id)
        pendingRoute.value = "downloads"
    }

    private companion object {
        var sentMagnet: String? = null
        var lastHandledLink: String? = null
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Home", Icons.Outlined.Home),
    Tab("search", "Search", Icons.Outlined.Search),
    Tab("downloads", "Downloads", Icons.Outlined.Download),
    Tab("settings", "Settings", Icons.Outlined.Settings),
)

private fun navigateTab(nav: NavHostController, route: String) {
    nav.navigate(route) {
        popUpTo(nav.graph.startDestinationId) {
            inclusive = false
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Warm, calm bottom bar with soft rounded apricot pill indicator.
 */
@Composable
private fun Shell(
    nav: NavHostController,
    hasUpdate: Boolean = false,
    content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit,
) {
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val prevRoute = nav.previousBackStackEntry?.destination?.route
    val tasks by Downloads.tasks.collectAsStateWithLifecycle()
    val active = tasks.count { it.state.isActive }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            Column(Modifier.background(SurfaceBar)) {
                HairLine()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(64.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { tab ->
                        val selected = route == tab.route ||
                            (route?.startsWith("detail") == true &&
                                tab.route == (if (prevRoute == "search") "search" else "home"))
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable { navigateTab(nav, tab.route) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(52.dp)
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) Accent.copy(alpha = 0.18f) else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) Accent else Muted,
                                    modifier = Modifier.size(20.dp),
                                )
                                if (tab.route == "downloads" && active > 0) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 2.dp, end = 6.dp)
                                            .size(15.dp)
                                            .clip(CircleShape)
                                            .background(Accent),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (active > 9) "9+" else "$active",
                                            fontFamily = Archivo,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 9.sp,
                                            color = OnAccent,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                if (tab.route == "settings" && hasUpdate) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 4.dp, end = 10.dp)
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(Accent)
                                    )
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = tab.label,
                                style = Label.copy(fontSize = 11.sp),
                                color = if (selected) Accent else Muted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
    ) { padding -> content(padding) }
}
