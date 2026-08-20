package dev.openrune.runepack

import com.intellij.formatting.Block
import com.intellij.formatting.ChildAttributes
import com.intellij.formatting.Indent
import com.intellij.formatting.Spacing
import com.intellij.formatting.SpacingBuilder
import com.intellij.formatting.Wrap
import com.intellij.formatting.WrapType
import com.intellij.lang.ASTNode
import com.intellij.psi.TokenType
import com.intellij.psi.codeStyle.CodeStyleSettings
import com.intellij.psi.formatter.common.AbstractBlock
import com.intellij.psi.tree.IElementType

/**
 * Kotlin-like blocks: statements inside `{ … }` get one normal indent.
 * Lambdas stay compact (`{ it == "Wear" }`) with no extra indent.
 */
class RunePackBlock(
    node: ASTNode,
    private val spacingBuilder: SpacingBuilder,
    private val settings: CodeStyleSettings,
    private val indent: Indent = Indent.getNoneIndent(),
) : AbstractBlock(node, Wrap.createWrap(WrapType.NONE, false), null) {
    override fun buildChildren(): List<Block> {
        val result = mutableListOf<Block>()
        var child = myNode.firstChildNode
        while (child != null) {
            if (child.elementType != TokenType.WHITE_SPACE) {
                result +=
                    RunePackBlock(
                        child,
                        spacingBuilder,
                        settings,
                        indentFor(child),
                    )
            }
            child = child.treeNext
        }
        return result
    }

    private fun indentFor(child: ASTNode): Indent =
        when (myNode.elementType) {
            RunePackTypes.BLOCK ->
                when (child.elementType) {
                    RunePackTypes.LBRACE, RunePackTypes.RBRACE -> Indent.getNoneIndent()
                    else -> Indent.getNormalIndent()
                }
            else -> Indent.getNoneIndent()
        }

    override fun getIndent(): Indent = indent

    override fun getSpacing(child1: Block?, child2: Block): Spacing? {
        if (child1 !is RunePackBlock || child2 !is RunePackBlock) {
            return spacingBuilder.getSpacing(this, child1, child2)
        }
        val left = child1.node.elementType
        val right = child2.node.elementType

        structuralSpacing(left, right)?.let { return it }
        opSpacing(left, right)?.let { return it }
        return spacingBuilder.getSpacing(this, child1, child2)
    }

    private fun structuralSpacing(left: IElementType, right: IElementType): Spacing? =
        when (myNode.elementType) {
            RunePackTypes.BLOCK -> {
                if (left == RunePackTypes.LBRACE ||
                    right == RunePackTypes.RBRACE ||
                    (isStmt(left) && isStmt(right))
                ) {
                    Spacing.createSpacing(0, 0, 1, false, 1)
                } else {
                    null
                }
            }
            RunePackTypes.LAMBDA -> {
                when {
                    left == RunePackTypes.LBRACE || right == RunePackTypes.RBRACE ->
                        Spacing.createSpacing(1, 1, 0, false, 0)
                    left == RunePackTypes.ARROW || right == RunePackTypes.ARROW ->
                        Spacing.createSpacing(1, 1, 0, false, 0)
                    else -> null
                }
            }
            RunePackTypes.ARG_LIST -> {
                when {
                    left == RunePackTypes.LPAREN || right == RunePackTypes.RPAREN ->
                        Spacing.createSpacing(0, 0, 0, false, 0)
                    left == RunePackTypes.COMMA -> Spacing.createSpacing(1, 1, 0, false, 0)
                    right == RunePackTypes.COMMA -> Spacing.createSpacing(0, 0, 0, false, 0)
                    else -> null
                }
            }
            RunePackTypes.IF_STMT -> {
                when {
                    left == RunePackTypes.BLOCK || right == RunePackTypes.BLOCK ->
                        Spacing.createSpacing(1, 1, 0, false, 0)
                    right == RunePackTypes.IF_STMT -> Spacing.createSpacing(1, 1, 0, false, 0)
                    left == RunePackTypes.IDENT && right == RunePackTypes.LPAREN ->
                        Spacing.createSpacing(0, 0, 0, false, 0)
                    left == RunePackTypes.IDENT && right == RunePackTypes.IDENT ->
                        Spacing.createSpacing(1, 1, 0, false, 0)
                    else -> null
                }
            }
            RunePackTypes.FOR_STMT -> {
                when {
                    right == RunePackTypes.BLOCK -> Spacing.createSpacing(1, 1, 0, false, 0)
                    left == RunePackTypes.IDENT || right == RunePackTypes.IDENT ->
                        Spacing.createSpacing(1, 1, 0, false, 0)
                    else -> null
                }
            }
            RunePackTypes.VAL_STMT -> {
                when {
                    left == RunePackTypes.EQ || right == RunePackTypes.EQ ->
                        Spacing.createSpacing(1, 1, 0, false, 0)
                    left == RunePackTypes.IDENT && right == RunePackTypes.IDENT ->
                        Spacing.createSpacing(1, 1, 0, false, 0)
                    left == RunePackTypes.PATH && right == RunePackTypes.ARG_LIST ->
                        spaceBeforeArgList()
                    else -> null
                }
            }
            RunePackTypes.CALL_STMT -> {
                if (left == RunePackTypes.PATH && right == RunePackTypes.ARG_LIST) {
                    spaceBeforeArgList()
                } else {
                    null
                }
            }
            else -> {
                when {
                    isStmt(left) && isStmt(right) -> Spacing.createSpacing(0, 0, 1, false, 1)
                    left == RunePackTypes.HEADER && isStmt(right) ->
                        Spacing.createSpacing(0, 0, 1, false, 1)
                    else -> null
                }
            }
        }

    private fun opSpacing(left: IElementType, right: IElementType): Spacing? =
        when {
            right == RunePackTypes.MINUS -> Spacing.createSpacing(1, 1, 0, false, 0)
            left == RunePackTypes.MINUS -> Spacing.createSpacing(0, 0, 0, false, 0)
            left == RunePackTypes.PLUS || right == RunePackTypes.PLUS ->
                Spacing.createSpacing(1, 1, 0, false, 0)
            else -> null
        }

    private fun spaceBeforeArgList(): Spacing {
        var c = myNode.firstChildNode
        while (c != null) {
            if (c.elementType == RunePackTypes.ARG_LIST) {
                var inner = c.firstChildNode
                while (inner != null && inner.elementType == TokenType.WHITE_SPACE) {
                    inner = inner.treeNext
                }
                val first = inner?.elementType
                return if (first == RunePackTypes.LBRACE || first == RunePackTypes.LAMBDA) {
                    Spacing.createSpacing(1, 1, 0, false, 0)
                } else {
                    Spacing.createSpacing(0, 0, 0, false, 0)
                }
            }
            c = c.treeNext
        }
        return Spacing.createSpacing(0, 0, 0, false, 0)
    }

    private fun isStmt(type: IElementType): Boolean =
        type == RunePackTypes.FOR_STMT ||
            type == RunePackTypes.IF_STMT ||
            type == RunePackTypes.VAL_STMT ||
            type == RunePackTypes.CALL_STMT

    override fun isLeaf(): Boolean = myNode.firstChildNode == null

    override fun getChildAttributes(newChildIndex: Int): ChildAttributes =
        when (myNode.elementType) {
            RunePackTypes.BLOCK -> ChildAttributes(Indent.getNormalIndent(), null)
            else -> ChildAttributes(Indent.getNoneIndent(), null)
        }
}
