package dev.openrune.runepack

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.ui.Messages
import com.intellij.psi.PsiDirectory
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiManager

/**
 * File → New / Project view New: create a RunePack `.rp` script.
 */
class CreateRunePackFileAction :
    AnAction("RunePack Script", "Create a RunePack (.rp) cache pack script", RunePackIcons.FILE),
    DumbAware {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = resolveDirectory(e) != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val dir = resolveDirectory(e) ?: return
        val input =
            Messages.showInputDialog(
                project,
                "Script name (without .rp):",
                "New RunePack Script",
                RunePackIcons.FILE,
                "toolbelt_items",
                null,
            ) ?: return
        val safe = input.removeSuffix(".rp").replace(Regex("[^A-Za-z0-9_]"), "_").ifBlank { "script" }
        WriteCommandAction.writeCommandAction(project).withName("Create RunePack Script").run<RuntimeException> {
            var fileName = "$safe.rp"
            var i = 1
            while (dir.findFile(fileName) != null) {
                fileName = "${safe}_$i.rp"
                i++
            }
            val content =
                """
                [after_db.$safe]
                for obj in db.toolbelt_slots.allowed_items {
                    oc.addiop(obj, "Add-to-toolbelt")
                }

                """.trimIndent()
            val file =
                PsiFileFactory
                    .getInstance(project)
                    .createFileFromText(fileName, RunePackFileType.INSTANCE, content)
            dir.add(file)
        }
    }

    private fun resolveDirectory(e: AnActionEvent): PsiDirectory? {
        val project = e.project ?: return null
        val psi = e.getData(CommonDataKeys.PSI_ELEMENT)
        if (psi is PsiDirectory) return psi
        val file = e.getData(CommonDataKeys.PSI_FILE) ?: psi?.containingFile
        val vf = file?.virtualFile?.parent ?: e.getData(CommonDataKeys.VIRTUAL_FILE)
        val dirVf = if (vf?.isDirectory == true) vf else vf?.parent
        return dirVf?.let { PsiManager.getInstance(project).findDirectory(it) }
    }
}
