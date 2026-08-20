package dev.openrune.runepack

import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.ide.projectView.ProjectView
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.patterns.PlatformPatterns
import com.intellij.pom.Navigatable
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementResolveResult
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.psi.PsiReference
import com.intellij.psi.PsiReferenceBase
import com.intellij.psi.PsiReferenceContributor
import com.intellij.psi.PsiReferenceProvider
import com.intellij.psi.PsiReferenceRegistrar
import com.intellij.psi.ResolveResult
import com.intellij.psi.TokenType
import com.intellij.psi.impl.FakePsiElement
import com.intellij.util.ProcessingContext
import dev.openrune.language.AlterConstantProvider
import dev.openrune.language.AlterConstantResolveResult
import io.blurite.rscm.language.DatFileEditor
import io.blurite.rscm.language.RSCMUtil
import io.blurite.rscm.language.provider.RSCMProviderManager
import io.blurite.rscm.language.psi.RSCMProperty

/**
 * Ctrl+Click / Find Usages for:
 * - header phase / script name
 * - calls (`oc.addiop`, `print`, …) → RunePack API
 * - `db` → DAT / DB viewer (all tables)
 * - `db.table` / `db.table.column` → gameval line in DAT viewer / TOML
 */
class RunePackReferenceContributor : PsiReferenceContributor() {
    override fun registerReferenceProviders(registrar: PsiReferenceRegistrar) {
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement().withLanguage(RunePackLanguage),
            object : PsiReferenceProvider() {
                override fun getReferencesByElement(
                    element: PsiElement,
                    context: ProcessingContext,
                ): Array<PsiReference> {
                    if (element.node?.elementType == RunePackTypes.PATH) {
                        val parentType = element.parent?.node?.elementType
                        if (parentType == RunePackTypes.CALL_STMT) {
                            return arrayOf(RunePackCallReference(element))
                        }
                        // Expression call: path followed by arg list (skip whitespace)
                        val next = nextSignificant(element)
                        val nextType = next?.node?.elementType
                        if ((nextType == RunePackTypes.ARG_LIST || nextType == RunePackTypes.LPAREN) &&
                            (element.text.trim() in RunePackBuiltinService.BUILTINS ||
                                RunePackAnnotator.isKnownCall(element.text))
                        ) {
                            return arrayOf(RunePackCallReference(element))
                        }
                        if (element.text.startsWith("db.")) {
                            return dbPathReferences(element)
                        }
                    }

                    if (element.node?.elementType != RunePackTypes.IDENT) {
                        return PsiReference.EMPTY_ARRAY
                    }

                    val header = findAncestor(element, RunePackTypes.HEADER)
                    if (header != null) {
                        val idents = identLeaves(header)
                        return when (idents.indexOf(element)) {
                            0 -> arrayOf(RunePackPhaseReference(element))
                            1 -> arrayOf(RunePackScriptNameReference(element))
                            else -> PsiReference.EMPTY_ARRAY
                        }
                    }

                    val path = findAncestor(element, RunePackTypes.PATH) ?: return PsiReference.EMPTY_ARRAY
                    val nextType = nextSignificant(path)?.node?.elementType
                    if (path.parent?.node?.elementType == RunePackTypes.CALL_STMT ||
                        nextType == RunePackTypes.ARG_LIST ||
                        nextType == RunePackTypes.LPAREN
                    ) {
                        if (path.text.trim() in RunePackBuiltinService.BUILTINS ||
                            RunePackAnnotator.isKnownCall(path.text) ||
                            path.parent?.node?.elementType == RunePackTypes.CALL_STMT
                        ) {
                            return arrayOf(RunePackCallReference(path, element))
                        }
                    }
                    if (path.text.startsWith("db")) {
                        return dbPathReferences(path, element)
                    }

                    return PsiReference.EMPTY_ARRAY
                }
            },
        )
    }

    private fun dbPathReferences(
        path: PsiElement,
        focus: PsiElement? = null,
    ): Array<PsiReference> {
        val leaves = identLeaves(path)
        val parts = leaves.map { it.text }
        if (parts.isEmpty() || parts[0] != "db") {
            return PsiReference.EMPTY_ARRAY
        }
        if (focus != null) {
            return when (leaves.indexOf(focus)) {
                0 -> arrayOf(RunePackDbRootReference(focus))
                1 -> if (parts.size >= 2) arrayOf(RunePackDbTableReference(focus, parts[1])) else PsiReference.EMPTY_ARRAY
                2 ->
                    if (parts.size >= 3) {
                        arrayOf(RunePackDbColumnReference(focus, parts[1], parts[2]))
                    } else {
                        PsiReference.EMPTY_ARRAY
                    }
                else -> PsiReference.EMPTY_ARRAY
            }
        }
        return when {
            parts.size >= 3 -> arrayOf(RunePackDbColumnReference(path, parts[1], parts[2]))
            parts.size >= 2 -> arrayOf(RunePackDbTableReference(path, parts[1]))
            else -> arrayOf(RunePackDbRootReference(path))
        }
    }
}

private fun findAncestor(element: PsiElement, type: com.intellij.psi.tree.IElementType): PsiElement? {
    var current: PsiElement? = element
    while (current != null) {
        if (current.node?.elementType == type) return current
        current = current.parent
    }
    return null
}

private fun identLeaves(root: PsiElement): List<PsiElement> {
    val out = mutableListOf<PsiElement>()
    fun walk(el: PsiElement) {
        if (el.node?.elementType == RunePackTypes.IDENT && el.firstChild == null) {
            out += el
        }
        var c = el.firstChild
        while (c != null) {
            walk(c)
            c = c.nextSibling
        }
    }
    walk(root)
    return out
}

private fun nextSignificant(element: PsiElement): PsiElement? {
    var n = element.nextSibling
    while (n != null && (n.node?.elementType == TokenType.WHITE_SPACE || n.text.isBlank())) {
        n = n.nextSibling
    }
    return n
}

/** Wrap Alter temp_*.rscm properties so Ctrl+Click opens DAT Viewer / TOML like normal gamevals. */
private fun resolveAlterGameval(
    project: Project,
    prefix: String,
    properties: List<RSCMProperty>,
): Array<ResolveResult> {
    if (properties.isEmpty()) return ResolveResult.EMPTY_ARRAY
    val alter = AlterConstantProvider.getInstance(project)
    val alterData = alter.getHardcodedDataForPrefix(prefix)
    return properties
        .map { property ->
            val fileName = property.containingFile?.name.orEmpty()
            if (alterData != null && fileName.startsWith("temp_") && fileName.endsWith(".rscm")) {
                val key = property.key
                val toml = alter.getTomlSourceFile(prefix, key)
                val dat = alter.getDatSourceFile(prefix, key)
                AlterConstantResolveResult(property, prefix, alterData, toml, dat?.first, dat?.second)
            } else {
                PsiElementResolveResult(property)
            }
        }.toTypedArray()
}

class RunePackPhaseReference(
    element: PsiElement,
) : PsiReferenceBase<PsiElement>(element, true),
    PsiPolyVariantReference {
    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> {
        val name = element.text
        if (name !in RunePackBuiltinService.PHASES) return ResolveResult.EMPTY_ARRAY
        val symbol = RunePackBuiltinService.getInstance(element.project).getPhase(name)
        return arrayOf(PsiElementResolveResult(symbol))
    }

    override fun resolve(): PsiElement? = multiResolve(false).firstOrNull()?.element

    override fun getVariants(): Array<Any> =
        RunePackBuiltinService.PHASES.map { (name, meta) ->
            LookupElementBuilder
                .create(RunePackBuiltinService.getInstance(element.project).getPhase(name), name)
                .withBoldness(true)
                .withIcon(RunePackIcons.FILE)
                .withTypeText(meta.signature)
        }.toTypedArray()
}

class RunePackScriptNameReference(
    element: PsiElement,
) : PsiReferenceBase<PsiElement>(element, true),
    PsiPolyVariantReference {
    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> {
        val target = ProjectViewTarget(element.containingFile ?: return ResolveResult.EMPTY_ARRAY)
        return arrayOf(PsiElementResolveResult(target))
    }

    override fun resolve(): PsiElement? = multiResolve(false).firstOrNull()?.element

    override fun getVariants(): Array<Any> {
        val file = element.containingFile ?: return emptyArray()
        val suggested = file.name.removeSuffix(".rp")
        return arrayOf(
            LookupElementBuilder
                .create(suggested)
                .withIcon(RunePackIcons.FILE)
                .withTypeText("this script file"),
        )
    }
}

class RunePackCallReference(
    pathElement: PsiElement,
    focus: PsiElement = pathElement,
) : PsiReferenceBase<PsiElement>(focus, TextRange(0, focus.textLength), true),
    PsiPolyVariantReference {
    private val qualifiedName: String = pathElement.text.trim()

    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> {
        val key =
            when {
                qualifiedName in RunePackBuiltinService.BUILTINS -> qualifiedName
                qualifiedName.substringAfterLast('.') in RunePackBuiltinService.BUILTINS ->
                    qualifiedName.substringAfterLast('.')
                else -> return ResolveResult.EMPTY_ARRAY
            }
        val symbol = RunePackBuiltinService.getInstance(element.project).get(key)
        return arrayOf(PsiElementResolveResult(symbol))
    }

    override fun resolve(): PsiElement? = multiResolve(false).firstOrNull()?.element

    override fun getVariants(): Array<Any> =
        RunePackBuiltinService.BUILTINS.map { (name, meta) ->
            LookupElementBuilder
                .create(name)
                .withIcon(RunePackIcons.FILE)
                .withTypeText(meta.signature)
        }.toTypedArray()
}

/** Ctrl+Click `db` → open dbtable DAT / DB viewer (all tables). */
class RunePackDbRootReference(
    element: PsiElement,
) : PsiReferenceBase<PsiElement>(element, true),
    PsiPolyVariantReference {
    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> =
        arrayOf(PsiElementResolveResult(RunePackDbViewerTarget(element.project)))

    override fun resolve(): PsiElement? = multiResolve(false).firstOrNull()?.element

    override fun getVariants(): Array<Any> =
        arrayOf(
            LookupElementBuilder
                .create("db.")
                .withIcon(RunePackIcons.FILE)
                .withTypeText("db.<table>.<column>"),
        )
}

class RunePackDbTableReference(
    element: PsiElement,
    private val table: String,
) : PsiReferenceBase<PsiElement>(element, true),
    PsiPolyVariantReference {
    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> {
        val props = RSCMProviderManager.getInstance(element.project).getProperties("dbtable", table)
        return resolveAlterGameval(element.project, "dbtable", props)
    }

    override fun resolve(): PsiElement? = multiResolve(false).firstOrNull()?.element

    override fun getVariants(): Array<Any> =
        RSCMProviderManager
            .getInstance(element.project)
            .getAllProperties("dbtable")
            .mapNotNull { it.key }
            .distinct()
            .map {
                LookupElementBuilder.create(it).withIcon(RunePackIcons.FILE).withTypeText("dbtable")
            }.toTypedArray()
}

class RunePackDbColumnReference(
    element: PsiElement,
    private val table: String,
    private val column: String,
) : PsiReferenceBase<PsiElement>(element, true),
    PsiPolyVariantReference {
    private val key = "$table:$column"

    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> {
        val props = RSCMProviderManager.getInstance(element.project).getProperties("dbcol", key)
        return resolveAlterGameval(element.project, "dbcol", props)
    }

    override fun resolve(): PsiElement? = multiResolve(false).firstOrNull()?.element

    override fun getVariants(): Array<Any> {
        val needle = "$table:"
        return RSCMProviderManager
            .getInstance(element.project)
            .getAllProperties("dbcol")
            .mapNotNull { it.key }
            .filter { it.startsWith(needle) }
            .map { it.substringAfter(':') }
            .distinct()
            .map {
                LookupElementBuilder.create(it).withIcon(RunePackIcons.FILE).withTypeText("dbcol.$table")
            }.toTypedArray()
    }
}

/** Opens the dbtable DAT viewer (or TOML gamevals) like the normal DB / Alter navigation. */
private class RunePackDbViewerTarget(
    private val project: Project,
) : FakePsiElement(),
    Navigatable {
    override fun getProject(): Project = project

    override fun getParent(): PsiElement = this

    override fun getName(): String = "db"

    override fun getText(): String = "dbtable"

    override fun canNavigate(): Boolean = true

    override fun canNavigateToSource(): Boolean = true

    override fun navigate(requestFocus: Boolean) {
        val alter = AlterConstantProvider.getInstance(project)

        // Prefer TOML gamevals section if present
        val tomlPath = alter.getTomlSourceFile("dbtable")
        if (tomlPath != null) {
            val vf = LocalFileSystem.getInstance().findFileByPath(tomlPath)
            if (vf != null) {
                navigateTomlSection(vf, "dbtable", requestFocus)
                return
            }
        }

        // Open DAT viewer on the dbtable table (all keys / tables listed)
        val datInfo = alter.getDatSourceFile("dbtable")
        if (datInfo != null) {
            openDatViewer(datInfo.first, datInfo.second, requestFocus)
            return
        }

        for (name in listOf("dbtable.dat", "gamevals_dbtable.dat")) {
            val path = RSCMUtil.findFileInMappingsDirectories(project, name) ?: continue
            val vf =
                VirtualFileManager.getInstance().refreshAndFindFileByNioPath(path)
                    ?: LocalFileSystem.getInstance().findFileByPath(path.toString())
            if (vf != null) {
                openDatViewer(vf.path, "dbtable", requestFocus)
                return
            }
        }
    }

    private fun navigateTomlSection(
        virtualFile: com.intellij.openapi.vfs.VirtualFile,
        prefix: String,
        requestFocus: Boolean,
    ) {
        val psiFile = com.intellij.psi.PsiManager.getInstance(project).findFile(virtualFile) ?: return
        val lines = psiFile.text.split(Regex("\r?\n"))
        val header = "[gamevals.$prefix]"
        for ((index, line) in lines.withIndex()) {
            if (line.trim() == header) {
                OpenFileDescriptor(project, virtualFile, index, 0).navigate(requestFocus)
                return
            }
        }
        OpenFileDescriptor(project, virtualFile).navigate(requestFocus)
    }

    private fun openDatViewer(
        datPath: String,
        tableName: String,
        requestFocus: Boolean,
    ) {
        val virtualFile =
            LocalFileSystem.getInstance().findFileByPath(datPath)
                ?: VirtualFileManager.getInstance().refreshAndFindFileByNioPath(java.nio.file.Paths.get(datPath))
                ?: return

        val fileEditorManager = FileEditorManager.getInstance(project)
        val existing = fileEditorManager.getAllEditors(virtualFile).firstOrNull { it is DatFileEditor } as? DatFileEditor
        if (existing != null) {
            existing.selectTable(tableName)
            fileEditorManager.openFile(virtualFile, requestFocus)
            return
        }

        virtualFile.putUserData(DatFileEditor.SELECTED_TABLE_KEY, tableName)
        OpenFileDescriptor(project, virtualFile).navigate(requestFocus)
    }
}

private class ProjectViewTarget(
    private val file: com.intellij.psi.PsiFile,
) : FakePsiElement() {
    override fun getParent(): PsiElement = file

    override fun getContainingFile() = file

    override fun getProject() = file.project

    override fun getName(): String = file.name

    override fun canNavigate(): Boolean = file.virtualFile != null

    override fun canNavigateToSource(): Boolean = true

    override fun navigate(requestFocus: Boolean) {
        val vf = file.virtualFile ?: return
        val project = file.project
        ToolWindowManager.getInstance(project).getToolWindow("Project")?.activate({
            ProjectView.getInstance(project).select(file, vf, requestFocus)
        }, true)
    }

    override fun getText(): String = file.name

    override fun getTextRange() = file.textRange
}
