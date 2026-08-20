package io.blurite.rscm.settings

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.project.Project
import io.blurite.rscm.language.RSCMFileIndex
import io.blurite.rscm.language.util.toMap
import java.io.File

@Service(Service.Level.PROJECT)
@State(
    name = "RSCMProjectSettings",
    storages = [Storage("rscmProjectSettings.xml")],
)
class RSCMProjectSettings(
    private val project: Project,
) : PersistentStateComponent<RSCMProjectSettingsState> {
    private var state = RSCMProjectSettingsState()

    @Volatile
    private var cachedEffectiveSettings: EffectiveSettings? = null

    @Volatile
    private var cachedSettingsFileStamp: Long = -1L

    @Volatile
    private var cachedSettingsFilePath: String? = null

    @Volatile
    private var cachedStampCheckedAt: Long = 0L

    @Volatile
    private var cachedReferentialSource: String? = null

    @Volatile
    private var cachedReferentialMap: Map<String, String> = emptyMap()

    override fun getState(): RSCMProjectSettingsState = state

    override fun loadState(state: RSCMProjectSettingsState) {
        // Migrate old mappingsPath to mappingsPaths if needed
        if (state.mappingsPaths.isEmpty() && state.mappingsPath.isNotEmpty()) {
            state.mappingsPaths.add(state.mappingsPath)
            state.mappingsPath = "" // Clear after migration
        }
        this.state = state
        invalidateCaches()
    }

    var mappingsPaths: MutableList<String>
        get() = state.mappingsPaths
        set(value) {
            state.mappingsPaths = value
            invalidateCaches()
        }

    // Backward compatibility: get first path or empty string
    @Deprecated("Use mappingsPaths instead")
    var mappingsPath: String
        get() = state.mappingsPaths.firstOrNull() ?: ""
        set(value) {
            if (value.isNotEmpty()) {
                if (state.mappingsPaths.isEmpty()) {
                    state.mappingsPaths.add(value)
                } else {
                    state.mappingsPaths[0] = value
                }
                invalidateCaches()
            }
        }

    var referentialMappings: String
        get() = state.referentialMappings
        set(value) {
            state.referentialMappings = value
            invalidateCaches()
        }

    var enableFileProvider: Boolean
        get() = state.enableFileProvider
        set(value) {
            state.enableFileProvider = value
            invalidateCaches()
        }

    var enableAlterConstantProvider: Boolean
        get() = state.enableAlterConstantProvider
        set(value) {
            state.enableAlterConstantProvider = value
            invalidateCaches()
        }

    var settingsFilePath: String
        get() = state.settingsFilePath
        set(value) {
            state.settingsFilePath = value
            invalidateCaches()
        }

    /**
     * Get effective settings, either from settings file or from IntelliJ settings.
     */
    fun getEffectiveSettings(): EffectiveSettings {
        val settingsFile = settingsFilePath
        if (settingsFile.isNotEmpty()) {
            val cached = cachedEffectiveSettings
            val cacheMatchesFile =
                cached != null && cached.isFromSettingsFile && cachedSettingsFilePath == settingsFile

            // This runs per literal per highlighting pass. Re-stat'ing the settings file every time is
            // thousands of syscalls a keystroke, so a fresh stamp check is only worth doing periodically.
            val now = System.currentTimeMillis()
            if (cacheMatchesFile && now - cachedStampCheckedAt < STAMP_CHECK_INTERVAL_MS) {
                return cached!!
            }

            val file = File(settingsFile)
            val stamp = if (file.isFile) file.lastModified() else -1L
            cachedStampCheckedAt = now
            if (cacheMatchesFile && cachedSettingsFileStamp == stamp) {
                return cached!!
            }

            val parsed = RSCMSettingsFileParser.parseSettingsFile(settingsFile)
            if (parsed != null) {
                val effective = EffectiveSettings(
                    mappingsPaths = parsed.mappingsDirectories.toMutableList(),
                    enableFileProvider = parsed.enableFileProvider,
                    enableAlterConstantProvider = parsed.enableAlterConstantProvider,
                    referentialMappings = parsed.referentialMappings,
                    isFromSettingsFile = true,
                )
                cachedEffectiveSettings = effective
                cachedSettingsFilePath = settingsFile
                cachedSettingsFileStamp = stamp
                return effective
            }
        }

        val cached = cachedEffectiveSettings
        if (cached != null && !cached.isFromSettingsFile) {
            return cached
        }

        val effective = EffectiveSettings(
            mappingsPaths = state.mappingsPaths,
            enableFileProvider = state.enableFileProvider,
            enableAlterConstantProvider = state.enableAlterConstantProvider,
            referentialMappings = state.referentialMappings,
            isFromSettingsFile = false,
        )
        cachedEffectiveSettings = effective
        cachedSettingsFilePath = null
        cachedSettingsFileStamp = -1L
        return effective
    }

    /**
     * Referential mappings parsed into a lookup map, re-parsed only when the raw setting changes.
     */
    fun referentialMappingsMap(): Map<String, String> {
        val raw = state.referentialMappings
        if (cachedReferentialSource == raw) return cachedReferentialMap
        val parsed = raw.toMap()
        cachedReferentialMap = parsed
        cachedReferentialSource = raw
        return parsed
    }

    private fun invalidateCaches() {
        cachedEffectiveSettings = null
        cachedSettingsFilePath = null
        cachedSettingsFileStamp = -1L
        cachedStampCheckedAt = 0L
        cachedReferentialSource = null
        cachedReferentialMap = emptyMap()
        if (!project.isDisposed) {
            project.getServiceIfCreated(RSCMFileIndex::class.java)?.invalidate()
        }
    }
    
    data class EffectiveSettings(
        val mappingsPaths: MutableList<String>,
        val enableFileProvider: Boolean,
        val enableAlterConstantProvider: Boolean,
        val referentialMappings: String,
        val isFromSettingsFile: Boolean
    )

    companion object {
        private const val STAMP_CHECK_INTERVAL_MS = 500L

        fun getInstance(project: Project): RSCMProjectSettings = project.getService(RSCMProjectSettings::class.java)
    }
}
