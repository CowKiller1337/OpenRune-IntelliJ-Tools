package dev.openrune.runepack

import com.intellij.lang.ASTNode
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.psi.tree.IElementType

/**
 * Lightweight PsiBuilder parser for RunePack (Kotlin-lite + lambdas).
 */
class RunePackParser : PsiParser {
    override fun parse(root: IElementType, builder: PsiBuilder): ASTNode {
        val rootMarker = builder.mark()
        parseHeader(builder)
        while (!builder.eof()) {
            if (!parseStmt(builder)) {
                builder.error("Unexpected token")
                builder.advanceLexer()
            }
        }
        rootMarker.done(root)
        return builder.treeBuilt
    }

    private fun parseHeader(builder: PsiBuilder) {
        val marker = builder.mark()
        if (!expect(builder, RunePackTypes.LBRACK, "Expected '[phase.name]'")) {
            marker.drop()
            return
        }
        expect(builder, RunePackTypes.IDENT, "Expected phase name")
        expect(builder, RunePackTypes.DOT, "Expected '.' between phase and script name")
        expect(builder, RunePackTypes.IDENT, "Expected script name")
        expect(builder, RunePackTypes.RBRACK, "Expected ']'")
        marker.done(RunePackTypes.HEADER)
    }

    private fun parseStmt(builder: PsiBuilder): Boolean {
        if (builder.tokenType == RunePackTypes.IDENT) {
            when (builder.tokenText) {
                "if" -> {
                    parseIf(builder)
                    return true
                }
                "for" -> {
                    parseFor(builder)
                    return true
                }
                "while" -> {
                    parseWhile(builder)
                    return true
                }
                "val", "var" -> {
                    parseVal(builder)
                    return true
                }
                else -> {
                    val la = builder.lookAhead(1)
                    if (la == RunePackTypes.EQ) {
                        parseAssign(builder)
                        return true
                    }
                    parseCall(builder)
                    return true
                }
            }
        }
        return false
    }

    private fun parseWhile(builder: PsiBuilder) {
        val marker = builder.mark()
        builder.advanceLexer()
        expect(builder, RunePackTypes.LPAREN, "Expected '(' after while")
        parseExpr(builder)
        expect(builder, RunePackTypes.RPAREN, "Expected ')'")
        parseBlock(builder)
        marker.done(RunePackTypes.IF_STMT)
    }

    private fun parseAssign(builder: PsiBuilder) {
        val marker = builder.mark()
        expect(builder, RunePackTypes.IDENT, "Expected name")
        expect(builder, RunePackTypes.EQ, "Expected '='")
        parseExpr(builder)
        marker.done(RunePackTypes.VAL_STMT)
    }

    private fun parseIf(builder: PsiBuilder) {
        val marker = builder.mark()
        builder.advanceLexer()
        expect(builder, RunePackTypes.LPAREN, "Expected '(' after if")
        parseExpr(builder)
        expect(builder, RunePackTypes.RPAREN, "Expected ')' after if condition")
        parseBlock(builder)
        if (builder.tokenType == RunePackTypes.IDENT && builder.tokenText == "else") {
            builder.advanceLexer()
            if (builder.tokenType == RunePackTypes.IDENT && builder.tokenText == "if") {
                parseIf(builder)
            } else {
                parseBlock(builder)
            }
        }
        marker.done(RunePackTypes.IF_STMT)
    }

    private fun parseFor(builder: PsiBuilder) {
        val marker = builder.mark()
        builder.advanceLexer()
        expect(builder, RunePackTypes.IDENT, "Expected loop variable")
        if (builder.tokenType == RunePackTypes.IDENT && builder.tokenText == "in") {
            builder.advanceLexer()
        } else {
            builder.error("Expected 'in'")
        }
        parseExpr(builder)
        parseBlock(builder)
        marker.done(RunePackTypes.FOR_STMT)
    }

    private fun parseVal(builder: PsiBuilder) {
        val marker = builder.mark()
        builder.advanceLexer()
        expect(builder, RunePackTypes.IDENT, "Expected variable name")
        expect(builder, RunePackTypes.EQ, "Expected '='")
        parseExpr(builder)
        marker.done(RunePackTypes.VAL_STMT)
    }

    private fun parseBlock(builder: PsiBuilder) {
        val marker = builder.mark()
        expect(builder, RunePackTypes.LBRACE, "Expected '{'")
        while (!builder.eof() && builder.tokenType != RunePackTypes.RBRACE) {
            if (!parseStmt(builder)) {
                builder.error("Unexpected token in block")
                builder.advanceLexer()
            }
        }
        expect(builder, RunePackTypes.RBRACE, "Expected '}'")
        marker.done(RunePackTypes.BLOCK)
    }

    /** `name(...)`, `name(...) { }`, or `name { }` for trailing-lambda methods. */
    private fun parseCall(builder: PsiBuilder) {
        val marker = builder.mark()
        val lastName = parsePath(builder)
        val args = builder.mark()
        when {
            builder.tokenType == RunePackTypes.LPAREN -> {
                builder.advanceLexer()
                if (builder.tokenType != RunePackTypes.RPAREN && !builder.eof()) {
                    parseExpr(builder)
                    while (builder.tokenType == RunePackTypes.COMMA) {
                        builder.advanceLexer()
                        parseExpr(builder)
                    }
                }
                expect(builder, RunePackTypes.RPAREN, "Expected ')'")
                if (builder.tokenType == RunePackTypes.LBRACE) {
                    parseLambda(builder)
                }
            }
            builder.tokenType == RunePackTypes.LBRACE && lastName in TRAILING_LAMBDA_METHODS ->
                parseLambda(builder)
            else -> builder.error("Expected '(' or '{' after call")
        }
        args.done(RunePackTypes.ARG_LIST)
        marker.done(RunePackTypes.CALL_STMT)
    }

    private fun parseLambda(builder: PsiBuilder) {
        val marker = builder.mark()
        expect(builder, RunePackTypes.LBRACE, "Expected '{'")
        if (builder.tokenType == RunePackTypes.IDENT && builder.lookAhead(1) == RunePackTypes.ARROW) {
            builder.advanceLexer()
            builder.advanceLexer()
        }
        parseExpr(builder)
        expect(builder, RunePackTypes.RBRACE, "Expected '}'")
        marker.done(RunePackTypes.LAMBDA)
    }

    /** @return last identifier in the path (method/property name). */
    private fun parsePath(builder: PsiBuilder): String? {
        val marker = builder.mark()
        if (builder.tokenType != RunePackTypes.IDENT) {
            builder.error("Expected identifier")
            marker.drop()
            return null
        }
        var last = builder.tokenText
        builder.advanceLexer()
        while (builder.tokenType == RunePackTypes.DOT) {
            builder.advanceLexer()
            if (builder.tokenType == RunePackTypes.IDENT) {
                last = builder.tokenText
                builder.advanceLexer()
            } else {
                builder.error("Expected identifier after '.'")
                break
            }
        }
        marker.done(RunePackTypes.PATH)
        return last
    }

    private fun parseExpr(builder: PsiBuilder) {
        parseUnary(builder)
        while (isBinaryOp(builder.tokenType)) {
            builder.advanceLexer()
            parseUnary(builder)
        }
    }

    private fun parseUnary(builder: PsiBuilder) {
        when (builder.tokenType) {
            RunePackTypes.BANG, RunePackTypes.MINUS -> {
                builder.advanceLexer()
                parseUnary(builder)
            }
            else -> parsePrimary(builder)
        }
    }

    private fun parsePrimary(builder: PsiBuilder) {
        when (builder.tokenType) {
            RunePackTypes.STRING, RunePackTypes.INT -> builder.advanceLexer()
            RunePackTypes.LBRACE -> parseLambda(builder)
            RunePackTypes.LPAREN -> {
                builder.advanceLexer()
                parseExpr(builder)
                expect(builder, RunePackTypes.RPAREN, "Expected ')'")
            }
            RunePackTypes.IDENT -> {
                when (builder.tokenText) {
                    "true", "false", "null" -> {
                        builder.advanceLexer()
                        return
                    }
                    "if" -> {
                        builder.advanceLexer()
                        expect(builder, RunePackTypes.LPAREN, "Expected '('")
                        parseExpr(builder)
                        expect(builder, RunePackTypes.RPAREN, "Expected ')'")
                        parseExpr(builder)
                        if (builder.tokenType == RunePackTypes.IDENT && builder.tokenText == "else") {
                            builder.advanceLexer()
                            parseExpr(builder)
                        } else {
                            builder.error("Expected 'else' in if-expression")
                        }
                        return
                    }
                }
                val lastName = parsePath(builder)
                when (builder.tokenType) {
                    RunePackTypes.LPAREN -> {
                        val args = builder.mark()
                        builder.advanceLexer()
                        if (builder.tokenType != RunePackTypes.RPAREN && !builder.eof()) {
                            parseExpr(builder)
                            while (builder.tokenType == RunePackTypes.COMMA) {
                                builder.advanceLexer()
                                parseExpr(builder)
                            }
                        }
                        expect(builder, RunePackTypes.RPAREN, "Expected ')'")
                        if (builder.tokenType == RunePackTypes.LBRACE) {
                            parseLambda(builder)
                        }
                        args.done(RunePackTypes.ARG_LIST)
                    }
                    // Only method-style trailing lambdas, never for db.table.col { block }
                    RunePackTypes.LBRACE -> {
                        if (lastName in TRAILING_LAMBDA_METHODS) {
                            val args = builder.mark()
                            parseLambda(builder)
                            args.done(RunePackTypes.ARG_LIST)
                        }
                    }
                }
            }
            else -> builder.error("Expected expression")
        }
    }

    private fun isBinaryOp(type: IElementType?): Boolean =
        type == RunePackTypes.EQEQ ||
            type == RunePackTypes.NEQ ||
            type == RunePackTypes.LT ||
            type == RunePackTypes.LTE ||
            type == RunePackTypes.GT ||
            type == RunePackTypes.GTE ||
            type == RunePackTypes.ANDAND ||
            type == RunePackTypes.OROR ||
            type == RunePackTypes.PLUS ||
            type == RunePackTypes.MINUS

    private fun expect(builder: PsiBuilder, type: IElementType, message: String): Boolean {
        if (builder.tokenType == type) {
            builder.advanceLexer()
            return true
        }
        builder.error(message)
        return false
    }

    companion object {
        private val TRAILING_LAMBDA_METHODS =
            setOf(
                "indexOfFirst",
                "indexOfFirstBlank",
                "indexOfFirstNull",
                "first",
                "filter",
                "any",
                "all",
                "map",
            )
    }
}
