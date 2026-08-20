package dev.openrune.runepack

import com.intellij.lang.BracePair
import com.intellij.lang.PairedBraceMatcher
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType

class RunePackBraceMatcher : PairedBraceMatcher {
    override fun getPairs(): Array<BracePair> =
        arrayOf(
            BracePair(RunePackTypes.LBRACE, RunePackTypes.RBRACE, true),
            BracePair(RunePackTypes.LPAREN, RunePackTypes.RPAREN, false),
            BracePair(RunePackTypes.LBRACK, RunePackTypes.RBRACK, false),
        )

    override fun isPairedBracesAllowedBeforeType(lbraceType: IElementType, contextType: IElementType?): Boolean =
        true

    override fun getCodeConstructStart(file: PsiFile, openingBraceOffset: Int): Int = openingBraceOffset
}
