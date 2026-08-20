package dev.openrune.runepack

import com.intellij.openapi.fileTypes.LanguageFileType

class RunePackFileType : LanguageFileType(RunePackLanguage) {
    override fun getName() = "RunePack"

    override fun getDescription() = "OpenRune RunePack cache pack script (.rp)"

    override fun getDefaultExtension() = "rp"

    override fun getIcon() = RunePackIcons.FILE

    companion object {
        val INSTANCE = RunePackFileType()
    }
}
