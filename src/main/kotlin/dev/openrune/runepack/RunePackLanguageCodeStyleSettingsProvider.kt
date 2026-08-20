package dev.openrune.runepack

import com.intellij.application.options.IndentOptionsEditor
import com.intellij.application.options.SmartIndentOptionsEditor
import com.intellij.psi.codeStyle.CodeStyleSettingsCustomizable
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider

/**
 * Defaults match Kotlin: 4-space indent, no tab characters.
 * Settings → Editor → Code Style → RunePack.
 */
class RunePackLanguageCodeStyleSettingsProvider : LanguageCodeStyleSettingsProvider() {
    override fun getLanguage() = RunePackLanguage

    override fun getIndentOptionsEditor(): IndentOptionsEditor = SmartIndentOptionsEditor()

    override fun customizeSettings(consumer: CodeStyleSettingsCustomizable, settingsType: SettingsType) {
        if (settingsType == SettingsType.SPACING_SETTINGS) {
            consumer.showStandardOptions(
                "SPACE_AROUND_ASSIGNMENT_OPERATORS",
                "SPACE_AROUND_EQUALITY_OPERATORS",
                "SPACE_AROUND_LOGICAL_OPERATORS",
                "SPACE_AROUND_ADDITIVE_OPERATORS",
                "SPACE_AFTER_COMMA",
                "SPACE_BEFORE_COMMA",
                "SPACE_WITHIN_METHOD_CALL_PARENTHESES",
                "SPACE_BEFORE_METHOD_CALL_PARENTHESES",
            )
        }
        if (settingsType == SettingsType.WRAPPING_AND_BRACES_SETTINGS) {
            consumer.showStandardOptions("KEEP_LINE_BREAKS", "KEEP_BLANK_LINES_IN_CODE")
        }
    }

    override fun customizeDefaults(
        commonSettings: CommonCodeStyleSettings,
        indentOptions: CommonCodeStyleSettings.IndentOptions,
    ) {
        indentOptions.INDENT_SIZE = 4
        indentOptions.CONTINUATION_INDENT_SIZE = 4
        indentOptions.TAB_SIZE = 4
        indentOptions.USE_TAB_CHARACTER = false
        commonSettings.KEEP_BLANK_LINES_IN_CODE = 1
    }

    override fun getCodeSample(settingsType: SettingsType): String =
        """
        [after_db.toolbelt_items]
        for obj in db.toolbelt_slots.allowed_items {
            val ops = oc.iops(obj)
            var slot = ops.indexOfFirstBlank()
            if (slot != -1) {
                oc.addiop(obj, "Add-to-toolbelt", slot)
            }
        }
        """.trimIndent()
}
