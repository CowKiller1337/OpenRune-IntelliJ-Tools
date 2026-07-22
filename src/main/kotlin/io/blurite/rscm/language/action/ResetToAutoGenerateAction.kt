package io.blurite.rscm.language.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.blurite.rscm.language.psi.RSCMElementFactory
import io.blurite.rscm.language.psi.RSCMFile
import io.blurite.rscm.language.psi.RSCMProperty

/**
 * Sets assigned mapping IDs to `-1` (`key=123` → `key=-1`) so GameValAutoAssigner
 * can assign fresh IDs. Bare keys and existing `-1` values are left alone.
 *
 * Works in `.rscm` files (PSI) and TOML / other text mapping files (line edits).
 */
class ResetToAutoGenerateAction : AnAction(), DumbAware {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val editor = e.getData(CommonDataKeys.EDITOR)
        val file = e.getData(CommonDataKeys.PSI_FILE)
        val visible = editor != null && file != null && isSupportedFile(file) && hasResettableContent(editor, file)
        e.presentation.isEnabledAndVisible = visible
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val file = e.getData(CommonDataKeys.PSI_FILE) ?: return
        if (!isSupportedFile(file)) return

        WriteCommandAction.writeCommandAction(project, file)
            .withName("Reset to Auto Generate")
            .run<RuntimeException> {
                if (file is RSCMFile) {
                    resetRscmProperties(editor, file)
                } else {
                    resetTextLines(editor)
                }
                PsiDocumentManager.getInstance(project).commitDocument(editor.document)
            }
    }

    private fun isSupportedFile(file: PsiFile): Boolean {
        if (file is RSCMFile) return true
        val name = file.virtualFile?.name ?: file.name
        return name.endsWith(".toml", ignoreCase = true) ||
            name.endsWith(".rscm", ignoreCase = true) ||
            name.equals("gamevals.toml", ignoreCase = true)
    }

    private fun hasResettableContent(editor: Editor, file: PsiFile): Boolean {
        return if (file is RSCMFile) {
            collectRscmProperties(editor, file).any { needsReset(it.value) }
        } else {
            collectResettableLineRanges(editor.document, selectionRange(editor)).isNotEmpty()
        }
    }

    private fun resetRscmProperties(editor: Editor, file: RSCMFile) {
        val properties = collectRscmProperties(editor, file)
            .filter { needsReset(it.value) }
            .sortedByDescending { it.textRange.startOffset }

        for (property in properties) {
            val key = property.key ?: continue
            val replacement = RSCMElementFactory.createProperty(file.project, key, "-1") ?: continue
            property.replace(replacement)
        }
    }

    private fun collectRscmProperties(editor: Editor, file: RSCMFile): List<RSCMProperty> {
        val range = selectionRange(editor)
        val properties = PsiTreeUtil.findChildrenOfType(file, RSCMProperty::class.java)
        return properties.filter { property ->
            property.textRange.intersects(range)
        }
    }

    private fun resetTextLines(editor: Editor) {
        val document = editor.document
        val ranges = collectResettableLineRanges(document, selectionRange(editor))
            .sortedByDescending { it.startOffset }

        for (range in ranges) {
            val lineText = document.getText(range)
            val reset = setValueToAuto(lineText) ?: continue
            document.replaceString(range.startOffset, range.endOffset, reset)
        }
    }

    private fun collectResettableLineRanges(document: Document, selection: TextRange): List<TextRange> {
        val startLine = document.getLineNumber(selection.startOffset)
        val endLine = document.getLineNumber((selection.endOffset - 1).coerceAtLeast(selection.startOffset))
        val result = ArrayList<TextRange>()

        for (line in startLine..endLine) {
            val lineStart = document.getLineStartOffset(line)
            val lineEnd = document.getLineEndOffset(line)
            val lineRange = TextRange(lineStart, lineEnd)
            val text = document.getText(lineRange)
            if (setValueToAuto(text) != null) {
                result.add(lineRange)
            }
        }
        return result
    }

    /**
     * `key=value` → `key=-1` (preserves leading indentation).
     * Returns null for section headers, comments, bare keys, or values already `-1`.
     */
    private fun setValueToAuto(line: String): String? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) return null
        if (trimmed.startsWith("[")) return null

        val equalsIndex = line.indexOf('=')
        if (equalsIndex < 0) return null // bare key — leave as-is

        val key = line.substring(0, equalsIndex).trimEnd()
        if (key.isBlank()) return null

        val after = line.substring(equalsIndex + 1).trim()
        if (!needsReset(after)) return null

        val leadingWs = line.takeWhile { it == ' ' || it == '\t' }
        return "$leadingWs${key.trim()}=-1"
    }

    private fun needsReset(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return value.trim() != "-1"
    }

    private fun selectionRange(editor: Editor): TextRange {
        val model = editor.selectionModel
        return if (model.hasSelection()) {
            TextRange(model.selectionStart, model.selectionEnd)
        } else {
            val offset = editor.caretModel.offset
            TextRange(offset, offset)
        }
    }
}
