package dev.openrune.runepack

import com.intellij.lang.ASTNode
import com.intellij.lang.ParserDefinition
import com.intellij.lang.ParserDefinition.SpaceRequirements
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.TokenSet

class RunePackParserDefinition : ParserDefinition {
    companion object {
        private val WHITE_SPACES = TokenSet.create(TokenType.WHITE_SPACE)
        private val COMMENTS = TokenSet.create(RunePackTypes.COMMENT)
        private val STRINGS = TokenSet.create(RunePackTypes.STRING)
        val FILE = IFileElementType(RunePackLanguage)
    }

    override fun createLexer(project: Project) = RunePackLexer()

    override fun createParser(project: Project) = RunePackParser()

    override fun getFileNodeType() = FILE

    override fun getWhitespaceTokens() = WHITE_SPACES

    override fun getCommentTokens() = COMMENTS

    override fun getStringLiteralElements() = STRINGS

    override fun createFile(viewProvider: FileViewProvider) = RunePackFile(viewProvider)

    override fun spaceExistenceTypeBetweenTokens(left: ASTNode?, right: ASTNode?) = SpaceRequirements.MAY

    override fun createElement(node: ASTNode) = RunePackPsiElement(node)
}
