package org.minerva.juno.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.minerva.juno.catching
import java.util.concurrent.TimeUnit

/**
 * Thin client for the MiNERVA archive. Browse/search is JSON under /v1/api,
 * per-file metadata lives in the `window.rom` blob on the /rom detail page.
 */
object MinervaApi {

    const val BASE = "https://minerva-archive.org"

    // The archive's search SQL is slow (30-90s for a cold query), so be patient.
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val cacheLock = Any()

    private val searchCache = object : LinkedHashMap<String, List<SearchHit>>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<SearchHit>>) = size > 48
    }
    /** Search hits we've seen, so a record page outage doesn't block a download. */
    val recentHits = object : LinkedHashMap<Long, SearchHit>(4096, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, SearchHit>) = size > 4096
    }

    private val detailCache = object : LinkedHashMap<Long, RomDetail>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, RomDetail>) = size > 16
    }

    data class SearchPage(
        val hits: List<SearchHit>,
        val hasMore: Boolean,
        val nextOffset: Int,
    )

    private val UA = "Juno/0.1 (Android; +https://minerva-archive.org)"

    /** Cloudflare answers 429 when we get greedy, so back off and try again. */
    private class RateLimited : IllegalStateException("The archive is rate limiting requests")

    private fun request(url: String, asBytes: Boolean): ByteArray {
        var attempt = 0
        while (true) {
            try {
                return fetch(url, asBytes)
            } catch (e: RateLimited) {
                attempt++
                if (attempt >= 4) throw IllegalStateException("The archive is busy — try again in a minute")
                Thread.sleep(2500L * attempt)
            }
        }
    }

    private fun fetch(url: String, asBytes: Boolean): ByteArray {
        if (org.minerva.juno.BuildConfig.DEBUG) android.util.Log.d("JunoApi", "GET $url")
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        return try {
            client.newCall(req).execute().use { res ->
                if (org.minerva.juno.BuildConfig.DEBUG) android.util.Log.d("JunoApi", "${res.code} $url")
                if (res.code == 429) throw RateLimited()
                if (!res.isSuccessful) error("Archive said HTTP ${res.code}")
                if (asBytes) res.body?.bytes() ?: error("Empty response")
                else (res.body?.string() ?: error("Empty response")).toByteArray(Charsets.UTF_8)
            }
        } catch (t: RateLimited) {
            throw t
        } catch (t: java.net.SocketTimeoutException) {
            android.util.Log.e("JunoApi", "TIMEOUT $url", t)
            throw IllegalStateException("The archive is not answering — it may be overloaded. Try again in a minute.")
        } catch (t: java.net.UnknownHostException) {
            throw IllegalStateException("No connection to the archive.")
        } catch (t: java.io.IOException) {
            android.util.Log.e("JunoApi", "FAIL $url", t)
            throw IllegalStateException("Connection failed: ${t.message ?: t.javaClass.simpleName}")
        } catch (t: Throwable) {
            android.util.Log.e("JunoApi", "FAIL $url", t)
            throw t
        }
    }

    private fun get(url: String): String = String(request(url, asBytes = false), Charsets.UTF_8)

    private fun getBytes(url: String): ByteArray = request(url, asBytes = true)

    suspend fun filters(): Filters = withContext(Dispatchers.IO) {
        val o = JSONObject(get("$BASE/v1/api/rom/filters"))
        Filters(
            groups = o.stringList("groups").filter(GameFilter::isPlayableGroup),
            consoles = o.stringList("consoles").filter(GameFilter::isPlayableConsole),
            regions = o.stringList("regions"),
            manufacturers = o.stringList("manufacturers"),
        )
    }

    suspend fun search(
        query: String,
        offset: Int = 0,
        group: String? = null,
        console: String? = null,
        region: String? = null,
        minSizeMb: Int? = null,
        maxSizeMb: Int? = null,
        tokenised: Boolean = false,
    ): List<SearchHit> = withContext(Dispatchers.IO) {
        val cacheKey = "$query|$offset|$group|$console|$region|$minSizeMb|$maxSizeMb|$tokenised"
        synchronized(cacheLock) { searchCache[cacheKey] }?.let { cached ->
            synchronized(cacheLock) { cached.forEach { recentHits[it.id] = it } }
            return@withContext cached
        }

        val sb = StringBuilder("$BASE/v1/api/rom/search?query=")
        sb.append(java.net.URLEncoder.encode(query.lowercase(), "UTF-8"))
        if (tokenised) sb.append("&tokenised=true")
        if (minSizeMb != null && minSizeMb >= 1) sb.append("&min_size=").append(minSizeMb)
        if (maxSizeMb != null && maxSizeMb >= 1) sb.append("&max_size=").append(maxSizeMb)
        group?.let { sb.append("&group=").append(java.net.URLEncoder.encode(it, "UTF-8")) }
        console?.let { sb.append("&console=").append(java.net.URLEncoder.encode(it, "UTF-8")) }
        region?.let { sb.append("&region=").append(java.net.URLEncoder.encode(it, "UTF-8")) }
        sb.append("&offset=").append(offset)

        val arr = JSONArray(get(sb.toString()))
        val parsed = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val path = o.optString("full_path")
                if (path.isBlank()) continue
                add(SearchHit(o.optLong("id"), path, o.optString("magnet"), o.optInt("so_id", -1)))
            }
        }
        synchronized(cacheLock) {
            searchCache[cacheKey] = parsed
            parsed.forEach { recentHits[it.id] = it }
        }
        parsed
    }

    /**
     * Game-first search: prioritizes clean retail games from No-Intro & Redump,
     * applies console/Redump server-side `min_size` floors to drop 170B/250B disc
     * keys and stubs before they leave the server, skips junk-saturated pages
     * (soundtracks, e-Reader, Nintendo Music), and ranks best playable matches first.
     */
    suspend fun searchGames(
        query: String,
        offset: Int = 0,
        group: String? = null,
        console: String? = null,
        region: String? = null,
        distinctByTitle: Boolean = false,
    ): SearchPage {
        val q = query.trim()
        val multiWord = q.contains(' ')

        suspend fun fetchCleanStream(
            targetGroup: String?,
            startOffset: Int,
            maxPages: Int,
            tokenised: Boolean,
        ): Triple<List<SearchHit>, Boolean, Int> {
            val minMb = GameFilter.serverMinSizeMb(targetGroup, console)
            val collected = ArrayList<SearchHit>()
            var nativeCount = 0
            var curOffset = startOffset
            var hasMore = false
            val allowExplicit = group != null

            for (page in 0 until maxPages) {
                val raw = search(
                    query = q,
                    offset = curOffset,
                    group = targetGroup,
                    console = console,
                    region = region,
                    minSizeMb = minMb,
                    tokenised = tokenised,
                )
                hasMore = raw.size > 100
                curOffset += 100
                val clean = raw.filter { GameFilter.isPlayableGame(it, q, allowExplicit) }
                collected.addAll(clean)
                nativeCount += clean.count { GameFilter.isNativeRetail(it.fullPath) }
                if (!hasMore || nativeCount >= 16 || collected.size >= 36) break
            }
            return Triple(collected, hasMore, curOffset)
        }

        if (group != null) {
            val maxPages = if (offset == 0) 4 else 2
            var (rawClean, hasMore, nextOffset) = fetchCleanStream(group, offset, maxPages, multiWord)
            if (rawClean.isEmpty() && multiWord && offset == 0) {
                val retry = fetchCleanStream(group, 0, 2, tokenised = false)
                rawClean = retry.first
                hasMore = retry.second
                nextOffset = retry.third
            }
            val ranked = GameFilter.filterAndRank(
                hits = rawClean,
                query = q,
                allowExplicitGroup = true,
                distinctByTitle = distinctByTitle,
            )
            return SearchPage(ranked, hasMore, nextOffset)
        }

        // Unfiltered query: search No-Intro + Redump in parallel so clean retail
        // games surface first instead of TOSEC calculators, C64 demos, or MAME PNGs.
        val (niRes, rdRes) = coroutineScope {
            val niJob = async {
                catching {
                    fetchCleanStream("No-Intro", offset, if (offset == 0) 4 else 1, multiWord)
                }
            }
            val rdJob = async {
                catching {
                    fetchCleanStream("Redump", offset, if (offset == 0) 2 else 1, multiWord)
                }
            }
            niJob.await() to rdJob.await()
        }
        if (niRes.isFailure && rdRes.isFailure) {
            throw niRes.exceptionOrNull()!!
        }
        val ni = niRes.getOrDefault(Triple(emptyList(), false, offset + 100))
        val rd = rdRes.getOrDefault(Triple(emptyList(), false, offset + 100))

        val combined = ArrayList<SearchHit>(ni.first.size + rd.first.size)
        combined.addAll(ni.first)
        combined.addAll(rd.first)

        // Fallback to unfiltered archive only if No-Intro + Redump found very few games
        // (e.g., arcade-only FinalBurn Neo / MAME titles, DOS, or English translations).
        var fallbackMore = false
        if (combined.size < 4 && offset == 0) {
            val extra = catching {
                fetchCleanStream(null, 0, 1, multiWord)
            }.getOrDefault(Triple(emptyList(), false, 100))
            combined.addAll(extra.first)
            fallbackMore = extra.second
        }

        // If strict multi-word tokenised search returned zero games on page 0, retry loosely.
        if (combined.isEmpty() && multiWord && offset == 0) {
            val loose = catching {
                fetchCleanStream(null, 0, 1, tokenised = false)
            }.getOrDefault(Triple(emptyList(), false, 100))
            combined.addAll(loose.first)
            fallbackMore = loose.second
        }

        val ranked = GameFilter.filterAndRank(
            hits = combined,
            query = q,
            allowExplicitGroup = false,
            distinctByTitle = distinctByTitle,
        )
        val hasMore = ni.second || rd.second || fallbackMore
        val nextOffset = maxOf(ni.third, rd.third)
        return SearchPage(ranked, hasMore, nextOffset)
    }

    suspend fun detail(id: Long): RomDetail = withContext(Dispatchers.IO) {
        synchronized(cacheLock) { detailCache[id] }?.let { return@withContext it }
        val html = get("$BASE/rom?id=$id")
        val json = Regex("""<script[^>]*id=["']rom-data["'][^>]*>([\s\S]*?)</script>""")
            .find(html)?.groupValues?.get(1)?.trim()
            ?: run {
                val start = html.indexOf("window.rom = ")
                require(start >= 0) { "Unexpected detail page" }
                html.substring(start + "window.rom = ".length).substringBefore(";\n").trim()
            }
        RomDetail.fromPageJson(JSONObject(json)).also { detail ->
            synchronized(cacheLock) { detailCache[id] = detail }
        }
    }

    /** The public tracker set the archive appends to its own magnet links. */
    val TRACKERS = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://9.rarbg.com:2810/announce",
        "udp://tracker.openbittorrent.com:6969/announce",
        "http://tracker.openbittorrent.com:80/announce",
        "http://open.acgnxtracker.com:80/announce",
        "http://tracker.files.fm:6969/announce",
        "https://opentracker.i2p.rocks:443/announce",
        "https://tracker.nanoha.org:443/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://explodie.org:6969/announce",
        "udp://movies.zsw.ca:6969/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://opentracker.i2p.rocks:6969/announce",
        "udp://tracker.dler.org:6969/announce",
        "udp://tracker.moeking.me:6969/announce",
        "udp://tracker.pomf.se:80/announce",
        "udp://tracker.tiny-vps.com:6969/announce",
        "udp://tracker.torrent.eu.org:451/announce"
    )

    /** Bare magnet links from search results carry no trackers; add the archive's. */
    fun withTrackers(magnet: String): String {
        if (!magnet.startsWith("magnet:")) return magnet
        val missing = TRACKERS.filter { !magnet.contains(java.net.URLEncoder.encode(it, "UTF-8")) }
        if (missing.isEmpty()) return magnet
        return magnet + missing.joinToString("") { "&tr=" + java.net.URLEncoder.encode(it, "UTF-8") }
    }

    /**
     * The archive names one torrent per (collection, shelf):
     * "Minerva_Myrient - Redump - Sony - PlayStation.torrent" for the path
     * "Redump/Sony - PlayStation/…". That means we can still download when the
     * detail endpoint is having a bad day — we just lose the MD5 comparison.
     */
    /** Best-effort record built from a search hit, for when /rom is unreachable. */
    fun partialDetail(hit: SearchHit): RomDetail {
        val parts = hit.fullPath.trimStart('.', '/').split('/')
        return RomDetail(
            id = hit.id,
            fullPath = hit.fullPath,
            fileName = hit.fileName,
            size = 0L,
            md5 = null,
            sha1 = null,
            sha256 = null,
            crc32 = null,
            group = parts.getOrNull(0),
            console = hit.systemHint.ifBlank { parts.getOrNull(1) },
            region = null,
            manufacturer = null,
            soId = hit.soId,
            magnet = hit.magnet,
            torrentPath = deriveTorrentPath(hit.fullPath),
        )
    }

    /**
     * Collections are named either "… - <group> - <shelf>.torrent" (TOSEC, Redump,
     * No-Intro, MAME, Internet Archive) or "… - <group>.torrent" (FinalBurn Neo,
     * Total DOS Collection). Try both before giving up.
     */
    fun torrentCandidates(fullPath: String): List<String> {
        val parts = fullPath.trimStart('.', '/').split('/')
        if (parts.size < 3) return emptyList()
        val group = parts[0]
        val shelf = parts[1]
        return listOf(
            "Minerva_Myrient_v0.3/Minerva_Myrient - $group - $shelf.torrent",
            "Minerva_Myrient_v0.3/Minerva_Myrient - $group.torrent",
        )
    }

    fun deriveTorrentPath(fullPath: String): String? {
        val parts = fullPath.trimStart('.', '/').split('/')
        if (parts.size < 3) return null
        val group = parts[0]
        val shelf = parts[1]
        return "Minerva_Myrient_v0.3/Minerva_Myrient - $group - $shelf.torrent"
    }

    suspend fun torrentBytes(torrentPath: String): ByteArray = withContext(Dispatchers.IO) {
        val encoded = torrentPath.split('/').joinToString("/") {
            java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }
        getBytes("$BASE/assets/$encoded")
    }

    /** Trackers the archive appends to its own magnet links. */
    suspend fun trackers(romId: Long): List<String> = withContext(Dispatchers.IO) {
        val html = runCatching { get("$BASE/rom?id=$romId") }.getOrDefault("")
        val magnet = Regex("""href="(magnet:\?[^"]+)"""").find(html)?.groupValues?.get(1) ?: return@withContext emptyList()
        magnet.split("&tr=").drop(1).map { java.net.URLDecoder.decode(it.substringBefore('&'), "UTF-8") }
    }
}

private fun JSONObject.stringList(key: String): List<String> {
    val arr = optJSONArray(key) ?: return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optString(it).ifBlank { null } }
}
