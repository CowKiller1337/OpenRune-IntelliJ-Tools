package io.blurite.rscm.language.action

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import dev.openrune.language.AlterConstantProvider
import io.blurite.rscm.language.RSCMFileIndex
import io.blurite.rscm.language.RSCMUtil
import io.blurite.rscm.language.annotator.RSCMAnnotator
import io.blurite.rscm.language.psi.RSCMElementFactory
import io.blurite.rscm.language.psi.RSCMFile
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.toml.lang.psi.TomlKeySegment
import org.toml.lang.psi.TomlLiteral
import java.nio.file.Path

data class GamevalRef(val prefix: String, val key: String)

/**
 * Helpers for scanning unresolved `prefix.key` refs and writing `key=-1` gamevals.
 */
object GamevalMissingSupport {
    private val SECTION_REGEX = Regex("""^\[gamevals\.([^\]]+)\]\s*$""")

    fun collectMissingRefs(project: Project, file: PsiFile): Set<GamevalRef> {
        val refs = LinkedHashSet<GamevalRef>()
        collectCandidateStrings(file).forEach { raw ->
            parseRef(raw)?.let { ref ->
                if (!RSCMUtil.isValidPrefix(project, ref.prefix)) return@forEach
                if (ref.key.isEmpty() || ref.key.contains('$')) return@forEach
                val rscmFile = RSCMUtil.getOrCreateRSCMFile(project, ref.prefix) ?: return@forEach
                if (RSCMUtil.findPropertiesFromProviders(rscmFile, ref.key).isEmpty()) {
                    refs.add(ref)
                }
            }
        }
        return refs
    }

    fun collectCandidateStrings(file: PsiFile): Sequence<String> = sequence {
        PsiTreeUtil.findChildrenOfType(file, PsiLiteralExpression::class.java).forEach { literal ->
            (literal.value as? String)?.let { yield(it) }
        }
        PsiTreeUtil.findChildrenOfType(file, KtStringTemplateExpression::class.java).forEach { template ->
            template.text?.let { yield(it) }
        }
        PsiTreeUtil.findChildrenOfType(file, TomlLiteral::class.java).forEach { literal ->
            yield(literal.text)
        }
        PsiTreeUtil.findChildrenOfType(file, TomlKeySegment::class.java).forEach { segment ->
            yield(segment.text)
        }
    }

    fun parseRef(raw: String): GamevalRef? {
        val value = raw.trim().removeSurrounding("\"")
        val separator = RSCMAnnotator.RSCM_SEPARATOR_STR
        if (!value.contains(separator)) return null
        val prefix = value.substringBefore(separator)
        val key = value.substringAfter(separator)
        if (prefix.isEmpty() || key.isEmpty()) return null
        // Skip dotted multi-segment that isn't a simple prefix.key (e.g. package names)
        if (prefix.contains('.') || prefix.contains('/') || prefix.contains('\\')) return null
        return GamevalRef(prefix, key)
    }

    /**
     * Resolve where to write entries for [prefix], preferring a gamevals.toml near [sourceFile].
     * May return a target that does not exist yet; call [materialize] inside a write action.
     */
    fun resolveWriteTarget(project: Project, sourceFile: VirtualFile, prefix: String): WriteTarget? {
        findNearbyGamevalsToml(sourceFile)?.let { return WriteTarget.ExistingToml(it) }

        resolveModuleResourcesGamevalsPath(sourceFile)?.let { path ->
            val existing = LocalFileSystem.getInstance().findFileByPath(path.replace('\\', '/'))
            return if (existing != null) WriteTarget.ExistingToml(existing) else WriteTarget.NewToml(path)
        }

        AlterConstantProvider.getInstance(project).getTomlSourceFile(prefix)?.let { path ->
            LocalFileSystem.getInstance().findFileByPath(path.replace('\\', '/'))
                ?.let { return WriteTarget.ExistingToml(it) }
        }

        val rscmPath = RSCMFileIndex.getInstance(project).getPath(prefix)
            ?: RSCMUtil.constructPath(project, prefix)
            ?: return null
        val existing = VirtualFileManager.getInstance().findFileByNioPath(rscmPath)
        return if (existing != null) WriteTarget.ExistingRscm(existing) else WriteTarget.NewRscm(rscmPath)
    }

    fun materialize(target: WriteTarget): WriteTarget.Resolved? {
        return when (target) {
            is WriteTarget.ExistingToml -> WriteTarget.Resolved.Toml(target.file)
            is WriteTarget.ExistingRscm -> WriteTarget.Resolved.Rscm(target.file)
            is WriteTarget.NewToml -> {
                val path = Path.of(target.path)
                java.nio.file.Files.createDirectories(path.parent)
                if (!java.nio.file.Files.exists(path)) {
                    java.nio.file.Files.writeString(path, "")
                }
                val vf = VirtualFileManager.getInstance().refreshAndFindFileByNioPath(path) ?: return null
                WriteTarget.Resolved.Toml(vf)
            }
            is WriteTarget.NewRscm -> {
                ensureParentExists(target.path)
                if (!java.nio.file.Files.exists(target.path)) {
                    java.nio.file.Files.writeString(target.path, "")
                }
                val vf = VirtualFileManager.getInstance().refreshAndFindFileByNioPath(target.path) ?: return null
                WriteTarget.Resolved.Rscm(vf)
            }
            is WriteTarget.Resolved -> target
        }
    }

    fun appendEntries(project: Project, target: WriteTarget.Resolved, entries: Collection<GamevalRef>) {
        when (target) {
            is WriteTarget.Resolved.Toml -> appendToToml(project, target.file, entries)
            is WriteTarget.Resolved.Rscm -> appendToRscm(project, target.file, entries)
        }
    }

    fun targetLabel(target: WriteTarget.Resolved): String = target.file.name

    private fun appendToToml(project: Project, file: VirtualFile, entries: Collection<GamevalRef>) {
        val psiFile = PsiManager.getInstance(project).findFile(file) ?: return
        val document = com.intellij.psi.PsiDocumentManager.getInstance(project).getDocument(psiFile) ?: return
        var text = document.text

        val byPrefix = entries.groupBy { it.prefix }
        for ((prefix, refs) in byPrefix) {
            val keysToAdd = refs.map { it.key }.distinct().filter { key ->
                !sectionContainsKey(text, prefix, key)
            }
            if (keysToAdd.isEmpty()) continue

            val sectionHeader = "[gamevals.$prefix]"
            val insertBlock = keysToAdd.joinToString("\n") { "$it=-1" }
            val sectionIndex = findSectionStart(text, prefix)

            if (sectionIndex >= 0) {
                val insertAt = findSectionInsertOffset(text, sectionIndex)
                val needsLeadingNewline = insertAt > 0 && text[insertAt - 1] != '\n'
                val prefixNewline = if (needsLeadingNewline) "\n" else ""
                val suffixNewline = if (insertAt < text.length && text[insertAt] != '\n') "\n" else ""
                text = text.substring(0, insertAt) + prefixNewline + insertBlock + suffixNewline + text.substring(insertAt)
            } else {
                val builder = StringBuilder(text)
                if (builder.isNotEmpty() && !builder.endsWith("\n")) builder.append('\n')
                if (builder.isNotEmpty()) builder.append('\n')
                builder.append(sectionHeader).append('\n')
                builder.append(insertBlock).append('\n')
                text = builder.toString()
            }
        }

        document.setText(text)
        com.intellij.psi.PsiDocumentManager.getInstance(project).commitDocument(document)
    }

    private fun appendToRscm(project: Project, file: VirtualFile, entries: Collection<GamevalRef>) {
        val psiFile = PsiManager.getInstance(project).findFile(file) as? RSCMFile ?: return
        val existing = RSCMUtil.findProperties(psiFile).mapNotNull { it.key }.toHashSet()
        val toAdd = entries.map { it.key }.distinct().filter { it !in existing }
        if (toAdd.isEmpty()) return

        var last = psiFile.node.lastChildNode
        for (key in toAdd) {
            if (last != null) {
                psiFile.node.addChild(RSCMElementFactory.createCRLF(project).node)
            }
            val property = RSCMElementFactory.createProperty(project, key, "-1") ?: continue
            psiFile.node.addChild(property.node)
            last = property.node
        }
    }

    private fun sectionContainsKey(text: String, prefix: String, key: String): Boolean {
        val start = findSectionStart(text, prefix)
        if (start < 0) return false
        val end = findNextSectionStart(text, start + 1)
        val section = text.substring(start, end)
        return section.lineSequence().any { line ->
            val trimmed = line.trim()
            trimmed == key || trimmed.startsWith("$key=") || trimmed.startsWith("$key =")
        }
    }

    private fun findSectionStart(text: String, prefix: String): Int {
        val header = "[gamevals.$prefix]"
        var index = 0
        while (index < text.length) {
            val lineEnd = text.indexOf('\n', index).let { if (it < 0) text.length else it }
            val line = text.substring(index, lineEnd).trim()
            if (line == header || SECTION_REGEX.matchEntire(line)?.groupValues?.get(1) == prefix) {
                return index
            }
            index = lineEnd + 1
        }
        return -1
    }

    private fun findNextSectionStart(text: String, from: Int): Int {
        var index = from
        while (index < text.length) {
            val lineEnd = text.indexOf('\n', index).let { if (it < 0) text.length else it }
            val line = text.substring(index, lineEnd).trim()
            if (line.startsWith("[") && line.endsWith("]")) {
                return index
            }
            index = lineEnd + 1
        }
        return text.length
    }

    private fun findSectionInsertOffset(text: String, sectionStart: Int): Int {
        val afterHeader = text.indexOf('\n', sectionStart).let { if (it < 0) text.length else it + 1 }
        return findNextSectionStart(text, afterHeader)
    }

    private fun findNearbyGamevalsToml(source: VirtualFile): VirtualFile? {
        var dir: VirtualFile? = if (source.isDirectory) source else source.parent
        var depth = 0
        while (dir != null && depth < 12) {
            dir.findChild("gamevals.toml")?.let { return it }
            dir = dir.parent
            depth++
        }
        return null
    }

    private fun resolveModuleResourcesGamevalsPath(source: VirtualFile): String? {
        val path = source.path.replace('\\', '/')
        val markers = listOf("/src/main/kotlin/", "/src/main/java/", "/src/main/resources/")
        val marker = markers.firstOrNull { path.contains(it) } ?: return null
        val moduleRoot = path.substringBefore(marker)
        return "$moduleRoot/src/main/resources/gamevals.toml"
    }

    private fun ensureParentExists(path: Path) {
        val parent = path.parent ?: return
        if (!java.nio.file.Files.exists(parent)) {
            java.nio.file.Files.createDirectories(parent)
        }
    }

    sealed class WriteTarget {
        data class ExistingToml(val file: VirtualFile) : WriteTarget()
        data class ExistingRscm(val file: VirtualFile) : WriteTarget()
        data class NewToml(val path: String) : WriteTarget()
        data class NewRscm(val path: Path) : WriteTarget()

        sealed class Resolved : WriteTarget() {
            abstract val file: VirtualFile
            data class Toml(override val file: VirtualFile) : Resolved()
            data class Rscm(override val file: VirtualFile) : Resolved()
        }
    }
}
