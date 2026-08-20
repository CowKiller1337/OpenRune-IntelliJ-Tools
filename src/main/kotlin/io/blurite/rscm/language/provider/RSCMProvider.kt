package io.blurite.rscm.language.provider

import io.blurite.rscm.language.psi.RSCMProperty

/**
 * Provider interface for RSCM properties.
 * Allows different sources (files, maps, etc.) to provide properties.
 *
 * Implementations expose two tiers:
 * - the PSI methods, for navigation, find usages and completion lookup elements;
 * - the data methods ([containsKey], [getValue], [getKeys]), for callers that only need to know whether a
 *   mapping exists or what it maps to. Highlighting, folding and annotation run on every keystroke, so they
 *   use the data tier and never force a provider to build PSI.
 *
 * @author Auto-generated
 */
interface RSCMProvider {
    /**
     * Get all properties for a given prefix (e.g., "item", "object").
     */
    fun getAllProperties(prefix: String): List<RSCMProperty>

    /**
     * Get properties matching a specific key for a given prefix.
     */
    fun getProperties(prefix: String, key: String): List<RSCMProperty>

    /**
     * Check if this provider supports the given prefix.
     */
    fun supportsPrefix(prefix: String): Boolean

    /**
     * Check whether this provider maps [key] under [prefix], without building PSI.
     */
    fun containsKey(prefix: String, key: String): Boolean

    /**
     * The value [key] maps to under [prefix], or null if unmapped. Does not build PSI.
     */
    fun getValue(prefix: String, key: String): String?

    /**
     * Every key this provider maps under [prefix].
     */
    fun getKeys(prefix: String): Collection<String>
}
