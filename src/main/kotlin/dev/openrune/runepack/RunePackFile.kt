package dev.openrune.runepack

import com.intellij.extapi.psi.PsiFileBase
import com.intellij.psi.FileViewProvider

class RunePackFile(viewProvider: FileViewProvider) : PsiFileBase(viewProvider, RunePackLanguage) {
    override fun getFileType() = RunePackFileType.INSTANCE

    override fun toString() = "RunePack File"
}
