package io.blurite.rscm.language.provider

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import dev.openrune.language.AlterConstantProvider
import io.blurite.rscm.language.psi.RSCMProperty
import io.blurite.rscm.settings.RSCMProjectSettings

/**
 * Manages multiple RSCM providers and combines their results.
 * Respects enable/disable settings for each provider.
 *
 * Providers are queried directly rather than through a collected list: these methods run per string literal
 * per highlighting pass, so the per-call list allocation was pure garbage.
 *
 * @author Auto-generated
 */
@Service(Service.Level.PROJECT)
class RSCMProviderManager(private val project: Project) {

    private val fileProvider = FileRSCMProvider(project)

    // Resolved lazily so opening a project does not pull in gameval loading before anything asks for it.
    private val alterConstantProvider: AlterConstantProvider
        get() = AlterConstantProvider.getInstance(project)

    private val settings: RSCMProjectSettings
        get() = RSCMProjectSettings.getInstance(project)

    /**
     * Get all properties from all enabled providers that support the given prefix.
     */
    fun getAllProperties(prefix: String): List<RSCMProperty> {
        val effective = settings.getEffectiveSettings()
        val fileProperties =
            if (effective.enableFileProvider) fileProvider.getAllProperties(prefix) else emptyList()
        val alterProperties =
            if (effective.enableAlterConstantProvider) alterConstantProvider.getAllProperties(prefix) else emptyList()
        return merge(fileProperties, alterProperties)
    }

    /**
     * Get properties matching a specific key from all enabled providers that support the given prefix.
     */
    fun getProperties(prefix: String, key: String): List<RSCMProperty> {
        val effective = settings.getEffectiveSettings()
        val fileProperties =
            if (effective.enableFileProvider) fileProvider.getProperties(prefix, key) else emptyList()
        val alterProperties =
            if (effective.enableAlterConstantProvider) alterConstantProvider.getProperties(prefix, key) else emptyList()
        return merge(fileProperties, alterProperties)
    }

    /**
     * Check if any enabled provider supports the given prefix.
     */
    fun supportsPrefix(prefix: String): Boolean {
        val effective = settings.getEffectiveSettings()
        return (effective.enableFileProvider && fileProvider.supportsPrefix(prefix)) ||
            (effective.enableAlterConstantProvider && alterConstantProvider.supportsPrefix(prefix))
    }

    /**
     * Whether any enabled provider maps [key] under [prefix]. Does not build PSI.
     */
    fun containsKey(prefix: String, key: String): Boolean {
        val effective = settings.getEffectiveSettings()
        return (effective.enableFileProvider && fileProvider.containsKey(prefix, key)) ||
            (effective.enableAlterConstantProvider && alterConstantProvider.containsKey(prefix, key))
    }

    /**
     * The value [key] maps to under [prefix], file providers taking precedence. Does not build PSI.
     */
    fun getValue(prefix: String, key: String): String? {
        val effective = settings.getEffectiveSettings()
        if (effective.enableFileProvider) {
            fileProvider.getValue(prefix, key)?.let { return it }
        }
        if (effective.enableAlterConstantProvider) {
            return alterConstantProvider.getValue(prefix, key)
        }
        return null
    }

    /**
     * How many enabled providers map [key] under [prefix]. Used where an ambiguous mapping must be skipped.
     */
    fun resolveCount(prefix: String, key: String): Int {
        val effective = settings.getEffectiveSettings()
        var count = 0
        if (effective.enableFileProvider && fileProvider.containsKey(prefix, key)) count++
        if (effective.enableAlterConstantProvider && alterConstantProvider.containsKey(prefix, key)) count++
        return count
    }

    /**
     * Every key mapped under [prefix] by the enabled providers. Does not build PSI.
     */
    fun getKeys(prefix: String): Collection<String> {
        val effective = settings.getEffectiveSettings()
        val fileKeys = if (effective.enableFileProvider) fileProvider.getKeys(prefix) else emptyList()
        val alterKeys = if (effective.enableAlterConstantProvider) alterConstantProvider.getKeys(prefix) else emptyList()
        return when {
            alterKeys.isEmpty() -> fileKeys
            fileKeys.isEmpty() -> alterKeys
            else -> LinkedHashSet<String>(fileKeys.size + alterKeys.size).apply {
                addAll(fileKeys)
                addAll(alterKeys)
            }
        }
    }

    private fun merge(first: List<RSCMProperty>, second: List<RSCMProperty>): List<RSCMProperty> =
        when {
            second.isEmpty() -> first
            first.isEmpty() -> second
            else -> first + second
        }

    companion object {
        fun getInstance(project: Project): RSCMProviderManager =
            project.getService(RSCMProviderManager::class.java)
    }
}
