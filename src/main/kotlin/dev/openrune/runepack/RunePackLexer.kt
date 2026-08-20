package dev.openrune.runepack

import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType

class RunePackLexer : com.intellij.lexer.LexerBase() {
    private var buffer: CharSequence = ""
    private var startOffset = 0
    private var endOffset = 0
    private var tokenStart = 0
    private var tokenEnd = 0
    private var tokenType: IElementType? = null

    override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
        this.buffer = buffer
        this.startOffset = startOffset
        this.endOffset = endOffset
        this.tokenStart = startOffset
        this.tokenEnd = startOffset
        advance()
    }

    override fun getState(): Int = 0

    override fun getTokenType(): IElementType? = tokenType

    override fun getTokenStart(): Int = tokenStart

    override fun getTokenEnd(): Int = tokenEnd

    override fun getBufferSequence(): CharSequence = buffer

    override fun getBufferEnd(): Int = endOffset

    override fun advance() {
        tokenStart = tokenEnd
        if (tokenStart >= endOffset) {
            tokenType = null
            return
        }

        when (val c = buffer[tokenStart]) {
            ' ', '\t', '\r', '\n' -> {
                var i = tokenStart + 1
                while (i < endOffset && buffer[i].isWhitespace()) i++
                tokenEnd = i
                tokenType = TokenType.WHITE_SPACE
            }
            '#' -> lineComment()
            '/' -> {
                when {
                    tokenStart + 1 < endOffset && buffer[tokenStart + 1] == '/' -> lineComment()
                    tokenStart + 1 < endOffset && buffer[tokenStart + 1] == '*' -> blockComment()
                    else -> {
                        tokenEnd = tokenStart + 1
                        tokenType = TokenType.BAD_CHARACTER
                    }
                }
            }
            '[' -> single(RunePackTypes.LBRACK)
            ']' -> single(RunePackTypes.RBRACK)
            '{' -> single(RunePackTypes.LBRACE)
            '}' -> single(RunePackTypes.RBRACE)
            '(' -> single(RunePackTypes.LPAREN)
            ')' -> single(RunePackTypes.RPAREN)
            '.' -> single(RunePackTypes.DOT)
            ',' -> single(RunePackTypes.COMMA)
            '!' -> {
                if (tokenStart + 1 < endOffset && buffer[tokenStart + 1] == '=') {
                    tokenEnd = tokenStart + 2
                    tokenType = RunePackTypes.NEQ
                } else {
                    single(RunePackTypes.BANG)
                }
            }
            '=' -> {
                if (tokenStart + 1 < endOffset && buffer[tokenStart + 1] == '=') {
                    tokenEnd = tokenStart + 2
                    tokenType = RunePackTypes.EQEQ
                } else {
                    single(RunePackTypes.EQ)
                }
            }
            '<' -> {
                if (tokenStart + 1 < endOffset && buffer[tokenStart + 1] == '=') {
                    tokenEnd = tokenStart + 2
                    tokenType = RunePackTypes.LTE
                } else {
                    single(RunePackTypes.LT)
                }
            }
            '>' -> {
                if (tokenStart + 1 < endOffset && buffer[tokenStart + 1] == '=') {
                    tokenEnd = tokenStart + 2
                    tokenType = RunePackTypes.GTE
                } else {
                    single(RunePackTypes.GT)
                }
            }
            '&' -> {
                if (tokenStart + 1 < endOffset && buffer[tokenStart + 1] == '&') {
                    tokenEnd = tokenStart + 2
                    tokenType = RunePackTypes.ANDAND
                } else {
                    tokenEnd = tokenStart + 1
                    tokenType = TokenType.BAD_CHARACTER
                }
            }
            '|' -> {
                if (tokenStart + 1 < endOffset && buffer[tokenStart + 1] == '|') {
                    tokenEnd = tokenStart + 2
                    tokenType = RunePackTypes.OROR
                } else {
                    tokenEnd = tokenStart + 1
                    tokenType = TokenType.BAD_CHARACTER
                }
            }
            '-' -> {
                if (tokenStart + 1 < endOffset && buffer[tokenStart + 1] == '>') {
                    tokenEnd = tokenStart + 2
                    tokenType = RunePackTypes.ARROW
                } else {
                    single(RunePackTypes.MINUS)
                }
            }
            '+' -> single(RunePackTypes.PLUS)
            '"' -> {
                var i = tokenStart + 1
                while (i < endOffset) {
                    val ch = buffer[i]
                    if (ch == '\\' && i + 1 < endOffset) {
                        i += 2
                        continue
                    }
                    if (ch == '"') {
                        i++
                        break
                    }
                    i++
                }
                tokenEnd = i
                tokenType = RunePackTypes.STRING
            }
            else -> {
                when {
                    c.isDigit() -> {
                        var i = tokenStart + 1
                        while (i < endOffset && buffer[i].isDigit()) i++
                        tokenEnd = i
                        tokenType = RunePackTypes.INT
                    }
                    c.isLetter() || c == '_' -> {
                        var i = tokenStart + 1
                        while (i < endOffset) {
                            val ch = buffer[i]
                            if (ch.isLetterOrDigit() || ch == '_') i++ else break
                        }
                        tokenEnd = i
                        tokenType = RunePackTypes.IDENT
                    }
                    else -> {
                        tokenEnd = tokenStart + 1
                        tokenType = TokenType.BAD_CHARACTER
                    }
                }
            }
        }
    }

    private fun lineComment() {
        var i = tokenStart + 1
        while (i < endOffset && buffer[i] != '\n') i++
        tokenEnd = i
        tokenType = RunePackTypes.COMMENT
    }

    private fun blockComment() {
        var i = tokenStart + 2
        while (i + 1 < endOffset && !(buffer[i] == '*' && buffer[i + 1] == '/')) i++
        tokenEnd = if (i + 1 < endOffset) i + 2 else endOffset
        tokenType = RunePackTypes.COMMENT
    }

    private fun single(type: IElementType) {
        tokenEnd = tokenStart + 1
        tokenType = type
    }
}
