package io.blurite.rscm.language

import com.intellij.openapi.util.TextRange
import com.intellij.openapi.util.io.FileUtilRt
import com.intellij.patterns.PlatformPatterns
import com.intellij.psi.*
import com.intellij.util.ProcessingContext
import io.blurite.rscm.language.annotator.RSCMAnnotator
import io.blurite.rscm.language.psi.RSCMFile
import io.blurite.rscm.language.psi.impl.RSCMPropertyImpl
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.toml.lang.psi.TomlKeySegment
import org.toml.lang.psi.TomlLiteral

/**
 * @author Chris
 * @since 12/4/2020
 */
@Suppress("NAME_SHADOWING")
class RSCMReferenceContributor : PsiReferenceContributor() {
    override fun registerReferenceProviders(registrar: PsiReferenceRegistrar) {
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(PsiLiteralExpression::class.java),
            object : PsiReferenceProvider() {
                override fun getReferencesByElement(
                    element: PsiElement,
                    ctx: ProcessingContext,
                ): Array<PsiReference> {
                    val element = element as? PsiLiteralExpression ?: return PsiReference.EMPTY_ARRAY
                    val value = element.value as? String? ?: return PsiReference.EMPTY_ARRAY
                    return createReference(value, element)
                }
            },
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(KtStringTemplateExpression::class.java),
            object : PsiReferenceProvider() {
                override fun getReferencesByElement(
                    element: PsiElement,
                    ctx: ProcessingContext,
                ): Array<PsiReference> {
                    val element = element as? KtStringTemplateExpression ?: return PsiReference.EMPTY_ARRAY
                    val value = element.text?.replace("\"", "") ?: return PsiReference.EMPTY_ARRAY
                    return createReference(value, element)
                }
            },
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(TomlLiteral::class.java),
            object : PsiReferenceProvider() {
                override fun getReferencesByElement(
                    element: PsiElement,
                    ctx: ProcessingContext,
                ): Array<PsiReference> {
                    val element = element as? TomlLiteral ?: return PsiReference.EMPTY_ARRAY
                    val value = element.text?.replace("\"", "") ?: return PsiReference.EMPTY_ARRAY
                    return createReference(value, element)
                }
            },
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(TomlKeySegment::class.java),
            object : PsiReferenceProvider() {
                override fun getReferencesByElement(
                    element: PsiElement,
                    ctx: ProcessingContext,
                ): Array<PsiReference> {
                    val element = element as? TomlKeySegment ?: return PsiReference.EMPTY_ARRAY
                    val value = element.text?.replace("\"", "") ?: return PsiReference.EMPTY_ARRAY
                    return createReference(value, element)
                }
            },
        )
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(RSCMPropertyImpl::class.java),
            object : PsiReferenceProvider() {
                override fun getReferencesByElement(
                    element: PsiElement,
                    ctx: ProcessingContext,
                ): Array<PsiReference> {
                    val project = element.project
                    val value = element.text?.replace("\"", "") ?: return PsiReference.EMPTY_ARRAY
                    val psiFile = element.containingFile
                    val vFile = psiFile.virtualFile ?: psiFile.originalFile.virtualFile
                    val fileNameWithoutExtension =
                        vFile?.nameWithoutExtension ?: FileUtilRt.getNameWithoutExtension(psiFile.name)
                    if (RSCMUtil.isReferentialMapping(project, fileNameWithoutExtension)) {
                        val mappingReference = RSCMUtil.getMappingReference(project, fileNameWithoutExtension)
                        return createReferenceInferredPrefix(mappingReference, value.substringBefore(":"), element)
                    }
                    return createReference(value, element)
                }
            },
        )
    }

    fun createReference(
        value: String,
        element: PsiElement,
    ): Array<PsiReference> {
        val project = element.project
        
        // Check if this is a direct file reference (e.g., "items.dat", "gamevals.toml", "items.rscm")
        if (value.endsWith(".rscm") || value.endsWith(".dat") || value.endsWith(".toml")) {
            // Validate that value looks like a valid filename (not an error message)
            if (value.isNotEmpty() && 
                value.length <= 255 && 
                !value.contains(":") && 
                !value.contains("\n") && 
                !value.contains("\r") &&
                !value.contains("Expected") &&
                !value.contains("/") &&
                !value.contains("\\")) {
                val filePath = RSCMUtil.findFileInMappingsDirectories(project, value)
                if (filePath != null) {
                    val textRange = TextRange(0, value.length)
                    return arrayOf(RSCMFileReference(filePath, element, textRange))
                }
            }
            // If file not found or invalid, fall through to property reference logic
        }
        
        // Original property reference logic
        val prefix = value.substringBefore(RSCMAnnotator.RSCM_SEPARATOR_STR)
        if (!RSCMUtil.isValidPrefix(project, prefix)) return PsiReference.EMPTY_ARRAY
        
        // Get or create RSCM file (handles both file-based and map-only prefixes)
        val rscmFile = RSCMUtil.getOrCreateRSCMFile(project, prefix) ?: return PsiReference.EMPTY_ARRAY
        
        if (prefix.length >= value.length) return PsiReference.EMPTY_ARRAY
        val property = TextRange(prefix.length + RSCMAnnotator.RSCM_SEPARATOR_STR.length + 1, value.length + 1)

        var references: Array<PsiReference> = arrayOf(RSCMReference(rscmFile, element, property))
        if (RSCMUtil.isReferentialMapping(project, prefix)) {
            val mappingReference = RSCMUtil.getMappingReference(project, prefix)
            val startOffset = "$prefix.".length + 1
            val interfaceKeyRef = value.substringAfter(RSCMAnnotator.RSCM_SEPARATOR_STR).substringBefore(":")
            val textRange = TextRange(startOffset, startOffset + interfaceKeyRef.length)
            references +=
                createReferenceInferredPrefix(
                    mappingReference,
                    interfaceKeyRef,
                    element,
                    textRange,
                )
        }
        return references
    }

    fun createReferenceInferredPrefix(
        prefix: String,
        value: String,
        element: PsiElement,
        textRange: TextRange = TextRange(0, value.length),
    ): Array<PsiReference> {
        val project = element.project
        if (!RSCMUtil.isValidPrefix(project, prefix)) return PsiReference.EMPTY_ARRAY
        val rscmFile = RSCMUtil.getOrCreateRSCMFile(project, prefix) ?: return PsiReference.EMPTY_ARRAY
        if (value.isEmpty()) return PsiReference.EMPTY_ARRAY
        return arrayOf(RSCMReference(rscmFile, element, textRange))
    }
}
