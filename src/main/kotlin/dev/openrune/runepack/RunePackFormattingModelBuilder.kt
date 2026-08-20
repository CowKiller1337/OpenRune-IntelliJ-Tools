package dev.openrune.runepack

import com.intellij.formatting.FormattingContext
import com.intellij.formatting.FormattingModel
import com.intellij.formatting.FormattingModelBuilder
import com.intellij.formatting.FormattingModelProvider
import com.intellij.formatting.SpacingBuilder
import com.intellij.psi.codeStyle.CodeStyleSettings
import com.intellij.psi.tree.TokenSet

/**
 * Kotlin-like formatting for RunePack: 4-space indents, spaces around operators,
 * space after commas. Works with Reformat Code (Ctrl+Alt+L / Cmd+Option+L).
 */
class RunePackFormattingModelBuilder : FormattingModelBuilder {
    override fun createModel(formattingContext: FormattingContext): FormattingModel {
        val settings = formattingContext.codeStyleSettings
        val block =
            RunePackBlock(
                formattingContext.node,
                createSpacingBuilder(settings),
                settings,
            )
        return FormattingModelProvider.createFormattingModelForPsiFile(
            formattingContext.containingFile,
            block,
            settings,
        )
    }

    companion object {
        private val COMPARE_OPS =
            TokenSet.create(
                RunePackTypes.EQEQ,
                RunePackTypes.NEQ,
                RunePackTypes.LT,
                RunePackTypes.LTE,
                RunePackTypes.GT,
                RunePackTypes.GTE,
                RunePackTypes.ANDAND,
                RunePackTypes.OROR,
            )

        fun createSpacingBuilder(settings: CodeStyleSettings): SpacingBuilder =
            SpacingBuilder(settings, RunePackLanguage)
                .after(RunePackTypes.COMMA)
                .spacing(1, 1, 0, false, 0)
                .before(RunePackTypes.COMMA)
                .spacing(0, 0, 0, false, 0)
                .around(COMPARE_OPS)
                .spacing(1, 1, 0, false, 0)
                // Do NOT around MINUS/PLUS — would break unary `-1`
                .after(RunePackTypes.LPAREN)
                .spacing(0, 0, 0, false, 0)
                .before(RunePackTypes.RPAREN)
                .spacing(0, 0, 0, false, 0)
                .after(RunePackTypes.LBRACK)
                .spacing(0, 0, 0, false, 0)
                .before(RunePackTypes.RBRACK)
                .spacing(0, 0, 0, false, 0)
                .before(RunePackTypes.DOT)
                .spacing(0, 0, 0, false, 0)
                .after(RunePackTypes.DOT)
                .spacing(0, 0, 0, false, 0)
    }
}
