package dev.openrune.runepack

import com.intellij.psi.tree.IElementType

class RunePackTokenType(debugName: String) : IElementType(debugName, RunePackLanguage)

class RunePackElementType(debugName: String) : IElementType(debugName, RunePackLanguage)

object RunePackTypes {
    @JvmField val LBRACK = RunePackTokenType("LBRACK")
    @JvmField val RBRACK = RunePackTokenType("RBRACK")
    @JvmField val LBRACE = RunePackTokenType("LBRACE")
    @JvmField val RBRACE = RunePackTokenType("RBRACE")
    @JvmField val LPAREN = RunePackTokenType("LPAREN")
    @JvmField val RPAREN = RunePackTokenType("RPAREN")
    @JvmField val DOT = RunePackTokenType("DOT")
    @JvmField val COMMA = RunePackTokenType("COMMA")
    @JvmField val EQ = RunePackTokenType("EQ")
    @JvmField val EQEQ = RunePackTokenType("EQEQ")
    @JvmField val NEQ = RunePackTokenType("NEQ")
    @JvmField val LT = RunePackTokenType("LT")
    @JvmField val LTE = RunePackTokenType("LTE")
    @JvmField val GT = RunePackTokenType("GT")
    @JvmField val GTE = RunePackTokenType("GTE")
    @JvmField val ANDAND = RunePackTokenType("ANDAND")
    @JvmField val OROR = RunePackTokenType("OROR")
    @JvmField val BANG = RunePackTokenType("BANG")
    @JvmField val MINUS = RunePackTokenType("MINUS")
    @JvmField val PLUS = RunePackTokenType("PLUS")
    @JvmField val ARROW = RunePackTokenType("ARROW")
    @JvmField val IDENT = RunePackTokenType("IDENT")
    @JvmField val STRING = RunePackTokenType("STRING")
    @JvmField val INT = RunePackTokenType("INT")
    @JvmField val COMMENT = RunePackTokenType("COMMENT")

    @JvmField val HEADER = RunePackElementType("HEADER")
    @JvmField val FOR_STMT = RunePackElementType("FOR_STMT")
    @JvmField val IF_STMT = RunePackElementType("IF_STMT")
    @JvmField val VAL_STMT = RunePackElementType("VAL_STMT")
    @JvmField val CALL_STMT = RunePackElementType("CALL_STMT")
    @JvmField val PATH = RunePackElementType("PATH")
    @JvmField val ARG_LIST = RunePackElementType("ARG_LIST")
    @JvmField val BLOCK = RunePackElementType("BLOCK")
    @JvmField val LAMBDA = RunePackElementType("LAMBDA")
}
