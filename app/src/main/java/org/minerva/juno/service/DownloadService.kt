package org.minerva.juno.service

import org.minerva.juno.catching
import org.minerva.juno.readable

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.IBinder
import android.os.PowerManager
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.minerva.juno.CHANNEL
import org.minerva.juno.MainActivity
import org.minerva.juno.R
import org.minerva.juno.BuildConfig
import org.minerva.juno.app
import org.minerva.juno.data.ArchiveExtractor
import org.minerva.juno.data.Downloads
import org.minerva.juno.data.MinervaApi
import org.minerva.juno.data.Task
import org.minerva.juno.data.TaskState
import org.minerva.juno.data.humanBytes
import org.minerva.juno.torrent.TorrentEngine
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * Owns the transfer session. Downloads are strictly one at a time: the queue
 * moves on as soon as the current item finishes, fails or is cancelled.
 */
class DownloadService : Service() {

    private lateinit var engine: TorrentEngine
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var runner: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiReceiver: ConnectivityManager.NetworkCallback? = null

    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        engine = TorrentEngine(this)
        startForeground(FOREGROUND_ID, buildNotification("Preparing", null, 0, 0, indeterminate = true))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> intent.getStringExtra(EXTRA_TASK)?.let(::startTask)
            ACTION_PAUSE -> intent.getStringExtra(EXTRA_TASK)?.let(::pauseTask)
            ACTION_CANCEL -> intent.getStringExtra(EXTRA_TASK)?.let(::cancelTask)
            ACTION_RETRY -> intent.getStringExtra(EXTRA_TASK)?.let(::retryTask)
        }
        if (Downloads.activeCount() == 0 && runner?.isActive != true) stopSelf()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runner?.cancel()
        releaseWifiWatch()
        engine.stop()
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    // ---- queue -----------------------------------------------------------------

    private fun startTask(taskId: String) {
        val task = Downloads.find(taskId) ?: return
        Downloads.update(taskId) { it.copy(state = TaskState.QUEUED, error = null) }
        if (runner?.isActive == true) return
        runner = scope.launch { drainQueue() }
    }

    private fun retryTask(taskId: String) {
        Downloads.update(taskId) { it.copy(state = TaskState.QUEUED, error = null, done = 0, total = 0) }
        startTask(taskId)
    }

    private fun pauseTask(taskId: String) {
        val task = Downloads.find(taskId) ?: return
        if (task.state.isActive) {
            Downloads.update(taskId) { it.copy(state = TaskState.PAUSED, rate = 0) }
        }
    }

    private fun cancelTask(taskId: String) {
        val task = Downloads.find(taskId) ?: return
        if (task.state != TaskState.CANCELED) {
            Downloads.update(taskId) { it.copy(state = TaskState.CANCELED, rate = 0, note = "Cancelled") }
        }
    }

    private suspend fun drainQueue() {
        while (scope.isActive) {
            val next = Downloads.current().firstOrNull { it.state == TaskState.QUEUED }
            if (next == null) {
                cleanupAfterQueue()
                return
            }
            catching { transfer(next.id) }
            if (Downloads.current().none { it.state == TaskState.QUEUED }) {
                cleanupAfterQueue()
                return
            }
        }
    }

    private fun cleanupAfterQueue() {
        releaseWakeLock()
        releaseWifiWatch()
        engine.stop()
        stopSelf()
    }

    // ---- the transfer ----------------------------------------------------------

    private suspend fun transfer(taskId: String) {
        val task = Downloads.find(taskId) ?: return
        var current = task
        var staged: File? = null
        var handle: TorrentHandle? = null

        suspend fun fail(message: String) {
            Downloads.update(taskId) { it.copy(state = TaskState.FAILED, error = message, rate = 0) }
            staged?.delete()
        }

        try {
            engine.start(app.store.limitKbps)
            acquireWakeLock()

            Downloads.update(taskId) { it.copy(state = TaskState.FETCHING) }
            notifyProgress("Resolving", current, indeterminate = true)

            if (current.torrentPath == null) {
                current = current.copy(torrentPath = MinervaApi.deriveTorrentPath(current.fullPath))
            }

            if (current.romId > 0 && (current.md5 == null || current.size <= 0L)) {
                // The detail endpoint is the fragile part of the archive; never block on it.
                runCatching {
                    kotlinx.coroutines.withTimeoutOrNull(25_000) { MinervaApi.detail(current.romId) }
                }
                    .onSuccess { detail ->
                        if (detail == null) return@onSuccess
                        current = current.copy(
                            md5 = current.md5 ?: detail.md5,
                            torrentPath = current.torrentPath ?: detail.torrentPath,
                            size = if (current.size > 0) current.size else detail.size,
                        )
                        Downloads.update(taskId) { it.copy(md5 = current.md5, size = current.size) }
                    }
            }

            if (current.size > 0L) {
                Downloads.update(taskId) { it.copy(total = current.size) }
            }

            if (current.torrentPath == null && current.magnet == null) {
                fail("The archive has no torrent for this file")
                return
            }
            Downloads.update(taskId) { it.copy(state = TaskState.DOWNLOADING) }

            val candidates = (listOfNotNull(current.torrentPath) + MinervaApi.torrentCandidates(current.fullPath))
                .distinct()
            var bytes: ByteArray? = null
            for (candidate in candidates) {
                bytes = catching { MinervaApi.torrentBytes(candidate) }.getOrNull()
                if (bytes != null) break
            }
            val magnet = current.magnet
            if (bytes == null && magnet != null) {
                // Last resort: ask the swarm for the collection's metadata.
                bytes = engine.fetchMagnet(MinervaApi.withTrackers(magnet))
            }
            if (bytes == null) {
                fail("Could not fetch the collection — the archive or the swarm is not answering")
                return
            }
            val info = TorrentInfo(bytes)
            if (!info.isValid) {
                fail("Torrent file is unreadable")
                return
            }

            if (BuildConfig.DEBUG) {
                android.util.Log.d(
                    "JunoDL",
                    "torrent files=${info.numFiles()} pieces=${info.numPieces()} so=${current.soIndex}",
                )
            }
            val index = resolveIndex(info, current)
            if (index < 0) {
                fail("File is not inside this torrent")
                return
            }
            if (Downloads.find(taskId)?.state == TaskState.CANCELED) return

            val size = TorrentEngine.fileSize(info, index)
            val realName = TorrentEngine.filePath(info, index).substringAfterLast('/')
            Downloads.update(taskId) {
                it.copy(
                    fileName = if (it.fullPath.isBlank()) realName else it.fileName,
                    size = size,
                    total = size,
                )
            }

            val stagingRoot = stagingDir()
            if (!hasSpace(stagingRoot, size)) {
                fail("Not enough free space (${humanBytes(size)} needed)")
                return
            }

            handle = engine.add(info, stagingRoot, index)

            // Wait for peers: if the device is on mobile data, hold off when asked.
            if (app.store.wifiOnly && !onWifi()) {
                handle.pause()
                Downloads.update(taskId) { it.copy(state = TaskState.WAITING_WIFI) }
                notifyProgress("Waiting for Wi-Fi", current, 0, 0, indeterminate = true)
                awaitWifi()
                if (Downloads.find(taskId)?.state == TaskState.CANCELED) {
                    handlePause(handle)
                    return
                }
                Downloads.update(taskId) { it.copy(state = TaskState.DOWNLOADING) }
                handle.resume()
            }

            while (true) {
                val live = Downloads.find(taskId)
                if (live == null || live.state == TaskState.CANCELED) {
                    engine.remove(handle)
                    return
                }
                if (live.state == TaskState.PAUSED) {
                    handle.pause()
                    engine.saveResume(handle)
                    notifyProgress("Paused", live, live.done, live.total)
                    while (Downloads.find(taskId)?.state == TaskState.PAUSED) {
                        delay(400)
                        if (Downloads.find(taskId) == null) break
                    }
                    if (Downloads.find(taskId)?.state != TaskState.DOWNLOADING) {
                        handle.resume()
                        Downloads.update(taskId) { it.copy(state = TaskState.DOWNLOADING) }
                    }
                    continue
                }

                val status = handle.status()
                val progress = handle.fileProgress(TorrentHandle.PIECE_GRANULARITY)
                val done = if (index < progress.size) progress[index].coerceAtMost(size) else 0L
                Downloads.update(taskId) {
                    it.copy(done = done, total = size,
                        rate = status.downloadRate().toLong(), peers = status.numPeers())
                }
                notifyProgress("Downloading", Downloads.find(taskId)!!, done, size)

                if (status.isFinished) break
                if (status.errorCode().value != 0) {
                    fail(status.errorCode().message)
                    engine.remove(handle)
                    return
                }
                delay(500)
            }

            // Located where libtorrent wrote it.
            val file = File(stagingRoot, TorrentEngine.filePath(info, index))
            staged = file
            if (!file.exists()) {
                fail("Finished but the file is missing")
                return
            }
            engine.saveResume(handle)
            engine.remove(handle)
            handle = null

            Downloads.update(taskId) { it.copy(state = TaskState.VERIFYING, rate = 0) }
            notifyProgress("Verifying", current, 1, 1)

            val expected = current.md5
            if (expected != null) {
                val actual = md5(file)
                if (!actual.equals(expected, ignoreCase = true)) {
                    file.delete()
                    Downloads.update(taskId) {
                        it.copy(state = TaskState.FAILED, error = "Checksum mismatch — dump is corrupt")
                    }
                    return
                }
            }

            stagingRoot.listFiles { f -> f.name.endsWith(".parts") }?.forEach { it.delete() }

            Downloads.update(taskId) { it.copy(state = TaskState.COPYING) }
            notifyProgress("Copying to destination", current, 0, 1, indeterminate = true)

            val copied = withContext(Dispatchers.IO) { copyToDestination(file, current) }
            if (copied == null) {
                Downloads.update(taskId) {
                    it.copy(
                        state = TaskState.FAILED,
                        error = "Could not write to the card — grant files access and retry",
                    )
                }
                return
            }

            // Confirm it is really on the card before calling it done.
            val landed = withContext(Dispatchers.IO) { destinationHas(current, copied, file.length()) }
            if (!landed) {
                Downloads.update(taskId) {
                    it.copy(
                        state = TaskState.FAILED,
                        error = "File did not appear in ${current.destTreeLabel} — check the card",
                    )
                }
                return
            }

            file.delete()
            engine.resumeFile(info.infoHash().toString()).delete()
            pruneEmptyDirs(stagingRoot)

            // Zipped payloads are useless to most emulators, so unpack them in
            // place — except where the archive *is* the ROM (arcade sets, PC
            // and engine titles). A failure here never undoes the download.
            var note = if (expected != null) "MD5 verified" else "torrent hashes verified"
            note = withContext(Dispatchers.IO) { extractIfNeeded(current, copied, note, taskId) }

            Downloads.update(taskId) {
                it.copy(
                    state = TaskState.DONE,
                    done = size,
                    total = size,
                    rate = 0,
                    note = note,
                )
            }
            notifyProgress("Saved", Downloads.find(taskId)!!, size, size)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            handle?.let { runCatching { engine.saveResume(it) } }
            throw ce
        } catch (t: Throwable) {
            if (Downloads.find(taskId)?.state?.isTerminal != true) {
                fail(t.readable(t.javaClass.simpleName))
            }
        } finally {
            handle?.let { runCatching { engine.saveResume(it) } }
        }
    }

    private fun handlePause(handle: TorrentHandle) = runCatching { handle.pause() }.getOrDefault(Unit)

    private fun resolveIndex(info: TorrentInfo, task: Task): Int {
        // Magnet links carry an index but no name — trust the index there.
        if (task.soIndex in 0 until info.numFiles() &&
            (task.fullPath.isBlank() || TorrentEngine.filePath(info, task.soIndex).endsWith(task.fileName))
        ) return task.soIndex

        for (i in 0 until info.numFiles()) {
            val path = TorrentEngine.filePath(info, i)
            if (path == task.fullPath.trimStart('.', '/') || path.endsWith("/${task.fileName}")) return i
        }
        return -1
    }

    // ---- storage ---------------------------------------------------------------

    private fun stagingDir(): File =
        (getExternalFilesDir(null) ?: filesDir).resolve("staging").apply { mkdirs() }

    /** Removes the (now empty) save-path tree the engine created. */
    private fun pruneEmptyDirs(root: File) {
        val children = root.listFiles() ?: return
        children.forEach { child -> if (child.isDirectory) pruneEmptyDirs(child) }
        if (root.listFiles()?.isEmpty() != false) root.delete()
    }

    private fun hasSpace(dir: File, size: Long): Boolean = runCatching {
        val stat = StatFs(dir.absolutePath)
        stat.availableBytes > size + (256L * 1024 * 1024)
    }.getOrDefault(true)

    /**
     * Unpack [name] inside the task's destination folder when it is an archive
     * and the console wants a raw ROM. Returns the note to show on the task.
     */
    private fun extractIfNeeded(task: Task, name: String, note: String, taskId: String): String {
        val uri = Uri.parse(task.destTreeUri)
        // Only the direct-file path supports extraction; SAF trees stay as-is.
        if (uri.scheme != "file") return note
        if (!ArchiveExtractor.isArchive(name)) return note

        val folder = task.destSubfolder?.takeIf { it.isNotBlank() }
        if (!ArchiveExtractor.shouldExtract(folder)) return note

        val dir = if (folder == null) File(uri.path!!) else File(uri.path!!, folder)
        val archive = File(dir, name)
        if (!archive.isFile) return note

        Downloads.update(taskId) { it.copy(state = TaskState.EXTRACTING) }
        Downloads.find(taskId)?.let { notifyProgress("Extracting", it, 0, 1, indeterminate = true) }

        val result = runCatching { ArchiveExtractor.extract(archive, dir) }.getOrNull()
            ?: return "$note · archive not extracted"
        if (result.files.isEmpty()) return "$note · archive was empty"
        return "$note · ${result.summary}"
    }

    /**
     * Copy the staged file into its destination. Returns the final file name
     * (the destination may rename it to avoid a clash), or null on failure.
     *
     * A `file://` tree means we hold All-files access and target the card root
     * directly (how PPSSPP and the other emulators read their ROMs); a
     * `content://` tree is the older SAF path.
     */
    private fun copyToDestination(source: File, task: Task): String? {
        val uri = Uri.parse(task.destTreeUri)
        return if (uri.scheme == "file") copyToFileTree(source, task, uri) else copyViaSaf(source, task)
    }

    private fun copyToFileTree(source: File, task: Task, uri: Uri): String? = runCatching {
        val root = File(uri.path ?: return null)
        val dir = task.destSubfolder?.takeIf { it.isNotBlank() }
            ?.let { File(root, it) } ?: root
        if (!dir.isDirectory && !dir.mkdirs()) return null
        if (!dir.canWrite()) return null

        val target = uniqueFile(dir, source.name)
        source.inputStream().use { input ->
            target.outputStream().use { out -> input.copyTo(out, 1 shl 16) }
        }
        if (target.length() != source.length()) {
            runCatching { target.delete() }
            null
        } else target.name
    }.getOrElse { null }

    private fun copyViaSaf(source: File, task: Task): String? = runCatching {
        val root = DocumentFile.fromTreeUri(this, Uri.parse(task.destTreeUri)) ?: return null
        if (!root.canWrite()) return null

        // File into the console folder (roms/snes, roms/x68000, …) so the ROM is
        // playable the moment it lands. If the tree is already that folder we
        // don't descend again, or we'd end up with roms/snes/snes.
        val sub = task.destSubfolder?.takeIf { it.isNotBlank() }
        val tree = when {
            sub == null -> root
            root.name?.equals(sub, ignoreCase = true) == true -> root
            else -> ensureFolder(root, sub) ?: return null
        }

        val name = uniqueName(tree, source.name)
        val doc = tree.createFile(mimeOf(name), name) ?: return null
        contentResolver.openOutputStream(doc.uri, "w").use { out ->
            requireNotNull(out) { "no output stream" }
            source.inputStream().use { input -> input.copyTo(out, 1 shl 16) }
        }

        // A document that reports 0 bytes right after createFile is not proof of
        // success — re-stat, and fall back to reading the length back.
        val written = doc.length()
        val ok = written == source.length() ||
            (written == 0L && tree.findFile(name)?.length() == source.length())
        if (!ok) runCatching { doc.delete() }
        if (ok) name else null
    }.getOrElse { null }

    /** Is the file actually present, at full size, in the task's destination? */
    private fun destinationHas(task: Task, name: String, size: Long): Boolean = runCatching {
        val uri = Uri.parse(task.destTreeUri)
        if (uri.scheme == "file") {
            val root = File(uri.path ?: return false)
            val dir = task.destSubfolder?.takeIf { it.isNotBlank() }
                ?.let { File(root, it) } ?: root
            val f = File(dir, name)
            return f.exists() && f.length() == size
        }
        val root = DocumentFile.fromTreeUri(this, uri) ?: return false
        val sub = task.destSubfolder?.takeIf { it.isNotBlank() }
        val tree = when {
            sub == null -> root
            root.name?.equals(sub, ignoreCase = true) == true -> root
            else -> root.findFile(sub)?.takeIf { it.isDirectory } ?: return false
        }
        val doc = tree.findFile(name) ?: return false
        doc.length() == size
    }.getOrDefault(false)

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

    /**
     * Open (creating if needed) a nested folder under the card root.
     * SAF will not create intermediate directories, so each segment is ensured in turn.
     */
    private fun ensureFolder(root: DocumentFile, path: String): DocumentFile? {
        var current = root
        path.split('/').filter { it.isNotBlank() }.forEach { segment ->
            val existing = current.findFile(segment)
            current = when {
                existing == null -> current.createDirectory(segment) ?: return null
                existing.isDirectory -> existing
                else -> return null
            }
        }
        return current
    }

    private fun uniqueName(tree: DocumentFile, name: String): String {
        if (tree.findFile(name) == null) return name
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var n = 2
        while (true) {
            val candidate = if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext"
            if (tree.findFile(candidate) == null) return candidate
            n++
        }
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "zip" -> "application/zip"
        "7z" -> "application/x-7z-compressed"
        "rar" -> "application/x-rar-compressed"
        "iso" -> "application/x-iso9660-image"
        "cue" -> "application/x-cue"
        "bin" -> "application/octet-stream"
        "chd" -> "application/octet-stream"
        "nes", "sfc", "smc", "n64", "z64", "v64", "gb", "gbc", "gba", "md", "gen",
        "sms", "gg", "pce", "a26", "a78", "col", "int", "vec", "ws", "wsc",
        "nds", "3ds", "cia", "xci", "nsp",
        -> "application/octet-stream"
        else -> "application/octet-stream"
    }

    // ---- wifi ------------------------------------------------------------------

    private fun onWifi(): Boolean {
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private suspend fun awaitWifi() {
        if (onWifi()) return
        val signal = kotlinx.coroutines.CompletableDeferred<Unit>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = connectivity.getNetworkCapabilities(network) ?: return
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) signal.complete(Unit)
            }
        }
        wifiReceiver = callback
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build(),
            callback,
        )
        withContext(Dispatchers.IO) { signal.await() }
        releaseWifiWatch()
    }

    private fun releaseWifiWatch() {
        wifiReceiver?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        wifiReceiver = null
    }

    // ---- misc ------------------------------------------------------------------

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "juno:transfer")
            .apply { setReferenceCounted(false); acquire(2 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun notifyProgress(title: String, task: Task, done: Long = 0, total: Long = 0, indeterminate: Boolean = false) {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.notify(FOREGROUND_ID, buildNotification(title, task, done, total, indeterminate))
    }

    private fun buildNotification(
        title: String,
        task: Task?,
        done: Long,
        total: Long,
        indeterminate: Boolean = false,
    ): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_juno)
            .setContentTitle(if (task != null) title else "Juno")
            .setContentText(
                task?.let {
                    if (total > 0) "${it.fileName} · ${humanBytes(done)} / ${humanBytes(total)}"
                    else it.fileName
                } ?: "Nothing queued"
            )
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (task != null) {
            builder.setProgress(1000, if (total > 0) (done * 1000 / total).toInt() else 0, indeterminate)
            val pauseLabel = if (task.state == TaskState.PAUSED) "Resume" else "Pause"
            builder.addAction(
                0, pauseLabel,
                PendingIntent.getService(
                    this, 1,
                    Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE).putExtra(EXTRA_TASK, task.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            builder.addAction(
                0, "Cancel",
                PendingIntent.getService(
                    this, 2,
                    Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_TASK, task.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
        }

        return builder.build()
    }

    companion object {
        private const val FOREGROUND_ID = 7151
        const val ACTION_START = "org.minerva.juno.START"
        const val ACTION_PAUSE = "org.minerva.juno.PAUSE"
        const val ACTION_CANCEL = "org.minerva.juno.CANCEL"
        const val ACTION_RETRY = "org.minerva.juno.RETRY"
        const val EXTRA_TASK = "task"

        fun start(context: Context, taskId: String) = send(context, ACTION_START, taskId)
        fun pause(context: Context, taskId: String) = send(context, ACTION_PAUSE, taskId)
        fun cancel(context: Context, taskId: String) = send(context, ACTION_CANCEL, taskId)
        fun retry(context: Context, taskId: String) = send(context, ACTION_RETRY, taskId)

        private fun send(context: Context, action: String, taskId: String) {
            val intent = Intent(context, DownloadService::class.java)
                .setAction(action)
                .putExtra(EXTRA_TASK, taskId)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun newTaskId(): String = UUID.randomUUID().toString()

        fun md5(file: File): String {
            val digest = MessageDigest.getInstance("MD5")
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
