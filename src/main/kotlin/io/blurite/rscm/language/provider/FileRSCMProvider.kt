package io.blurite.rscm.language.provider

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiManager
import io.blurite.rscm.language.RSCMUtil
import io.blurite.rscm.language.psi.RSCMFile
import io.blurite.rscm.language.psi.RSCMProperty

/**
 * Provider that loads properties from .rscm files.
 * This wraps the existing file-based loading mechanism.
 *
 * @author Auto-generated
 */
class FileRSCMProvider(private val project: Project) : RSCMProvider {

    override fun getAllProperties(prefix: String): List<RSCMProperty> {
        val rscmFile = findRscmFile(prefix) ?: return emptyList()
        return RSCMUtil.findProperties(rscmFile)
    }

    override fun getProperties(prefix: String, key: String): List<RSCMProperty> {
        val rscmFile = findRscmFile(prefix) ?: return emptyList()
        return RSCMUtil.findProperties(rscmFile, key)
    }

    override fun supportsPrefix(prefix: String): Boolean {
        // Check file system directly to avoid circular dependency with RSCMUtil.isValidPrefix()
        return RSCMUtil.isValidPrefixFromFileSystem(project, prefix)
    }

    override fun containsKey(prefix: String, key: String): Boolean {
        // The key map is a CachedValue on the file, so this is a hash lookup once the file is parsed.
        val rscmFile = findRscmFile(prefix) ?: return false
        return RSCMUtil.findProperties(rscmFile, key).isNotEmpty()
    }

    override fun getValue(prefix: String, key: String): String? {
        val rscmFile = findRscmFile(prefix) ?: return null
        return RSCMUtil.findProperties(rscmFile, key).firstOrNull()?.value
    }

    override fun getKeys(prefix: String): Collection<String> {
        val rscmFile = findRscmFile(prefix) ?: return emptyList()
        return RSCMUtil.findPropertyKeys(rscmFile)
    }

    private fun findRscmFile(prefix: String): RSCMFile? {
        if (!supportsPrefix(prefix)) return null
        val path = RSCMUtil.constructPath(project, prefix) ?: return null
        // findFileByNioPath avoids forcing a VFS refresh on every resolve/annotate call
        val vf = VirtualFileManager.getInstance().findFileByNioPath(path) ?: return null
        return PsiManager.getInstance(project).findFile(vf) as? RSCMFile
    }
}
