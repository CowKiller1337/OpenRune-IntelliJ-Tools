package io.blurite.rscm.language

import com.intellij.lang.ASTNode
import com.intellij.lang.folding.FoldingBuilderEx
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.FoldingGroup
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.util.PsiTreeUtil
import io.blurite.rscm.language.annotator.RSCMAnnotator

/**
 * Folds `"prefix.key"` string literals to the mapped RSCM value.
 *
 * Resolves each literal by its own prefix (O(literals)), instead of scanning every
 * `.rscm` file in the project for every literal.
 *
 * @author Chris
 * @since 12/4/2020
 */
class RSCMFoldingBuilder :
    FoldingBuilderEx(),
    DumbAware {
    override fun buildFoldRegions(
        root: PsiElement,
        document: Document,
        quick: Boolean,
    ): Array<FoldingDescriptor> {
        // Skip expensive provider lookups during quick folding passes (e.g. while typing).
        if (quick) return FoldingDescriptor.EMPTY_ARRAY

        val project = root.project
        val descriptors = ArrayList<FoldingDescriptor>()
        val groups = HashMap<String, FoldingGroup>()
        val literalExpressions = PsiTreeUtil.findChildrenOfType(root, PsiLiteralExpression::class.java)

        for (literalExpression in literalExpressions) {
            val value = literalExpression.value as? String ?: continue
            val separator = RSCMAnnotator.RSCM_SEPARATOR_STR
            val separatorIndex = value.indexOf(separator)
            if (separatorIndex <= 0) continue

            val prefix = value.substring(0, separatorIndex)
            if (!RSCMUtil.isValidPrefix(project, prefix)) continue

            val key = value.substring(separatorIndex + separator.length)
            val rscmFile = RSCMUtil.getOrCreateRSCMFile(project, prefix) ?: continue
            val properties = RSCMUtil.findPropertiesFromProviders(rscmFile, key)
            if (properties.size != 1) continue

            val group = groups.getOrPut(prefix) { FoldingGroup.newGroup(prefix) }
            descriptors.add(
                FoldingDescriptor(
                    literalExpression.node,
                    TextRange(
                        literalExpression.textRange.startOffset + 1,
                        literalExpression.textRange.endOffset - 1,
                    ),
                    group,
                ),
            )
        }

        return descriptors.toTypedArray()
    }

    override fun getPlaceholderText(node: ASTNode): String {
        val retTxt = "..."
        val nodeElement = node.psi as? PsiLiteralExpression ?: return retTxt
        val value = nodeElement.value as? String ?: return retTxt

        val separator = RSCMAnnotator.RSCM_SEPARATOR_STR
        val separatorIndex = value.indexOf(separator)
        if (separatorIndex <= 0) return retTxt

        val prefix = value.substring(0, separatorIndex)
        val project = nodeElement.project
        if (!RSCMUtil.isValidPrefix(project, prefix)) return retTxt

        val key = value.substring(separatorIndex + separator.length)
        val rscmFile = RSCMUtil.getOrCreateRSCMFile(project, prefix) ?: return retTxt
        val place = RSCMUtil.findPropertiesFromProviders(rscmFile, key).firstOrNull()?.value ?: return retTxt

        return place.replace("\n", "\\n").replace("\"", "\\\"")
    }

    override fun isCollapsedByDefault(node: ASTNode) = true
}
