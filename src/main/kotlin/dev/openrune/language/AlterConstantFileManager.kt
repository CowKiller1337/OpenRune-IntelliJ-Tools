package dev.openrune.language

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFileFactory
import io.blurite.rscm.language.RSCMFileType
import io.blurite.rscm.language.RSCMUtil
import io.blurite.rscm.language.psi.RSCMFile
import io.blurite.rscm.language.psi.RSCMProperty
import java.lang.ref.SoftReference

/**
 * Manages temporary virtual files for Alter constant-based RSCM properties.
 * Creates files like "temp_items.rscm" that contain all Alter constant properties for a prefix.
 *
 * A gameval prefix can hold tens of thousands of entries, so the parsed PSI tree for one prefix is
 * expensive. Files are built on demand and held through [SoftReference], letting the GC reclaim prefixes
 * the user has stopped touching instead of pinning every prefix for the life of the project.
 *
 * @author Auto-generated
 */
@Service(Service.Level.PROJECT)
class AlterConstantFileManager(private val project: Project) {

    private val tempFiles = mutableMapOf<String, SoftReference<RSCMFile>>()

    /**
     * Get or create a temporary virtual file for the given prefix.
     * The file will contain all Alter constant properties for that prefix.
     */
    fun getOrCreateTempFile(prefix: String, properties: Map<String, String>): RSCMFile? {
        synchronized(tempFiles) {
            val cached = tempFiles[prefix]?.get()
            if (cached != null && cached.isValid) {
                return cached
            }
        }

        val fileName = "temp_$prefix.${RSCMFileType.INSTANCE.defaultExtension}"
        val psiFile = PsiFileFactory.getInstance(project)
            .createFileFromText(fileName, RSCMFileType.INSTANCE, buildContent(properties)) as? RSCMFile

        if (psiFile != null) {
            synchronized(tempFiles) {
                tempFiles[prefix] = SoftReference(psiFile)
            }
        }

        return psiFile
    }

    /**
     * Render `key=value` lines without the intermediate list and per-entry strings `joinToString` builds.
     */
    private fun buildContent(properties: Map<String, String>): String {
        val builder = StringBuilder(properties.size * ESTIMATED_LINE_LENGTH)
        for ((key, value) in properties) {
            if (builder.isNotEmpty()) builder.append('\n')
            builder.append(key).append('=').append(value)
        }
        return builder.toString()
    }

    /**
     * Get all properties from the temporary file for a prefix.
     */
    fun getAllProperties(prefix: String, properties: Map<String, String>): List<RSCMProperty> {
        val rscmFile = getOrCreateTempFile(prefix, properties) ?: return emptyList()
        return RSCMUtil.findProperties(rscmFile)
    }

    /**
     * Get a specific property from the temporary file for a prefix.
     */
    fun getProperty(prefix: String, key: String, properties: Map<String, String>): List<RSCMProperty> {
        val rscmFile = getOrCreateTempFile(prefix, properties) ?: return emptyList()
        return RSCMUtil.findProperties(rscmFile, key)
    }

    /**
     * Clear the cache of temp files (called when source files change).
     */
    fun clearCache() {
        synchronized(tempFiles) {
            tempFiles.clear()
        }
    }

    companion object {
        private const val ESTIMATED_LINE_LENGTH = 24

        fun getInstance(project: Project): AlterConstantFileManager =
            project.getService(AlterConstantFileManager::class.java)
    }
}
