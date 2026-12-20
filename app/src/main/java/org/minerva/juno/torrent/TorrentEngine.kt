package org.minerva.juno.torrent

import android.content.Context
import org.libtorrent4j.AlertListener
import org.libtorrent4j.LibTorrent
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.swig.libtorrent
import java.io.File

/**
 * Wraps one libtorrent session. Only a single file of a (possibly enormous)
 * collection torrent is ever wanted: every other file is set to IGNORE so the
 * engine fetches just the pieces covering our file.
 */
class TorrentEngine(private val context: Context) {

    private var sm: SessionManager? = null

    private val resumeDir = File(context.filesDir, "resume").apply { mkdirs() }

    fun start(limitKbps: Int) {
        if (sm != null) return
        val settings = SettingsPack()
        settings.connectionsLimit(250)
        settings.setEnableDht(true)
        settings.setEnableLsd(true)
        // Collection torrents carry big file lists (the PS1 set needs ~5 MB).
        settings.setMaxMetadataSize(24 * 1024 * 1024)
        if (limitKbps > 0) settings.downloadRateLimit(limitKbps)

        val manager = SessionManager()
        manager.addListener(resumeWriter)
        manager.start(SessionParams(settings))
        sm = manager
    }

    fun stop() {
        val manager = sm ?: return
        sm = null
        runCatching { manager.stop() }
    }

    val version: String get() = LibTorrent.version()

    fun resumeFile(infoHash: String) = File(resumeDir, "$infoHash.resume")

    /**
     * Adds [ti] wanting only [fileIndex], writing under [saveDir].
     * [peers] are extra endpoints (from trackers we already know).
     */
    fun add(ti: TorrentInfo, saveDir: File, fileIndex: Int): TorrentHandle {
        val manager = sm ?: error("session not started")
        val priorities = Array(ti.numFiles()) { Priority.IGNORE }
        priorities[fileIndex] = Priority.DEFAULT

        val hashHex = ti.infoHash().toString()
        val resume = resumeFile(hashHex).takeIf { it.exists() }

        manager.download(ti, saveDir, resume, priorities, null, TorrentFlags.SEQUENTIAL_DOWNLOAD)
        val handle = manager.find(ti.infoHash()) ?: error("torrent did not register")
        handle.prioritizeFiles(priorities)
        handle.setSequentialRange(startPiece(ti, fileIndex))
        handle.resume()
        return handle
    }

    /** Pulls metadata straight from the swarm, for bare magnet links. */
    fun fetchMagnet(magnet: String, timeoutSeconds: Int = 120): ByteArray? {
        val manager = sm ?: error("session not started")
        val temp = File(context.cacheDir, "magnet").apply { mkdirs() }
        return manager.fetchMagnet(magnet, timeoutSeconds, temp)
    }

    fun saveResume(handle: TorrentHandle) {
        runCatching { handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT) }
    }

    fun remove(handle: TorrentHandle) {
        runCatching { sm?.remove(handle) }
    }

    private val resumeWriter = object : AlertListener {
        override fun types() = intArrayOf(
            AlertType.SAVE_RESUME_DATA.swig(),
            AlertType.SAVE_RESUME_DATA_FAILED.swig(),
        )

        override fun alert(alert: Alert<*>) {
            if (alert.type() == AlertType.SAVE_RESUME_DATA) {
                runCatching {
                    val params = (alert as SaveResumeDataAlert).params()
                    val bytes = Vectors.byte_vector2bytes(libtorrent.write_torrent_file_buf_ex(params.swig()))
                    resumeFile(alert.handle().infoHash().toString()).writeBytes(bytes)
                }
            }
        }
    }

    companion object {
        /** First piece touching [fileIndex], for sequential ordering. */
        fun startPiece(ti: TorrentInfo, fileIndex: Int): Int {
            var offset = 0L
            for (i in 0 until fileIndex) offset += ti.files().fileSize(i)
            return (offset / ti.pieceLength()).toInt()
        }

        fun fileSize(ti: TorrentInfo, fileIndex: Int): Long = ti.files().fileSize(fileIndex)

        fun filePath(ti: TorrentInfo, fileIndex: Int): String = ti.files().filePath(fileIndex)
    }
}
