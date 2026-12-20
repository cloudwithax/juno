package org.minerva.juno.data

import android.content.Context
import org.json.JSONArray

/** Settings + the task journal, both on disk. */
class Store(context: Context) {

    private val prefs = context.getSharedPreferences("juno", Context.MODE_PRIVATE)
    private val journal = java.io.File(context.filesDir, "tasks.json")

    var destTreeUri: String?
        get() = prefs.getString("dest_uri", null)
        set(value) = prefs.edit().putString("dest_uri", value).apply()

    var destLabel: String?
        get() = prefs.getString("dest_label", null)
        set(value) = prefs.edit().putString("dest_label", value).apply()

    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi_only", true)
        set(value) = prefs.edit().putBoolean("wifi_only", value).apply()

    var limitKbps: Int
        get() = prefs.getInt("limit_kbps", 0)
        set(value) = prefs.edit().putInt("limit_kbps", value).apply()

    var showWarnings: Boolean
        get() = prefs.getBoolean("warn_disk", true)
        set(value) = prefs.edit().putBoolean("warn_disk", value).apply()

    // ---- emulation card auto-routing ----

    /** When on, ROMs go straight into the console folder on the detected card. */
    var autoRoute: Boolean
        get() = prefs.getBoolean("auto_route", true)
        set(value) = prefs.edit().putBoolean("auto_route", value).apply()

    /** SAF tree URI of the card root, remembered so we do not rescan every launch. */
    var cardTreeUri: String?
        get() = prefs.getString("card_uri", null)
        set(value) = prefs.edit().putString("card_uri", value).apply()

    var cardVolume: String?
        get() = prefs.getString("card_volume", null)
        set(value) = prefs.edit().putString("card_volume", value).apply()

    var cardDistro: String?
        get() = prefs.getString("card_distro", null)
        set(value) = prefs.edit().putString("card_distro", value).apply()

    var cardRomsPrefix: String
        get() = prefs.getString("card_roms_prefix", "") ?: ""
        set(value) = prefs.edit().putString("card_roms_prefix", value).apply()

    /** Absolute path of the card's ROMs root, for direct file I/O. */
    var cardRootPath: String?
        get() = prefs.getString("card_root_path", null)
        set(value) = prefs.edit().putString("card_root_path", value).apply()

    /** Console folders seen on the card, so routing works without a rescan. */
    fun cardFolders(): Set<String> =
        prefs.getStringSet("card_folders", emptySet()) ?: emptySet()

    fun saveCardFolders(folders: Set<String>) =
        prefs.edit().putStringSet("card_folders", folders).apply()

    /** folder -> display label, from systems.txt. */
    fun cardSystems(): Map<String, String> = runCatching {
        val raw = prefs.getString("card_systems", null) ?: return emptyMap()
        val o = org.json.JSONObject(raw)
        buildMap { o.keys().forEach { k -> put(k, o.optString(k)) } }
    }.getOrDefault(emptyMap())

    fun saveCardSystems(systems: Map<String, String>) = runCatching {
        val o = org.json.JSONObject()
        systems.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("card_systems", o.toString()).apply()
    }.getOrDefault(Unit)

    /** Persist a detection result so the next launch does not rescan. */
    fun saveCard(card: EmuCard.Card) {
        cardTreeUri = card.treeUri
        cardVolume = card.volume
        cardDistro = card.distro
        cardRomsPrefix = card.romsPrefix
        cardRootPath = card.rootPath
        saveCardFolders(card.folders)
        saveCardSystems(card.systems)
    }

    fun clearCard() {
        cardTreeUri = null
        cardVolume = null
        cardDistro = null
        cardRootPath = null
        saveCardFolders(emptySet())
        saveCardSystems(emptyMap())
    }

    // ---- shelf cache: the archive's search is slow, so remember what we saw ----
    private val shelvesFile = java.io.File(context.filesDir, "shelves.json")

    var shelvesRefreshedAt: Long
        get() = prefs.getLong("shelves_at", 0L)
        set(value) = prefs.edit().putLong("shelves_at", value).apply()

    var shelvesSchema: Int
        get() = prefs.getInt("shelves_schema", 0)
        set(value) = prefs.edit().putInt("shelves_schema", value).apply()

    fun loadShelves(): Map<String, List<SearchHit>> = runCatching {
        val root = org.json.JSONObject(shelvesFile.readText())
        buildMap {
            root.keys().forEach { key ->
                val arr = root.optJSONArray(key) ?: return@forEach
                put(key, (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(SearchHit::fromJson) })
            }
        }
    }.getOrDefault(emptyMap())

    @Synchronized
    fun saveShelf(title: String, hits: List<SearchHit>) = runCatching {
        val root = runCatching { org.json.JSONObject(shelvesFile.readText()) }.getOrDefault(org.json.JSONObject())
        val arr = JSONArray()
        hits.forEach { arr.put(it.toJson()) }
        root.put(title, arr)
        shelvesFile.writeText(root.toString())
    }.getOrDefault(Unit)

    fun loadTasks(): List<Task> = runCatching {
        val arr = JSONArray(journal.readText())
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(Task::fromJson) }
    }.getOrDefault(emptyList())

    fun saveTasks(tasks: List<Task>) = runCatching {
        val arr = JSONArray()
        tasks.forEach { arr.put(it.toJson()) }
        journal.writeText(arr.toString())
    }.getOrDefault(Unit)
}

/** In-memory mirror of the journal, observed by the UI. */
object Downloads {

    private val _tasks = kotlinx.coroutines.flow.MutableStateFlow<List<Task>>(emptyList())
    val tasks: kotlinx.coroutines.flow.StateFlow<List<Task>> = _tasks

    private var store: Store? = null

    fun attach(store: Store) {
        this.store = store
        _tasks.value = store.loadTasks()
    }

    fun current(): List<Task> = _tasks.value

    fun find(id: String): Task? = _tasks.value.firstOrNull { it.id == id }

    private val lock = Any()

    fun put(task: Task) = mutate { list -> list.filterNot { it.id == task.id } + task }

    fun update(id: String, block: (Task) -> Task) =
        mutate { list -> list.map { if (it.id == id) block(it) else it } }

    fun remove(id: String) = mutate { list -> list.filterNot { it.id == id } }

    fun activeCount(): Int = _tasks.value.count { it.state.isActive }

    /**
     * The service polls progress from a background thread while the UI mutates
     * the same list, so read-modify-write and the disk snapshot must be atomic.
     */
    private fun mutate(block: (List<Task>) -> List<Task>) = synchronized(lock) {
        val next = block(_tasks.value)
        _tasks.value = next
        store?.saveTasks(next)
    }
}
