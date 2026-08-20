package dev.openrune.runepack

import com.intellij.lang.cacheBuilder.DefaultWordsScanner
import com.intellij.lang.findUsages.FindUsagesProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiNamedElement
import com.intellij.psi.tree.TokenSet

class RunePackFindUsagesProvider : FindUsagesProvider {
    override fun getWordsScanner() =
        DefaultWordsScanner(
            RunePackLexer(),
            TokenSet.create(RunePackTypes.IDENT),
            TokenSet.create(RunePackTypes.COMMENT),
            TokenSet.create(RunePackTypes.STRING),
        )

    override fun canFindUsagesFor(element: PsiElement): Boolean =
        element is RunePackBuiltinSymbol || element is RunePackPhaseSymbol || element is PsiNamedElement

    override fun getHelpId(element: PsiElement): String? = null

    override fun getType(element: PsiElement): String =
        when (element) {
            is RunePackBuiltinSymbol -> "RunePack API"
            is RunePackPhaseSymbol -> "RunePack phase"
            else -> "RunePack symbol"
        }

    override fun getDescriptiveName(element: PsiElement): String =
        when (element) {
            is RunePackBuiltinSymbol -> element.name ?: ""
            is RunePackPhaseSymbol -> element.name ?: ""
            is PsiNamedElement -> element.name ?: element.text
            else -> element.text
        }

    override fun getNodeText(element: PsiElement, useFullName: Boolean): String =
        getDescriptiveName(element)
}
