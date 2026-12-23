package com.df4tech.frameai.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.df4tech.frameai.core.advanced.LearningLogic
import com.df4tech.frameai.core.perf.PerfMode
import com.df4tech.frameai.core.perf.PerformanceLogic
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore

private val Context.dataStore by preferencesDataStore(name = "frameai_settings")

data class AppSettingsState(
    val learningCounts: Map<String, Int> = emptyMap(),
    /** v1.5.6 mode Adaptif cahaya-rendah otomatis (default aktif). */
    val adaptiveLowLight: Boolean = true,
    /** v1.5.8 horizon assist + water level (default aktif). */
    val horizonAssist: Boolean = true,
    /** v1.5.8 stabilisasi goyangan pratinjau (default aktif). */
    val previewStabilize: Boolean = true,
    /** v1.5.10 profil performa: Otomatis/Ringan/Standar. */
    val perfMode: PerfMode = PerfMode.OTOMATIS,
)

/**
 * Persistent settings (v1.4.0: 100% on-device). The only stored state is
 * the style-learning counts. Network is used solely to download models;
 * photos never leave the device, so there are no accounts, keys, or
 * endpoints to configure anymore.
 */
class AppSettings(private val context: Context) {
    private val kLearning = stringPreferencesKey("learning")
    private val kLegacyCleaned = booleanPreferencesKey("legacy_cleaned_v140")
    private val kAdaptive = booleanPreferencesKey("adaptive_low_light")
    private val kHorizon = booleanPreferencesKey("horizon_assist")
    private val kStabilize = booleanPreferencesKey("preview_stabilize")
    private val kPerfMode = stringPreferencesKey("perf_mode")

    val state: Flow<AppSettingsState> = context.dataStore.data.map { p ->
        AppSettingsState(
            learningCounts = LearningLogic.parse(p[kLearning]),
            adaptiveLowLight = p[kAdaptive] ?: true,
            horizonAssist = p[kHorizon] ?: true,
            previewStabilize = p[kStabilize] ?: true,
            perfMode = PerformanceLogic.parseMode(p[kPerfMode]))
    }

    suspend fun current(): AppSettingsState = state.first()

    /**
     * One-time v1.4.0 migration: delete every setting left behind by the
     * removed cloud features (mode, endpoint, model name, preset pack,
     * encrypted keys, usage counters) and the AndroidKeyStore alias that
     * encrypted them. Runs once, guarded by [kLegacyCleaned]; every step
     * is try/catch so a migration failure can never block startup.
     */
    suspend fun migrateLegacy() {
        try {
            val prefs = context.dataStore.data.first()
            if (prefs[kLegacyCleaned] == true) return
            // Key equality in DataStore Preferences is by name, so removing
            // by name clears the entry whatever type it was stored as; both
            // spellings are listed anyway for the int/boolean ones.
            val legacyNames = listOf(
                "mode", "endpoint", "model", "preset_id", "api_key_enc",
                "pack_url", "pack_json", "pack_version", "cf_account_id",
                "cf_token_enc", "cf_quota", "advanced_provider",
            )
            context.dataStore.edit { p ->
                for (name in legacyNames) {
                    p.remove(stringPreferencesKey(name))
                    p.remove(intPreferencesKey(name))
                    p.remove(booleanPreferencesKey(name))
                }
                p[kLegacyCleaned] = true
            }
        } catch (_: Throwable) { /* retry next launch; never crash */ }
        try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(LEGACY_KEY_ALIAS)) ks.deleteEntry(LEGACY_KEY_ALIAS)
        } catch (_: Throwable) { /* alias may not exist */ }
    }

    suspend fun recordLearning(key: String) {
        val cur = LearningLogic.parse(context.dataStore.data.first()[kLearning])
        context.dataStore.edit { it[kLearning] = LearningLogic.serialize(LearningLogic.record(cur, key)) }
    }

    suspend fun setAdaptiveLowLight(on: Boolean) =
        context.dataStore.edit { it[kAdaptive] = on }

    suspend fun setHorizonAssist(on: Boolean) =
        context.dataStore.edit { it[kHorizon] = on }

    suspend fun setPreviewStabilize(on: Boolean) =
        context.dataStore.edit { it[kStabilize] = on }

    suspend fun setPerfMode(mode: PerfMode) =
        context.dataStore.edit { it[kPerfMode] = mode.name }

    suspend fun resetLearning() = context.dataStore.edit { it[kLearning] = "" }

    private companion object {
        /** Alias that encrypted cloud API keys before v1.4.0; deleted on migration. */
        const val LEGACY_KEY_ALIAS = "frameai_api_key"
    }
}
