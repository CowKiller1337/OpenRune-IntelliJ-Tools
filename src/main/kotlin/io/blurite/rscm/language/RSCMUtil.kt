package io.blurite.rscm.language

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.FileUtilRt
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import dev.openrune.language.AlterConstantFileManager
import dev.openrune.language.AlterConstantProvider
import io.blurite.rscm.language.provider.RSCMProviderManager
import io.blurite.rscm.language.psi.RSCMFile
import io.blurite.rscm.language.psi.RSCMProperty
import io.blurite.rscm.settings.RSCMProjectSettings
import java.nio.file.Path

/**
 * @author Chris
 * @since 12/3/2020
 */
object RSCMUtil {
    /**
     * Everything callers ask of one RSCM file, computed in a single tree walk and cached on the file so it
     * dies with it. A gameval prefix can hold tens of thousands of properties, so neither the flat list nor
     * the key list is rebuilt per call.
     */
    private class PropertyIndex(
        val all: List<RSCMProperty>,
        val byKey: Map<String?, List<RSCMProperty>>,
        val keys: Collection<String>,
    )

    /**
     * Searches the specified RSCM file for the RSCM property with the given key.
     */
    @JvmStatic
    fun findProperties(
        file: RSCMFile,
        key: String,
    ): List<RSCMProperty> = propertyIndex(file).byKey[key].orEmpty()

    @JvmStatic
    fun findProperties(file: RSCMFile): List<RSCMProperty> = propertyIndex(file).all

    /**
     * Every declared key in the file, without exposing the property elements themselves.
     */
    @JvmStatic
    fun findPropertyKeys(file: RSCMFile): Collection<String> = propertyIndex(file).keys

    private fun propertyIndex(file: RSCMFile): PropertyIndex {
        return CachedValuesManager.getCachedValue(file) {
            val properties = PsiTreeUtil.getChildrenOfType(file, RSCMProperty::class.java) ?: emptyArray()
            val byKey = properties.groupBy { it.key }
            val keys = byKey.keys.filterNotNull()
            CachedValueProvider.Result.create(PropertyIndex(properties.asList(), byKey, keys), file)
        }
    }

    /**
     * Whether any enabled provider maps `prefix.key`. Never builds PSI for map-backed providers, so this is
     * safe to call from annotators and folding on every keystroke.
     */
    fun hasMapping(
        project: Project,
        prefix: String,
        key: String,
    ): Boolean = RSCMProviderManager.getInstance(project).containsKey(prefix, key)

    /**
     * The value `prefix.key` maps to, or null if unmapped. Never builds PSI for map-backed providers.
     */
    fun mappingValue(
        project: Project,
        prefix: String,
        key: String,
    ): String? = RSCMProviderManager.getInstance(project).getValue(prefix, key)

    /**
     * How many enabled providers map `prefix.key`.
     */
    fun mappingCount(
        project: Project,
        prefix: String,
        key: String,
    ): Int = RSCMProviderManager.getInstance(project).resolveCount(prefix, key)

    /**
     * Every key mapped under [prefix]. Never builds PSI for map-backed providers.
     */
    fun mappingKeys(
        project: Project,
        prefix: String,
    ): Collection<String> = RSCMProviderManager.getInstance(project).getKeys(prefix)

    /**
     * Check if a prefix is valid by checking the file system directly.
     * This is used by FileRSCMProvider to avoid circular dependencies.
     */
    fun isValidPrefixFromFileSystem(
        project: Project,
        prefix: String,
    ): Boolean = RSCMFileIndex.getInstance(project).supportsPrefix(prefix)

    fun isValidPrefix(
        project: Project,
        prefix: String,
    ): Boolean {
        // Check provider manager first (includes both file and Alter constant providers)
        val providerManager = RSCMProviderManager.getInstance(project)
        if (providerManager.supportsPrefix(prefix)) {
            return true
        }

        // Fallback to file-based check for backward compatibility
        return isValidPrefixFromFileSystem(project, prefix)
    }

    /**
     * Extract prefix from RSCM file name (e.g., "items.rscm" -> "items", "temp_objects.rscm" -> "objects").
     */
    private fun getPrefixFromFile(file: RSCMFile): String? {
        val fileName = file.name
        val vFile = file.virtualFile
        var nameWithoutExtension = vFile?.nameWithoutExtension ?: FileUtilRt.getNameWithoutExtension(fileName)

        // Handle temp files from Alter constant provider (temp_prefix.rscm -> prefix)
        if (nameWithoutExtension.startsWith("temp_")) {
            nameWithoutExtension = nameWithoutExtension.removePrefix("temp_")
        }

        return nameWithoutExtension
    }

    /**
     * Get or create an RSCM file for a prefix.
     * Tries to get the actual file first, then falls back to Alter constant provider temp file if needed.
     */
    fun getOrCreateRSCMFile(project: Project, prefix: String): RSCMFile? {
        // Try to get the actual file first (no VFS refresh on hot path)
        val path = constructPath(project, prefix)
        val rscmFile = if (path != null) {
            val vf = VirtualFileManager.getInstance().findFileByNioPath(path)
            if (vf != null) {
                PsiManager.getInstance(project).findFile(vf) as? RSCMFile
            } else {
                null
            }
        } else {
            null
        }

        // If file doesn't exist, check if it's an Alter constant-only prefix and create temp file
        if (rscmFile == null) {
            val alterProvider = AlterConstantProvider.getInstance(project)
            val alterData = alterProvider.getHardcodedDataForPrefix(prefix)

            if (alterData != null) {
                // Use temp file from Alter constant provider
                val fileManager = AlterConstantFileManager.getInstance(project)
                return fileManager.getOrCreateTempFile(prefix, alterData)
            }
        }

        return rscmFile
    }

    /**
     * Find properties using the provider system (combines file and Alter constant providers).
     * This is the new method that queries all providers.
     */
    fun findPropertiesFromProviders(
        file: RSCMFile,
        key: String? = null,
    ): List<RSCMProperty> {
        val project = file.project
        val prefix = getPrefixFromFile(file) ?: return emptyList()
        val providerManager = RSCMProviderManager.getInstance(project)

        return if (key != null) {
            providerManager.getProperties(prefix, key)
        } else {
            providerManager.getAllProperties(prefix)
        }
    }

    fun constructPath(
        project: Project,
        prefix: String,
    ): Path? {
        val indexed = RSCMFileIndex.getInstance(project).getPath(prefix)
        if (indexed != null) return indexed

        // Fallback for callers that need a path for a not-yet-indexed / new file
        val settings = RSCMProjectSettings.getInstance(project)
        val mappingDirectories = settings.getEffectiveSettings().mappingsPaths.filter { it.isNotEmpty() }
        return if (mappingDirectories.isNotEmpty()) {
            Path.of(mappingDirectories[0], "$prefix.${RSCMFileType.INSTANCE.defaultExtension}")
        } else {
            null
        }
    }

    /**
     * Find a file by name in all mappings directories.
     * Supports .rscm, .dat, and .toml files.
     */
    fun findFileInMappingsDirectories(
        project: Project,
        fileName: String,
    ): Path? {
        val settings = RSCMProjectSettings.getInstance(project)
        val effectiveSettings = settings.getEffectiveSettings()
        val mappingDirectories = effectiveSettings.mappingsPaths.filter { it.isNotEmpty() }

        // Validate fileName - reject if it looks like an error message or contains invalid path characters
        if (fileName.isEmpty() ||
            fileName.length > 255 || // Max filename length on most systems
            fileName.contains("\n") ||
            fileName.contains("\r") ||
            fileName.contains(":") || // Colons are invalid in filenames (except drive letters, but we don't allow paths)
            fileName.contains("Expected") || // Likely an error message
            fileName.contains("error") || // Likely an error message
            fileName.contains("Error") || // Likely an error message
            fileName.contains("Exception")
        ) { // Likely an error message
            return null
        }

        // Check if fileName has a valid extension
        if (!fileName.endsWith(".rscm") && !fileName.endsWith(".dat") && !fileName.endsWith(".toml")) {
            return null
        }

        // Additional validation: ensure fileName doesn't contain path separators (should be just a filename)
        if (fileName.contains("/") || fileName.contains("\\")) {
            return null
        }

        // Fast path for .rscm via index
        if (fileName.endsWith(".rscm")) {
            val prefix = fileName.removeSuffix(".rscm")
            RSCMFileIndex.getInstance(project).getPath(prefix)?.let { return it }
        }

        // Search all directories for the file
        for (mappingDirectory in mappingDirectories) {
            try {
                val path = Path.of(mappingDirectory, fileName)
                val file = path.toFile()
                if (file.exists() && file.isFile) {
                    return path
                }
            } catch (_: java.nio.file.InvalidPathException) {
                // Skip invalid paths and continue searching
                continue
            }
        }

        return null
    }

    fun isReferentialMapping(
        project: Project,
        prefix: String,
    ): Boolean = prefix in RSCMProjectSettings.getInstance(project).referentialMappingsMap()

    fun getMappingReference(
        project: Project,
        prefix: String,
    ): String = RSCMProjectSettings.getInstance(project).referentialMappingsMap()[prefix]!!
}
