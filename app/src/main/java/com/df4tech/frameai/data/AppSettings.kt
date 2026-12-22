package com.df4tech.frameai.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.df4tech.frameai.core.advanced.LearningLogic
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore

private val Context.dataStore by preferencesDataStore(name = "frameai_settings")

data class AppSettingsState(
    val learningCounts: Map<String, Int> = emptyMap(),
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

    val state: Flow<AppSettingsState> = context.dataStore.data.map { p ->
        AppSettingsState(learningCounts = LearningLogic.parse(p[kLearning]))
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

    suspend fun resetLearning() = context.dataStore.edit { it[kLearning] = "" }

    private companion object {
        /** Alias that encrypted cloud API keys before v1.4.0; deleted on migration. */
        const val LEGACY_KEY_ALIAS = "frameai_api_key"
    }
}
