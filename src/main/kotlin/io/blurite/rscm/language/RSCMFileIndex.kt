package io.blurite.rscm.language

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import io.blurite.rscm.settings.RSCMProjectSettings
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference

/**
 * Caches RSCM file prefixes and paths under configured mappings directories.
 * Avoids repeated directory listing and path.exists() checks on hot highlight/resolve paths.
 */
@Service(Service.Level.PROJECT)
class RSCMFileIndex(private val project: Project) {

    private data class Snapshot(
        val prefixes: Set<String>,
        val pathByPrefix: Map<String, Path>,
        val mappingsDirs: List<String>,
    )

    private val snapshotRef = AtomicReference<Snapshot?>(null)

    init {
        project.messageBus.connect().subscribe(
            VirtualFileManager.VFS_CHANGES,
            object : BulkFileListener {
                override fun after(events: MutableList<out VFileEvent>) {
                    val dirs = currentMappingsDirs()
                    if (dirs.isEmpty()) return
                    val normalizedDirs = dirs.map { it.normalizePath() }
                    val shouldInvalidate = events.any { event ->
                        val path = event.file?.path?.normalizePath() ?: return@any false
                        if (!normalizedDirs.any { path.startsWith(it) }) return@any false
                        path.endsWith(".rscm") || event.isFromRefresh
                    }
                    if (shouldInvalidate) {
                        invalidate()
                    }
                }
            },
        )
    }

    fun invalidate() {
        snapshotRef.set(null)
    }

    fun supportsPrefix(prefix: String): Boolean = snapshot().prefixes.contains(prefix)

    fun getPath(prefix: String): Path? = snapshot().pathByPrefix[prefix]

    fun getPrefixes(): Set<String> = snapshot().prefixes

    private fun currentMappingsDirs(): List<String> {
        return RSCMProjectSettings.getInstance(project)
            .getEffectiveSettings()
            .mappingsPaths
            .filter { it.isNotEmpty() }
    }

    private fun snapshot(): Snapshot {
        val currentDirs = currentMappingsDirs()
        val cached = snapshotRef.get()
        if (cached != null && cached.mappingsDirs == currentDirs) {
            return cached
        }
        val rebuilt = buildSnapshot(currentDirs)
        snapshotRef.set(rebuilt)
        return rebuilt
    }

    private fun buildSnapshot(mappingDirectories: List<String>): Snapshot {
        val prefixes = mutableSetOf<String>()
        val pathByPrefix = linkedMapOf<String, Path>()
        val extension = RSCMFileType.INSTANCE.defaultExtension

        for (mappingDirectory in mappingDirectories) {
            val dir = Path.of(mappingDirectory).toFile()
            if (!dir.exists() || !dir.isDirectory) continue

            val files = dir.listFiles { file -> file.isFile && file.extension == extension } ?: continue
            for (file in files) {
                val prefix = file.nameWithoutExtension
                prefixes.add(prefix)
                // First mapping directory wins for a given prefix
                pathByPrefix.putIfAbsent(prefix, file.toPath())
            }
        }

        return Snapshot(prefixes, pathByPrefix, mappingDirectories)
    }

    private fun String.normalizePath(): String = replace('\\', '/').lowercase()

    companion object {
        fun getInstance(project: Project): RSCMFileIndex = project.getService(RSCMFileIndex::class.java)
    }
}
