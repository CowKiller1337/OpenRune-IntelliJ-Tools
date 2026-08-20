package io.blurite.rscm.language

import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.openapi.util.TextRange
import com.intellij.psi.*
import dev.openrune.language.AlterConstantProvider
import dev.openrune.language.AlterConstantResolveResult
import io.blurite.rscm.language.provider.RSCMProviderManager

/**
 * Reference from a `prefix.key` literal to the RSCM property it maps to.
 *
 * The reference only stores the prefix, not the backing file: references are created for every matching
 * literal in every open file, while resolution happens on demand. Holding a prefix means a file full of
 * gamevals costs nothing until something is actually clicked, completed or searched.
 *
 * @author Chris
 * @since 12/4/2020
 */
class RSCMReference(
    private val prefix: String,
    element: PsiElement,
    textRange: TextRange,
) : PsiReferenceBase<PsiElement>(element, textRange),
    PsiPolyVariantReference {
    private val key = getKey()

    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> {
        val project = element.project
        val properties = RSCMProviderManager.getInstance(project).getProperties(prefix, key)
        if (properties.isEmpty()) return ResolveResult.EMPTY_ARRAY

        val alterProvider = AlterConstantProvider.getInstance(project)
        val alterData = alterProvider.getHardcodedDataForPrefix(prefix)
        val results = ArrayList<ResolveResult>(properties.size)

        for (property in properties) {
            // Alter constant properties live in a temp_<prefix>.rscm light file and navigate to the .dat
            // viewer or the backing TOML instead of to themselves.
            val isAlterProperty = alterData != null && property.containingFile?.name.isAlterTempFile()
            if (isAlterProperty) {
                val propertyKey = property.key
                val tomlSourceFile = alterProvider.getTomlSourceFile(prefix, propertyKey)
                val datSourceInfo = alterProvider.getDatSourceFile(prefix, propertyKey)
                results.add(
                    AlterConstantResolveResult(
                        property,
                        prefix,
                        alterData!!,
                        tomlSourceFile,
                        datSourceInfo?.first,
                        datSourceInfo?.second,
                    ),
                )
            } else {
                results.add(PsiElementResolveResult(property))
            }
        }
        return results.toTypedArray()
    }

    override fun resolve(): PsiElement? {
        val resolveResults = multiResolve(false)
        return if (resolveResults.size == 1) resolveResults.first().element else null
    }

    /**
     * Completion variants are built from the raw mappings. A prefix can hold tens of thousands of keys, so
     * turning each one into a PSI element just to show it in the lookup is the single most expensive thing
     * completion used to do here.
     */
    override fun getVariants(): Array<Any?> {
        val project = element.project
        val manager = RSCMProviderManager.getInstance(project)
        val alterProvider = AlterConstantProvider.getInstance(project)
        val keys = manager.getKeys(prefix)
        val variants = ArrayList<LookupElement>(keys.size)

        for (candidate in keys) {
            if (candidate.isEmpty()) continue
            val tomlSource = alterProvider.getTomlSourceFile(prefix, candidate)
            val datSource = if (tomlSource == null) alterProvider.getDatSourceFile(prefix, candidate) else null
            val icon = if (datSource != null) RSCMIcons.MAP else RSCMIcons.FILE
            val typeText = when {
                tomlSource != null -> tomlSource.fileName()
                datSource != null -> datSource.first.fileName()
                else -> "$prefix.${RSCMFileType.INSTANCE.defaultExtension}"
            }

            variants.add(
                LookupElementBuilder
                    .create(candidate)
                    .withIcon(icon)
                    .withTailText(" ${manager.getValue(prefix, candidate)}")
                    .withTypeText(typeText),
            )
        }
        return variants.toTypedArray()
    }

    private fun String?.isAlterTempFile(): Boolean =
        this != null && startsWith("temp_") && endsWith(".${RSCMFileType.INSTANCE.defaultExtension}")

    private fun String.fileName(): String = substringAfterLast('/').substringAfterLast('\\')

    private fun getKey() =
        if (element is PsiFile) {
            (element as PsiFile).name.substring(rangeInElement.startOffset, rangeInElement.endOffset)
        } else {
            element.text.substring(rangeInElement.startOffset, rangeInElement.endOffset)
        }
}
