package dev.openrune.runepack

import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionProvider
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.completion.CompletionUtilCore
import com.intellij.codeInsight.completion.InsertHandler
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.openapi.editor.EditorModificationUtil
import com.intellij.patterns.PlatformPatterns
import com.intellij.util.ProcessingContext
import io.blurite.rscm.language.provider.RSCMProviderManager

/**
 * Context-aware RunePack completions: phases, oc.*, db.&lt;table&gt;.&lt;column&gt; from gamevals.
 */
class RunePackCompletionContributor : CompletionContributor() {
    init {
        extend(
            CompletionType.BASIC,
            PlatformPatterns.psiElement().withLanguage(RunePackLanguage),
            object : CompletionProvider<CompletionParameters>() {
                override fun addCompletions(
                    parameters: CompletionParameters,
                    context: ProcessingContext,
                    resultSet: CompletionResultSet,
                ) {
                    val project = parameters.position.project
                    val textBefore = textBeforeCaret(parameters)
                    val tail = textBefore.takeLast(80)
                    val mgr = RSCMProviderManager.getInstance(project)
                    val service = RunePackBuiltinService.getInstance(project)
                    val result = withCleanPrefix(resultSet)

                    when {
                        lookingAtHeader(textBefore) -> {
                            val line = textBefore.substringAfterLast('\n').trimStart()
                            when {
                                // [after_db.  → script name suggestions
                                Regex("""\[\s*\w+\.\w*$""").containsMatchIn(line) ->
                                    addHeaderScriptName(result, parameters)
                                else -> addPhases(result, service)
                            }
                        }
                        // db. / db.partial → tables
                        dbTableContext(tail) -> addTables(result, mgr)
                        // db.table. / db.table.partial → columns
                        columnContext(tail) != null ->
                            addColumns(result, mgr, columnContext(tail)!!)
                        tail.endsWith("oc.") || Regex("""\boc\.\w*$""").containsMatchIn(tail) ->
                            addOcMembers(result, service)
                        afterKeyword(tail, "for") -> {
                            result.addElement(
                                LookupElementBuilder
                                    .create("obj")
                                    .withTypeText("loop variable")
                                    .withInsertHandler(append(" in db.")),
                            )
                            result.addElement(
                                LookupElementBuilder
                                    .create("item")
                                    .withTypeText("loop variable")
                                    .withInsertHandler(append(" in db.")),
                            )
                        }
                        afterKeyword(tail, "in") -> {
                            result.addElement(
                                LookupElementBuilder
                                    .create("db.")
                                    .withIcon(RunePackIcons.FILE)
                                    .withTypeText("db.<table>.<column>")
                                    .withInsertHandler(moveCaretAfterInsert()),
                            )
                            addTables(result, mgr, insertPrefix = "db.")
                        }
                        else -> {
                            addKeywords(result)
                            addRoots(result)
                            addPhases(result, service)
                            addOcMembers(result, service)
                            addTables(result, mgr, insertPrefix = "db.")
                        }
                    }
                }
            },
        )
    }

    /** Strip IntelliJ's dummy identifier so table/member names are not filtered out. */
    private fun withCleanPrefix(result: CompletionResultSet): CompletionResultSet {
        val raw = result.prefixMatcher.prefix
        val clean =
            raw
                .substringBefore(CompletionUtilCore.DUMMY_IDENTIFIER_TRIMMED)
                .substringBefore("IntellijIdeaRulezzz")
        return if (clean != raw) result.withPrefixMatcher(clean) else result
    }

    private fun textBeforeCaret(parameters: CompletionParameters): String {
        val text = parameters.editor.document.text
        val offset = parameters.offset.coerceIn(0, text.length)
        return text
            .take(offset)
            .replace(CompletionUtilCore.DUMMY_IDENTIFIER, "")
            .replace(CompletionUtilCore.DUMMY_IDENTIFIER_TRIMMED, "")
            .replace("IntellijIdeaRulezzz", "")
    }

    private fun addOcMembers(result: CompletionResultSet, service: RunePackBuiltinService) {
        fun member(name: String, insertArgs: String) {
            val q = "oc.$name"
            val symbol = service.get(q)
            result.addElement(
                LookupElementBuilder
                    .create(symbol, name)
                    .withIcon(RunePackIcons.FILE)
                    .withTypeText(RunePackBuiltinService.BUILTINS[q]?.signature ?: q)
                    .withInsertHandler { ctx, _ ->
                        EditorModificationUtil.insertStringAtCaret(ctx.editor, insertArgs)
                        if (insertArgs.contains("\"\"")) {
                            ctx.editor.caretModel.moveToOffset(ctx.editor.caretModel.offset - 2)
                        }
                    },
            )
        }
        member("addiop", "(obj, \"\")")
        member("equipable", "(obj)")
        member("equipslot", "(obj)")
        member("iop", "(obj, 1)")
    }

    private fun addKeywords(result: CompletionResultSet) {
        for (kw in listOf("if", "else", "val", "var", "while", "for", "in", "true", "false", "null")) {
            result.addElement(
                LookupElementBuilder
                    .create(kw)
                    .withBoldness(true)
                    .withTypeText("keyword"),
            )
        }
        result.addElement(
            LookupElementBuilder
                .create("if")
                .withPresentableText("if (…) { }")
                .withBoldness(true)
                .withTypeText("keyword")
                .withInsertHandler(append(" (true) {\n  \n}")),
        )
        result.addElement(
            LookupElementBuilder
                .create("val")
                .withPresentableText("val name = …")
                .withBoldness(true)
                .withTypeText("keyword")
                .withInsertHandler(append(" name = ")),
        )
        result.addElement(
            LookupElementBuilder
                .create("for")
                .withBoldness(true)
                .withTypeText("keyword")
                .withInsertHandler(append(" obj in db.")),
        )
    }

    private fun addRoots(result: CompletionResultSet) {
        result.addElement(
            LookupElementBuilder
                .create("oc.")
                .withIcon(RunePackIcons.FILE)
                .withTypeText("item config ops")
                .withInsertHandler(moveCaretAfterInsert()),
        )
        result.addElement(
            LookupElementBuilder
                .create("db.")
                .withIcon(RunePackIcons.FILE)
                .withTypeText("db.<table>.<column>")
                .withInsertHandler(moveCaretAfterInsert()),
        )
        result.addElement(call("print", "Log during pack", "print(\"\")"))
        result.addElement(call("println", "Log during pack", "println(\"\")"))
    }

    private fun addPhases(result: CompletionResultSet, service: RunePackBuiltinService) {
        for ((name, meta) in RunePackBuiltinService.PHASES) {
            result.addElement(
                LookupElementBuilder
                    .create(service.getPhase(name), name)
                    .withBoldness(true)
                    .withIcon(RunePackIcons.FILE)
                    .withTypeText(meta.signature)
                    .withInsertHandler(append(".")),
            )
        }
    }

    private fun addHeaderScriptName(result: CompletionResultSet, parameters: CompletionParameters) {
        val suggested = parameters.originalFile.name.removeSuffix(".rp")
        result.addElement(
            LookupElementBuilder
                .create(suggested)
                .withIcon(RunePackIcons.FILE)
                .withTypeText("this .rp file")
                .withInsertHandler(append("]")),
        )
    }

    private fun addTables(
        result: CompletionResultSet,
        mgr: RSCMProviderManager,
        insertPrefix: String = "",
    ) {
        val tables =
            mgr
                .getAllProperties("dbtable")
                .mapNotNull { it.key }
                .distinct()
                .sorted()
        for (table in tables) {
            val lookup = insertPrefix + table
            result.addElement(
                LookupElementBuilder
                    .create(lookup)
                    .withPresentableText(table)
                    .withIcon(RunePackIcons.FILE)
                    .withTypeText("dbtable")
                    .withInsertHandler(append(".")),
            )
        }
        if (tables.isEmpty()) {
            result.addElement(
                LookupElementBuilder
                    .create(insertPrefix + "toolbelt_slots")
                    .withPresentableText("toolbelt_slots")
                    .withIcon(RunePackIcons.FILE)
                    .withTypeText("dbtable (hint)"),
            )
        }
    }

    private fun addColumns(
        result: CompletionResultSet,
        mgr: RSCMProviderManager,
        table: String,
    ) {
        val needle = "$table:"
        val columns =
            mgr
                .getAllProperties("dbcol")
                .mapNotNull { it.key }
                .filter { it.startsWith(needle) }
                .map { it.substringAfter(':') }
                .distinct()
                .sorted()
        for (col in columns) {
            result.addElement(
                LookupElementBuilder
                    .create(col)
                    .withIcon(RunePackIcons.FILE)
                    .withTypeText("dbcol.$table"),
            )
        }
        if (columns.isEmpty()) {
            for (hint in listOf("allowed_items", "slot_index", "display_name")) {
                result.addElement(
                    LookupElementBuilder
                        .create(hint)
                        .withIcon(RunePackIcons.FILE)
                        .withTypeText("column hint"),
                )
            }
        }
    }

    private fun call(name: String, type: String, insert: String = name): LookupElementBuilder =
        LookupElementBuilder
            .create(name)
            .withIcon(RunePackIcons.FILE)
            .withTypeText(type)
            .withInsertHandler { ctx, _ ->
                val editor = ctx.editor
                val doc = editor.document
                val start = ctx.startOffset
                val end = ctx.tailOffset
                doc.replaceString(start, end, insert)
                if (insert.endsWith("\")")) {
                    editor.caretModel.moveToOffset(start + insert.length - 2)
                } else {
                    editor.caretModel.moveToOffset(start + insert.length)
                }
            }

    private fun lookingAtHeader(textBefore: String): Boolean {
        val line = textBefore.substringAfterLast('\n').trimStart()
        return line.startsWith("[") && !line.contains(']')
    }

    /** `db.` or `db.partialTable` (not yet at column segment). */
    private fun dbTableContext(textBefore: String): Boolean {
        val tail = textBefore.takeLast(60)
        if (columnContext(tail) != null) return false
        return Regex("""(?:^|[^\w])db\.\w*$""").containsMatchIn(tail)
    }

    private fun columnContext(textBefore: String): String? {
        val match = Regex("""(?:^|[^\w])db\.(\w+)\.\w*$""").find(textBefore.takeLast(80))
        return match?.groupValues?.get(1)
    }

    private fun afterKeyword(textBefore: String, keyword: String): Boolean {
        val tail = textBefore.takeLast(30)
        return Regex("""\b$keyword\s+\w*$""").containsMatchIn(tail)
    }

    private fun append(suffix: String): InsertHandler<LookupElement> =
        InsertHandler { ctx, _ ->
            EditorModificationUtil.insertStringAtCaret(ctx.editor, suffix)
        }

    private fun moveCaretAfterInsert(): InsertHandler<LookupElement> =
        InsertHandler { _, _ -> }
}
