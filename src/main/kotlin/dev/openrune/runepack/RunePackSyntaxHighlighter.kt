package dev.openrune.runepack

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.HighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.colors.TextAttributesKey.createTextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType

class RunePackSyntaxHighlighter : SyntaxHighlighterBase() {
    override fun getHighlightingLexer() = RunePackLexer()

    override fun getTokenHighlights(tokenType: IElementType): Array<TextAttributesKey> =
        when (tokenType) {
            RunePackTypes.COMMENT -> COMMENT_KEYS
            RunePackTypes.STRING -> STRING_KEYS
            RunePackTypes.INT -> NUMBER_KEYS
            RunePackTypes.IDENT -> IDENT_KEYS
            RunePackTypes.LBRACK,
            RunePackTypes.RBRACK,
            RunePackTypes.LBRACE,
            RunePackTypes.RBRACE,
            RunePackTypes.LPAREN,
            RunePackTypes.RPAREN,
            -> BRACES_KEYS
            RunePackTypes.DOT, RunePackTypes.COMMA -> DOT_KEYS
            RunePackTypes.EQ,
            RunePackTypes.EQEQ,
            RunePackTypes.NEQ,
            RunePackTypes.LT,
            RunePackTypes.LTE,
            RunePackTypes.GT,
            RunePackTypes.GTE,
            RunePackTypes.ANDAND,
            RunePackTypes.OROR,
            RunePackTypes.BANG,
            RunePackTypes.MINUS,
            RunePackTypes.PLUS,
            RunePackTypes.ARROW,
            -> OP_KEYS
            TokenType.BAD_CHARACTER -> BAD_KEYS
            else -> EMPTY
        }

    companion object {
        private val COMMENT = createTextAttributesKey("RUNEPACK_COMMENT", DefaultLanguageHighlighterColors.LINE_COMMENT)
        private val STRING = createTextAttributesKey("RUNEPACK_STRING", DefaultLanguageHighlighterColors.STRING)
        private val NUMBER = createTextAttributesKey("RUNEPACK_NUMBER", DefaultLanguageHighlighterColors.NUMBER)
        private val IDENT = createTextAttributesKey("RUNEPACK_IDENT", DefaultLanguageHighlighterColors.IDENTIFIER)
        private val BRACES = createTextAttributesKey("RUNEPACK_BRACES", DefaultLanguageHighlighterColors.BRACKETS)
        private val DOT = createTextAttributesKey("RUNEPACK_DOT", DefaultLanguageHighlighterColors.DOT)
        private val OP = createTextAttributesKey("RUNEPACK_OP", DefaultLanguageHighlighterColors.OPERATION_SIGN)
        private val BAD = createTextAttributesKey("RUNEPACK_BAD", HighlighterColors.BAD_CHARACTER)

        private val COMMENT_KEYS = arrayOf(COMMENT)
        private val STRING_KEYS = arrayOf(STRING)
        private val NUMBER_KEYS = arrayOf(NUMBER)
        private val IDENT_KEYS = arrayOf(IDENT)
        private val BRACES_KEYS = arrayOf(BRACES)
        private val DOT_KEYS = arrayOf(DOT)
        private val OP_KEYS = arrayOf(OP)
        private val BAD_KEYS = arrayOf(BAD)
        private val EMPTY = emptyArray<TextAttributesKey>()

        val KEYWORD = createTextAttributesKey("RUNEPACK_KEYWORD", DefaultLanguageHighlighterColors.KEYWORD)
        val PHASE = createTextAttributesKey("RUNEPACK_PHASE", DefaultLanguageHighlighterColors.METADATA)
        /** Call receiver / namespace (`oc` in `oc.addiop`). */
        val CALL_RECEIVER = createTextAttributesKey("RUNEPACK_CALL_RECEIVER", DefaultLanguageHighlighterColors.CLASS_NAME)
        /** Function / method name (`addiop`, `indexOfFirst`, `iops`, …). */
        val CALL = createTextAttributesKey("RUNEPACK_CALL", DefaultLanguageHighlighterColors.STATIC_METHOD)

        /** `db` prefix — same look as RSCM gameval prefixes. */
        val DB_PREFIX = createTextAttributesKey("RUNEPACK_DB_PREFIX", DefaultLanguageHighlighterColors.KEYWORD)

        /** `db.<table>` — table name segment. */
        val DB_TABLE = createTextAttributesKey("RUNEPACK_DB_TABLE", DefaultLanguageHighlighterColors.INSTANCE_FIELD)

        /** `db.<table>.<column>` — column / gameval key segment. */
        val DB_COLUMN = createTextAttributesKey("RUNEPACK_DB_COLUMN", DefaultLanguageHighlighterColors.STRING)

        /** Dots inside a `db.table.column` path. */
        val DB_SEPARATOR = createTextAttributesKey("RUNEPACK_DB_SEPARATOR", DefaultLanguageHighlighterColors.OPERATION_SIGN)
    }
}
