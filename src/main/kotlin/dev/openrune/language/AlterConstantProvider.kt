package dev.openrune.language

import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.util.concurrency.AppExecutorUtil
import io.blurite.rscm.language.RSCMUtil
import io.blurite.rscm.language.provider.RSCMProvider
import io.blurite.rscm.language.psi.RSCMProperty
import io.blurite.rscm.settings.RSCMProjectSettings
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Provider that loads properties from .dat and .toml files for Alter constants.
 * - Decodes binary .dat files and provides properties from them.
 * - Parses gamevals.toml files with sections like [gamevals.prefix] where prefix becomes the table name.
 *
 * Data is held as plain string maps. PSI (a `temp_<prefix>.rscm` light file) is only materialized when a
 * caller actually needs PSI elements - navigation, find usages, completion lookup elements. Highlighting,
 * folding and resolve checks go through the map-only [containsKey] / [getValue] fast paths, which allocate
 * nothing and never parse a file.
 *
 * @author Auto-generated
 */
@Service(Service.Level.PROJECT)
class AlterConstantProvider(private val project: Project) : RSCMProvider {

    /**
     * A file a set of gamevals came from. Instances are shared by every key loaded from that file, so
     * source tracking costs one object per file instead of one entry per key.
     */
    private class GamevalSource(val path: String, val isToml: Boolean)

    /**
     * All gamevals for one prefix plus where each key came from.
     *
     * Nearly every prefix is loaded from a single file, so the common case stores one [uniformSource]
     * reference for the whole table. The per-key map is only allocated if a prefix is genuinely split
     * across files.
     */
    private class GamevalTable {
        val entries = HashMap<String, String>()

        private var uniformSource: GamevalSource? = null
        private var mixedSources: HashMap<String, GamevalSource>? = null

        fun put(key: String, value: String, source: GamevalSource) {
            val mixed = mixedSources
            if (mixed != null) {
                mixed[key] = source
            } else {
                val uniform = uniformSource
                if (uniform == null) {
                    uniformSource = source
                } else if (uniform !== source) {
                    // Prefix spans more than one file - fall back to per-key tracking.
                    val promoted = HashMap<String, GamevalSource>(entries.size + 1)
                    for (existing in entries.keys) {
                        promoted[existing] = uniform
                    }
                    promoted[key] = source
                    mixedSources = promoted
                    uniformSource = null
                }
            }
            entries[key] = value
        }

        fun sourceOf(key: String): GamevalSource? {
            if (!entries.containsKey(key)) return null
            return mixedSources?.get(key) ?: uniformSource
        }

        /** Any source of the requested kind, used when a caller asks about a prefix without naming a key. */
        fun anySource(toml: Boolean): GamevalSource? {
            uniformSource?.let { return if (it.isToml == toml) it else null }
            return mixedSources?.values?.firstOrNull { it.isToml == toml }
        }
    }

    // prefix (table name) -> gamevals. Loaded lazily; a warm-up load is kicked off on a pooled thread.
    private val tablesRef = AtomicReference<Map<String, GamevalTable>?>(null)
    private val loadLock = Any()
    private val reloadScheduled = AtomicBoolean(false)

    private val mappingsDirectories: List<String>
        get() = RSCMProjectSettings.getInstance(project).getEffectiveSettings().mappingsPaths.filter { it.isNotEmpty() }

    private val fileManager: AlterConstantFileManager
        get() = AlterConstantFileManager.getInstance(project)

    init {
        // Warm the cache off the caller's thread so the first highlight pass does not pay for file I/O.
        AppExecutorUtil.getAppExecutorService().execute { tables() }
        setupFileWatcher()
    }

    /**
     * Gamevals for every prefix, loading them on first use.
     */
    private fun tables(): Map<String, GamevalTable> {
        tablesRef.get()?.let { return it }
        synchronized(loadLock) {
            tablesRef.get()?.let { return it }
            val loaded = loadAll()
            tablesRef.set(loaded)
            return loaded
        }
    }

    /**
     * Set up file watcher to reload mappings when .dat or .toml files change.
     */
    private fun setupFileWatcher() {
        val messageBus = project.messageBus.connect()
        messageBus.subscribe(VirtualFileManager.VFS_CHANGES, object : BulkFileListener {
            override fun after(events: MutableList<out VFileEvent>) {
                val directories = mappingsDirectories
                if (directories.isEmpty()) return

                val normalizedDirs = directories.map { File(it).absolutePath.normalizePath() }
                val shouldReload = events.any { event ->
                    val filePath = event.file?.path?.normalizePath() ?: return@any false
                    (filePath.endsWith(".dat") || filePath.endsWith(".toml")) &&
                        normalizedDirs.any { filePath.startsWith(it) }
                }

                if (shouldReload) {
                    scheduleReload()
                }
            }
        })
    }

    /**
     * Normalize path separators for comparison (handles Windows/Unix differences).
     */
    private fun String.normalizePath(): String = replace('\\', '/').lowercase()

    /**
     * Coalesce the burst of VFS events a single save produces into one reload.
     */
    private fun scheduleReload() {
        if (!reloadScheduled.compareAndSet(false, true)) return
        AppExecutorUtil.getAppScheduledExecutorService().schedule({
            reloadScheduled.set(false)
            runReload()
        }, RELOAD_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    /**
     * Reload all mappings from files and clear cache.
     * Can be called from any thread - the work happens on a pooled thread.
     */
    fun reloadMappings() {
        AppExecutorUtil.getAppExecutorService().execute { runReload() }
    }

    private fun runReload() {
        if (project.isDisposed) return
        val reloaded = try {
            loadAll()
        } catch (e: Exception) {
            LOG.warn("Failed to reload gameval mappings", e)
            return
        }
        tablesRef.set(reloaded)
        // Drop stale light PSI files; they are rebuilt on demand for the prefixes that are actually used.
        fileManager.clearCache()
    }

    /**
     * Load every .dat and gamevals.toml file under the configured mappings directories in a single pass,
     * collecting values and their source file at the same time.
     */
    private fun loadAll(): Map<String, GamevalTable> {
        val directories = mappingsDirectories
        if (directories.isEmpty()) return emptyMap()

        val tables = HashMap<String, GamevalTable>()
        for (mappingDirectory in directories) {
            val dir = Path.of(mappingDirectory).toFile()
            if (!dir.isDirectory) continue

            dir.listFiles { file: File -> file.isFile && file.extension == "dat" }?.forEach { datFile ->
                try {
                    decodeGameValDat(datFile, tables)
                } catch (e: Exception) {
                    LOG.warn("Failed to decode gameval file ${datFile.path}", e)
                }
            }

            forEachGameValsToml(dir) { tomlFile ->
                try {
                    parseGameValsToml(tomlFile, tables)
                } catch (e: Exception) {
                    LOG.warn("Failed to parse gameval file ${tomlFile.path}", e)
                }
            }
        }
        return tables
    }

    /**
     * Decode a .dat file into [tables].
     *
     * The stream is buffered and the entry byte buffer is reused, so a file with tens of thousands of
     * entries costs a handful of reads instead of one syscall and one array per field.
     */
    private fun decodeGameValDat(datFile: File, tables: MutableMap<String, GamevalTable>) {
        val source = GamevalSource(datFile.absolutePath, isToml = false)
        DataInputStream(BufferedInputStream(FileInputStream(datFile), READ_BUFFER_BYTES)).use { input ->
            var buffer = ByteArray(256)
            val tableCount = input.readInt()

            repeat(tableCount) {
                val nameLength = input.readUnsignedShort()
                if (nameLength > buffer.size) buffer = ByteArray(nameLength)
                input.readFully(buffer, 0, nameLength)
                val tableName = String(buffer, 0, nameLength, Charsets.UTF_8)

                val itemCount = input.readInt()
                val table = tables.getOrPut(tableName) { GamevalTable() }

                repeat(itemCount) {
                    val itemLength = input.readUnsignedShort()
                    if (itemLength > buffer.size) buffer = ByteArray(itemLength)
                    input.readFully(buffer, 0, itemLength)
                    val entry = String(buffer, 0, itemLength, Charsets.UTF_8)

                    val equalsIndex = entry.indexOf('=')
                    if (equalsIndex > 0) {
                        table.put(
                            entry.substring(0, equalsIndex),
                            entry.substring(equalsIndex + 1),
                            source,
                        )
                    }
                }
            }
        }
    }

    /**
     * Visit every gamevals.toml file under [root]. Iterative so a deep mappings tree cannot blow the stack.
     */
    private fun forEachGameValsToml(root: File, action: (File) -> Unit) {
        val pending = ArrayDeque<File>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            val dir = pending.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    pending.addLast(child)
                } else if (child.name == GAMEVALS_TOML) {
                    action(child)
                }
            }
        }
    }

    /**
     * Parse a gamevals.toml file into [tables].
     * Format: [gamevals.prefix] sections where prefix becomes the table name.
     * Example: [gamevals.dbrows] -> prefix is "dbrows"
     * If the same prefix appears in multiple files, keys are merged (last value wins for duplicates).
     */
    private fun parseGameValsToml(tomlFile: File, tables: MutableMap<String, GamevalTable>) {
        val source = GamevalSource(tomlFile.absolutePath, isToml = true)
        var table: GamevalTable? = null

        // Streamed instead of readLines() so a large gamevals file is never fully held in memory.
        tomlFile.forEachLine { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line[0] == '#') return@forEachLine

            if (line[0] == '[') {
                table = sectionPrefix(line)?.let { prefix -> tables.getOrPut(prefix) { GamevalTable() } }
                return@forEachLine
            }

            val current = table ?: return@forEachLine
            val equalsIndex = line.indexOf('=')
            if (equalsIndex > 0) {
                current.put(
                    line.substring(0, equalsIndex).trim(),
                    line.substring(equalsIndex + 1).trim(),
                    source,
                )
            }
        }
    }

    /**
     * Extract `prefix` from a `[gamevals.prefix]` header, or null for any other section.
     * Hand-rolled because this runs per line and a Regex match here allocates a matcher per line.
     */
    private fun sectionPrefix(line: String): String? {
        if (!line.startsWith(SECTION_PREFIX) || !line.endsWith("]")) return null
        val prefix = line.substring(SECTION_PREFIX.length, line.length - 1)
        if (prefix.isEmpty() || prefix.indexOf(']') >= 0) return null
        return prefix
    }

    override fun getAllProperties(prefix: String): List<RSCMProperty> {
        val table = tables()[prefix] ?: return emptyList()
        val file = fileManager.getOrCreateTempFile(prefix, table.entries) ?: return emptyList()
        return RSCMUtil.findProperties(file)
    }

    override fun getProperties(prefix: String, key: String): List<RSCMProperty> {
        val table = tables()[prefix] ?: return emptyList()
        // Map check first: an unresolved key never builds PSI.
        if (!table.entries.containsKey(key)) return emptyList()
        val file = fileManager.getOrCreateTempFile(prefix, table.entries) ?: return emptyList()
        return RSCMUtil.findProperties(file, key)
    }

    override fun supportsPrefix(prefix: String): Boolean = tables().containsKey(prefix)

    override fun containsKey(prefix: String, key: String): Boolean =
        tables()[prefix]?.entries?.containsKey(key) == true

    override fun getValue(prefix: String, key: String): String? = tables()[prefix]?.entries?.get(key)

    override fun getKeys(prefix: String): Collection<String> = tables()[prefix]?.entries?.keys ?: emptyList()

    /**
     * Get data for a prefix (used for navigation dialog).
     */
    fun getHardcodedDataForPrefix(prefix: String): Map<String, String>? = tables()[prefix]?.entries

    /**
     * Get the TOML source file path for a specific key in a prefix, if it comes from a TOML file.
     * Returns null if the key comes from a .dat file.
     */
    fun getTomlSourceFile(prefix: String, key: String? = null): String? {
        val table = tables()[prefix] ?: return null
        val source = if (key != null) table.sourceOf(key) else table.anySource(toml = true)
        return if (source != null && source.isToml) source.path else null
    }

    /**
     * Get the .dat source file path and table name for a specific key in a prefix, if it comes from a .dat file.
     * Returns null if the key comes from a TOML file.
     */
    fun getDatSourceFile(prefix: String, key: String? = null): Pair<String, String>? {
        val table = tables()[prefix] ?: return null
        val source = if (key != null) table.sourceOf(key) else table.anySource(toml = false)
        return if (source != null && !source.isToml) source.path to prefix else null
    }

    companion object {
        private val LOG = Logger.getInstance(AlterConstantProvider::class.java)
        private const val SECTION_PREFIX = "[gamevals."
        private const val GAMEVALS_TOML = "gamevals.toml"
        private const val READ_BUFFER_BYTES = 1 shl 16
        private const val RELOAD_DELAY_MS = 300L

        fun getInstance(project: Project): AlterConstantProvider =
            project.getService(AlterConstantProvider::class.java)
    }
}
