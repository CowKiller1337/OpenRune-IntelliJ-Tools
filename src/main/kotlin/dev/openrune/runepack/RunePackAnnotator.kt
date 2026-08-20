package dev.openrune.runepack

import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.psi.PsiElement
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import io.blurite.rscm.language.provider.RSCMProviderManager

class RunePackAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        when (element.node?.elementType) {
            RunePackTypes.HEADER -> annotateHeader(element, holder)
            RunePackTypes.CALL_STMT -> annotateCall(element, holder)
            RunePackTypes.FOR_STMT -> annotateFor(element, holder)
            RunePackTypes.IF_STMT -> annotateKeywords(element, holder, setOf("if", "else", "while"))
            RunePackTypes.VAL_STMT -> annotateKeywords(element, holder, setOf("val", "var"))
            RunePackTypes.PATH -> {
                annotateDbPath(element, holder)
                val parentType = element.parent?.node?.elementType
                val nextType = nextSignificant(element)?.node?.elementType
                val isCall =
                    parentType == RunePackTypes.CALL_STMT ||
                        nextType == RunePackTypes.ARG_LIST ||
                        nextType == RunePackTypes.LPAREN ||
                        nextType == RunePackTypes.LAMBDA
                if (isCall) {
                    annotateCallPath(
                        element,
                        holder,
                        asStatement = parentType == RunePackTypes.CALL_STMT,
                    )
                } else {
                    // Still colour known function names used as the last path segment
                    annotateKnownMethodName(element, holder)
                }
            }
            RunePackTypes.LAMBDA -> annotateKeywords(element, holder, setOf("it"))
            RunePackTypes.IDENT -> annotateIdent(element, holder)
        }
    }

    private fun annotateHeader(element: PsiElement, holder: AnnotationHolder) {
        val leaves = collectLeaves(element, RunePackTypes.IDENT)
        if (leaves.isEmpty()) {
            holder
                .newAnnotation(HighlightSeverity.ERROR, "Expected [phase.script_name]")
                .range(element.textRange)
                .create()
            return
        }
        val phaseLeaf = leaves[0]
        val phase = phaseLeaf.text
        if (phase !in KNOWN_PHASES) {
            holder
                .newAnnotation(
                    HighlightSeverity.ERROR,
                    "Unknown phase '$phase' (expected: ${KNOWN_PHASES.joinToString()})",
                ).range(phaseLeaf.textRange)
                .create()
        } else {
            holder
                .newSilentAnnotation(HighlightSeverity.INFORMATION)
                .range(phaseLeaf.textRange)
                .textAttributes(RunePackSyntaxHighlighter.PHASE)
                .create()
        }
        if (leaves.size >= 2) {
            holder
                .newSilentAnnotation(HighlightSeverity.INFORMATION)
                .range(leaves[1].textRange)
                .textAttributes(RunePackSyntaxHighlighter.PHASE)
                .create()
        }
    }

    private fun annotateCall(element: PsiElement, holder: AnnotationHolder) {
        val path = element.children.firstOrNull { it.node?.elementType == RunePackTypes.PATH } ?: return
        annotateCallPath(path, holder, asStatement = true)
        val name = path.text
        if (name == "oc.addiop") {
            val args = element.children.firstOrNull { it.node?.elementType == RunePackTypes.ARG_LIST }
            val argCount = countArgs(args)
            if (argCount !in 2..3) {
                holder
                    .newAnnotation(
                        HighlightSeverity.ERROR,
                        "oc.addiop(obj, option[, index]) expects 2 or 3 arguments",
                    ).range(args?.textRange ?: element.textRange)
                    .create()
            }
        }
    }

    /** Colour known calls whether they are statements or expression calls (`val x = oc.equipable(obj)`). */
    private fun annotateCallPath(path: PsiElement, holder: AnnotationHolder, asStatement: Boolean = false) {
        val name = path.text.trim()
        val known = isKnownCall(name)
        if (!known && asStatement) {
            holder
                .newAnnotation(
                    HighlightSeverity.ERROR,
                    "Unknown call '$name'",
                ).range(path.textRange)
                .create()
            return
        }
        // Always colour call-looking paths; known APIs get the function colour even if
        // the receiver isn't `oc` (e.g. ops.indexOfFirst / ops.indexOfFirstBlank).
        highlightCallPath(path, holder, forceFunction = known || looksLikeMethodCall(name))
    }

    private fun annotateKnownMethodName(path: PsiElement, holder: AnnotationHolder) {
        val idents = collectLeaves(path, RunePackTypes.IDENT)
        val fn = idents.lastOrNull() ?: return
        if (fn.text in FUNCTION_NAMES) {
            highlightCallPath(path, holder, forceFunction = true)
        }
    }

    private fun highlightCallPath(path: PsiElement, holder: AnnotationHolder, forceFunction: Boolean) {
        if (!forceFunction) return
        val idents = collectLeaves(path, RunePackTypes.IDENT)
        if (idents.isNotEmpty() && idents[0].text == "db") return
        if (idents.size >= 2) {
            for (receiver in idents.dropLast(1)) {
                holder
                    .newSilentAnnotation(HighlightSeverity.INFORMATION)
                    .range(receiver.textRange)
                    .textAttributes(RunePackSyntaxHighlighter.CALL_RECEIVER)
                    .create()
            }
        }
        val fn = idents.lastOrNull() ?: path
        holder
            .newSilentAnnotation(HighlightSeverity.INFORMATION)
            .range(fn.textRange)
            .textAttributes(RunePackSyntaxHighlighter.CALL)
            .create()
    }

    private fun looksLikeMethodCall(name: String): Boolean {
        val method = name.substringAfterLast('.')
        return method in FUNCTION_NAMES
    }

    private fun annotateFor(element: PsiElement, holder: AnnotationHolder) {
        annotateKeywords(element, holder, setOf("for", "in"))
        val path = element.children.firstOrNull { it.node?.elementType == RunePackTypes.PATH }
        if (path != null && !path.text.startsWith("db.")) {
            holder
                .newAnnotation(
                    HighlightSeverity.WARNING,
                    "for-in target should usually be db.<table>.<column>",
                ).range(path.textRange)
                .create()
        }
    }

    private fun annotateKeywords(element: PsiElement, holder: AnnotationHolder, words: Set<String>) {
        for (leaf in collectLeaves(element, RunePackTypes.IDENT)) {
            if (leaf.text in words) {
                holder
                    .newSilentAnnotation(HighlightSeverity.INFORMATION)
                    .range(leaf.textRange)
                    .textAttributes(RunePackSyntaxHighlighter.KEYWORD)
                    .create()
            }
        }
    }

    /**
     * Color `db.toolbelt_slots.allowed_items` like a gameval:
     * keyword prefix, field table, string column — with resolve checks.
     */
    private fun annotateDbPath(element: PsiElement, holder: AnnotationHolder) {
        val idents = collectLeaves(element, RunePackTypes.IDENT)
        if (idents.isEmpty() || idents[0].text != "db") return

        val dots = collectLeaves(element, RunePackTypes.DOT)
        for (dot in dots) {
            holder
                .newSilentAnnotation(HighlightSeverity.INFORMATION)
                .range(dot.textRange)
                .textAttributes(RunePackSyntaxHighlighter.DB_SEPARATOR)
                .create()
        }

        holder
            .newSilentAnnotation(HighlightSeverity.INFORMATION)
            .range(idents[0].textRange)
            .textAttributes(RunePackSyntaxHighlighter.DB_PREFIX)
            .create()

        val mgr = RSCMProviderManager.getInstance(element.project)

        if (idents.size >= 2) {
            val tableLeaf = idents[1]
            val table = tableLeaf.text
            val tableProps = mgr.getProperties("dbtable", table)
            if (tableProps.isEmpty()) {
                holder
                    .newAnnotation(HighlightSeverity.ERROR, "Unknown db table '$table'")
                    .range(tableLeaf.textRange)
                    .highlightType(ProblemHighlightType.LIKE_UNKNOWN_SYMBOL)
                    .create()
            } else {
                holder
                    .newSilentAnnotation(HighlightSeverity.INFORMATION)
                    .range(tableLeaf.textRange)
                    .textAttributes(RunePackSyntaxHighlighter.DB_TABLE)
                    .create()
            }
        }

        if (idents.size >= 3) {
            val table = idents[1].text
            val columnLeaf = idents[2]
            val column = columnLeaf.text
            val colProps = mgr.getProperties("dbcol", "$table:$column")
            if (colProps.isEmpty()) {
                holder
                    .newAnnotation(
                        HighlightSeverity.ERROR,
                        "Unknown db column '$column' on table '$table'",
                    ).range(columnLeaf.textRange)
                    .highlightType(ProblemHighlightType.LIKE_UNKNOWN_SYMBOL)
                    .create()
            } else {
                holder
                    .newSilentAnnotation(HighlightSeverity.INFORMATION)
                    .range(columnLeaf.textRange)
                    .textAttributes(RunePackSyntaxHighlighter.DB_COLUMN)
                    .create()
            }
        }
    }

    private fun annotateIdent(element: PsiElement, holder: AnnotationHolder) {
        if (element.text in KEYWORDS && element.parent?.node?.elementType == RunePackTypes.FOR_STMT) {
            holder
                .newSilentAnnotation(HighlightSeverity.INFORMATION)
                .range(element.textRange)
                .textAttributes(RunePackSyntaxHighlighter.KEYWORD)
                .create()
        }
    }

    private fun countArgs(args: PsiElement?): Int {
        if (args == null || args.text.isBlank()) return 0
        var count = 0
        var child = args.firstChild
        while (child != null) {
            val type = child.node?.elementType
            if (type == RunePackTypes.PATH ||
                type == RunePackTypes.STRING ||
                type == RunePackTypes.INT ||
                type == RunePackTypes.LAMBDA ||
                type == RunePackTypes.IDENT
            ) {
                count++
            }
            child = child.nextSibling
        }
        if (count == 0) {
            count = collectLeaves(args, RunePackTypes.STRING).size +
                args.children.count {
                    it.node?.elementType == RunePackTypes.PATH ||
                        it.node?.elementType == RunePackTypes.LAMBDA
                }
        }
        return count
    }

    private fun collectLeaves(root: PsiElement, type: IElementType): List<PsiElement> {
        val out = mutableListOf<PsiElement>()
        fun walk(el: PsiElement) {
            if (el.node?.elementType == type && el.firstChild == null) {
                out += el
            }
            var c = el.firstChild
            while (c != null) {
                walk(c)
                c = c.nextSibling
            }
        }
        walk(root)
        return out
    }

    /** Skip whitespace/comments between PATH and `(…)` / `{ … }` arg lists. */
    private fun nextSignificant(element: PsiElement): PsiElement? {
        var n = element.nextSibling
        while (n != null && (n.node?.elementType == TokenType.WHITE_SPACE || n.text.isBlank())) {
            n = n.nextSibling
        }
        return n
    }

    companion object {
        val KNOWN_PHASES = setOf("after_db", "after_config")
        val KEYWORDS = setOf("for", "in", "if", "else", "val", "var", "while", "true", "false", "null")
        val COLLECTION_METHODS =
            setOf(
                "indexOfFirst",
                "indexOfFirstBlank",
                "indexOfFirstNull",
                "first",
                "filter",
                "any",
                "all",
                "map",
                "get",
                "size",
            )
        val OC_METHODS =
            setOf(
                "addiop",
                "equipable",
                "equipslot",
                "iop",
                "iops",
            )
        /** Last path segment names that should use function-call colouring. */
        val FUNCTION_NAMES = COLLECTION_METHODS + OC_METHODS + setOf("range", "blank", "print", "println")
        val KNOWN_CALLS =
            setOf(
                "oc.addiop",
                "oc.equipable",
                "oc.equipslot",
                "oc.iop",
                "oc.iops",
                "range",
                "blank",
                "size",
                "get",
                "indexOfFirst",
                "indexOfFirstBlank",
                "indexOfFirstNull",
                "first",
                "filter",
                "any",
                "all",
                "map",
                "print",
                "println",
            )

        fun isKnownCall(name: String): Boolean {
            val trimmed = name.trim()
            if (trimmed in KNOWN_CALLS) return true
            val method = trimmed.substringAfterLast('.')
            return '.' in trimmed && method in FUNCTION_NAMES
        }
    }
}
