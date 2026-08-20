package dev.openrune.runepack

import com.intellij.lang.documentation.AbstractDocumentationProvider
import com.intellij.lang.documentation.DocumentationMarkup
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import io.blurite.rscm.language.psi.RSCMProperty

class RunePackDocumentationProvider : AbstractDocumentationProvider() {
    override fun generateHoverDoc(element: PsiElement, originalElement: PsiElement?): String? =
        generateDoc(element, originalElement)

    override fun getQuickNavigateInfo(element: PsiElement?, originalElement: PsiElement?): String? =
        when (element) {
            is RunePackBuiltinSymbol -> element.name
            is RunePackPhaseSymbol -> element.name
            is RSCMProperty -> {
                val key = element.key ?: return null
                val value = element.value ?: return key
                "$key = $value"
            }
            else -> null
        }

    override fun generateDoc(element: PsiElement?, originalElement: PsiElement?): String? {
        docFor(element)?.let { return it }
        return originalElement?.let { docFromContext(it) }
    }

    override fun getCustomDocumentationElement(
        editor: Editor,
        file: PsiFile,
        contextElement: PsiElement?,
        targetOffset: Int,
    ): PsiElement? {
        var el = contextElement
        while (el != null && el !is PsiFile) {
            resolveDocTarget(el)?.let { return it }
            for (ref in el.references) {
                when (val r = ref.resolve()) {
                    is RunePackBuiltinSymbol, is RunePackPhaseSymbol, is RSCMProperty -> return r
                }
            }
            el = el.parent
        }
        return null
    }

    override fun getDocumentationElementForLookupItem(
        psiManager: PsiManager,
        `object`: Any?,
        element: PsiElement?,
    ): PsiElement? {
        when (`object`) {
            is RunePackBuiltinSymbol, is RunePackPhaseSymbol, is RSCMProperty -> return `object` as PsiElement
            is String -> {
                val project = psiManager.project
                val service = RunePackBuiltinService.getInstance(project)
                when {
                    `object` in RunePackBuiltinService.PHASES -> return service.getPhase(`object`)
                    `object` in RunePackBuiltinService.BUILTINS -> return service.get(`object`)
                    `object` == "addiop" -> return service.get("oc.addiop")
                    `object`.startsWith("oc.") && `object` in RunePackBuiltinService.BUILTINS ->
                        return service.get(`object`)
                }
            }
        }
        return null
    }

    private fun docFor(element: PsiElement?): String? =
        when (element) {
            is RunePackBuiltinSymbol -> element.documentation()
            is RunePackPhaseSymbol -> element.documentation()
            is RSCMProperty -> renderProperty(element)
            else -> null
        }

    private fun docFromContext(element: PsiElement): String? {
        resolveDocTarget(element)?.let { return docFor(it) }
        for (ref in element.references) {
            docFor(ref.resolve())?.let { return it }
        }
        // Bare keyword / member without a working reference yet
        val text = element.text
        val project = element.project
        val service = RunePackBuiltinService.getInstance(project)
        when {
            text in RunePackBuiltinService.PHASES -> return service.getPhase(text).documentation()
            text == "addiop" -> return service.get("oc.addiop").documentation()
            text in RunePackBuiltinService.BUILTINS -> return service.get(text).documentation()
            element.parent?.node?.elementType == RunePackTypes.PATH -> {
                val path = element.parent!!.text
                if (path in RunePackBuiltinService.BUILTINS) {
                    return service.get(path).documentation()
                }
            }
        }
        return null
    }

    private fun resolveDocTarget(element: PsiElement): PsiElement? {
        val text = element.text
        val service = RunePackBuiltinService.getInstance(element.project)
        if (text in RunePackBuiltinService.PHASES) return service.getPhase(text)
        if (text == "addiop") return service.get("oc.addiop")
        if (text in RunePackBuiltinService.BUILTINS) return service.get(text)
        if (element.node?.elementType == RunePackTypes.PATH && text in RunePackBuiltinService.BUILTINS) {
            return service.get(text)
        }
        return null
    }

    private fun renderProperty(property: RSCMProperty): String {
        val key = property.key ?: return "gameval"
        val value = property.value ?: ""
        val sb = StringBuilder()
        sb.append(DocumentationMarkup.DEFINITION_START)
        sb.append(key)
        sb.append(DocumentationMarkup.DEFINITION_END)
        sb.append(DocumentationMarkup.CONTENT_START)
        sb.append("<p>Gameval <code>$key</code> = <code>$value</code></p>")
        sb.append("<p>Ctrl+Click opens the DAT / TOML viewer at this entry.</p>")
        sb.append(DocumentationMarkup.CONTENT_END)
        return sb.toString()
    }
}
