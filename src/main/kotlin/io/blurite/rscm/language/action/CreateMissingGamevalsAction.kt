package io.blurite.rscm.language.action

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import dev.openrune.language.AlterConstantProvider
import io.blurite.rscm.language.RSCMFileIndex

/**
 * Scans the selected file for unresolved `prefix.key` references and creates
 * missing gameval entries as `key=-1` (picked up later by GameValAutoAssigner).
 */
class CreateMissingGamevalsAction : AnAction(), DumbAware {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val project = e.project
        val file = resolvePsiFile(e)
        e.presentation.isEnabledAndVisible =
            project != null && file != null && GamevalMissingSupport.collectMissingRefs(project, file).isNotEmpty()
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val file = resolvePsiFile(e) ?: return
        val missing = GamevalMissingSupport.collectMissingRefs(project, file)
        if (missing.isEmpty()) {
            notify(project, "No missing gamevals found in ${file.name}", NotificationType.INFORMATION)
            return
        }

        val sourceVf = file.virtualFile ?: return
        val grouped = LinkedHashMap<GamevalMissingSupport.WriteTarget, MutableList<GamevalRef>>()
        val failed = mutableListOf<GamevalRef>()

        for (ref in missing) {
            val target = GamevalMissingSupport.resolveWriteTarget(project, sourceVf, ref.prefix)
            if (target == null) {
                failed.add(ref)
            } else {
                grouped.getOrPut(target) { mutableListOf() }.add(ref)
            }
        }

        if (grouped.isEmpty()) {
            notify(
                project,
                "Could not find a gamevals.toml or .rscm target for ${failed.size} missing ref(s)",
                NotificationType.WARNING,
            )
            return
        }

        val writtenLabels = mutableListOf<String>()
        var created = 0

        WriteCommandAction.writeCommandAction(project)
            .withName("Create Missing Gamevals")
            .run<RuntimeException> {
                for ((target, refs) in grouped) {
                    val resolved = GamevalMissingSupport.materialize(target) ?: continue
                    GamevalMissingSupport.appendEntries(project, resolved, refs)
                    created += refs.size
                    writtenLabels.add(GamevalMissingSupport.targetLabel(resolved))
                }
            }

        AlterConstantProvider.getInstance(project).reloadMappings()
        RSCMFileIndex.getInstance(project).invalidate()

        val message = buildString {
            append("Created $created gameval(s) as -1")
            if (writtenLabels.isNotEmpty()) {
                append(" in ${writtenLabels.distinct().joinToString()}")
            }
            if (failed.isNotEmpty()) {
                append(" (${failed.size} skipped — no write target)")
            }
        }
        notify(project, message, NotificationType.INFORMATION)
    }

    private fun resolvePsiFile(e: AnActionEvent): PsiFile? {
        e.getData(CommonDataKeys.PSI_FILE)?.let { return it }
        val project = e.project ?: return null
        val vf = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return null
        if (vf.isDirectory) return null
        return PsiManager.getInstance(project).findFile(vf)
    }

    private fun notify(project: Project, content: String, type: NotificationType) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("OpenRune")
            .createNotification(content, type)
            .notify(project)
    }
}
