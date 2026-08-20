package io.blurite.rscm.language.marker

import com.intellij.codeInsight.daemon.RelatedItemLineMarkerInfo
import com.intellij.codeInsight.daemon.RelatedItemLineMarkerProvider
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder
import com.intellij.openapi.util.NotNullLazyValue
import com.intellij.psi.PsiElement
import dev.openrune.language.AlterConstantProvider
import io.blurite.rscm.language.RSCMIcons
import io.blurite.rscm.language.RSCMUtil
import io.blurite.rscm.language.annotator.RSCMAnnotator

/**
 * @author Chris
 * @since 12/5/2020
 */
abstract class RSCMLineMarkerProvider : RelatedItemLineMarkerProvider() {
    fun collectNavigationMarkers(
        value: String,
        element: PsiElement,
        result: MutableCollection<in RelatedItemLineMarkerInfo<*>?>,
    ) {
        if (!value.contains(RSCMAnnotator.RSCM_SEPARATOR_STR)) return
        val prefix = value.substringAfter("\"").substringBefore(RSCMAnnotator.RSCM_SEPARATOR_STR)
        val project = element.project
        if (!RSCMUtil.isValidPrefix(project, prefix)) return

        val possibleProperties = value.substring(prefix.length + RSCMAnnotator.RSCM_SEPARATOR_STR.length)

        // Map-only existence check - an unmapped literal gets no marker without touching PSI.
        if (!RSCMUtil.hasMapping(project, prefix, possibleProperties)) return

        // Source of the mapping decides the icon, again without loading properties.
        val alterProvider = AlterConstantProvider.getInstance(project)
        val icon: javax.swing.Icon
        val tooltip: String

        if (alterProvider.containsKey(prefix, possibleProperties)) {
            if (alterProvider.getTomlSourceFile(prefix, possibleProperties) != null) {
                // TOML file - use file icon, navigate to file
                icon = RSCMIcons.FILE
                tooltip = "Navigate to TOML file"
            } else {
                // .dat file - use view icon, show dialog
                icon = RSCMIcons.MAP
                tooltip = "View Alter constant provider properties (not a file)"
            }
        } else {
            // Regular .rscm file
            icon = RSCMIcons.FILE
            tooltip = "Navigate to RSCM language property"
        }

        // Targets are resolved lazily: the gameval PSI is only built if the user actually clicks the gutter
        // icon, instead of for every mapped literal in every open file.
        val targets =
            NotNullLazyValue.lazy<Collection<PsiElement>> {
                val rscmFile = RSCMUtil.getOrCreateRSCMFile(project, prefix)
                    ?: return@lazy emptyList()
                RSCMUtil.findPropertiesFromProviders(rscmFile, possibleProperties)
            }

        val builder =
            NavigationGutterIconBuilder
                .create(icon)
                .setTargets(targets)
                .setTooltipText(tooltip)
        result.add(builder.createLineMarkerInfo(element))
    }
}
