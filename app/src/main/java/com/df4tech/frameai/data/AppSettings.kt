package com.df4tech.frameai.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.df4tech.frameai.core.advanced.AppMode
import com.df4tech.frameai.core.advanced.CustomPreset
import com.df4tech.frameai.core.advanced.LearningLogic
import com.df4tech.frameai.core.online.OnlineProtocol
import com.df4tech.frameai.core.online.ProviderConfig
import com.df4tech.frameai.core.online.QuotaState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val Context.dataStore by preferencesDataStore(name = "frameai_settings")

/**
 * AES-256-GCM secret encryption. On device the key lives in AndroidKeyStore
 * (never leaves it); the pure encrypt/decrypt core is JVM-testable with an
 * explicit key. Stored form: base64(iv):base64(ciphertext).
 */
object SecretCrypto {
    fun encryptWithKey(key: SecretKey, plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return b64(cipher.iv) + ":" + b64(ct)
    }
    fun decryptWithKey(key: SecretKey, stored: String): String? {
        return try {
            val parts = stored.split(":")
            if (parts.size != 2) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, unb64(parts[0])))
            String(cipher.doFinal(unb64(parts[1])), Charsets.UTF_8)
        } catch (_: Throwable) { null }
    }
    fun testKey(): SecretKey = SecretKeySpec(ByteArray(32) { (it * 7 + 1).toByte() }, "AES")
    private fun b64(b: ByteArray): String =
        try { Base64.encodeToString(b, Base64.NO_WRAP) }
        catch (_: Throwable) { java.util.Base64.getEncoder().encodeToString(b) }
    private fun unb64(s: String): ByteArray =
        try { Base64.decode(s, Base64.NO_WRAP) }
        catch (_: Throwable) { java.util.Base64.getDecoder().decode(s) }
}

object SecretStore {
    private const val ALIAS = "frameai_api_key"
    private fun keyStoreKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: run {
                val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                val spec = KeyGenParameterSpec.Builder(
                    ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                if (Build.VERSION.SDK_INT >= 28) spec.setIsStrongBoxBacked(false)
                gen.init(spec.build())
                gen.generateKey()
            }
        } catch (_: Throwable) { null }
    }
    fun encrypt(plain: String): String? {
        if (plain.isBlank()) return ""
        val key = keyStoreKey() ?: return null
        return try { SecretCrypto.encryptWithKey(key, plain) } catch (_: Throwable) { null }
    }
    fun decrypt(stored: String?): String {
        if (stored.isNullOrBlank()) return ""
        val key = keyStoreKey() ?: return ""
        return SecretCrypto.decryptWithKey(key, stored) ?: ""
    }
}

data class AppSettingsState(
    val mode: AppMode = AppMode.OFFLINE,
    val provider: ProviderConfig = ProviderConfig(),
    val hasApiKey: Boolean = false,
    val presetPackUrl: String = "",
    val presetPackVersion: Int = 0,
    val customPresets: List<CustomPreset> = emptyList(),
    val learningCounts: Map<String, Int> = emptyMap(),
    val cfAccountId: String = "",
    val hasCfToken: Boolean = false,
    val quota: QuotaState = QuotaState(),
    val advancedProviderEnabled: Boolean = false,
)

/** Persistent settings: mode toggle, provider config, learning, preset pack. */
class AppSettings(private val context: Context) {
    private val kMode = stringPreferencesKey("mode")
    private val kEndpoint = stringPreferencesKey("endpoint")
    private val kModel = stringPreferencesKey("model")
    private val kPresetId = stringPreferencesKey("preset_id")
    private val kApiKeyEnc = stringPreferencesKey("api_key_enc")
    private val kPackUrl = stringPreferencesKey("pack_url")
    private val kPackJson = stringPreferencesKey("pack_json")
    private val kPackVersion = intPreferencesKey("pack_version")
    private val kLearning = stringPreferencesKey("learning")
    private val kCfAccount = stringPreferencesKey("cf_account_id")
    private val kCfTokenEnc = stringPreferencesKey("cf_token_enc")
    private val kQuota = stringPreferencesKey("cf_quota")
    private val kAdvanced = androidx.datastore.preferences.core.booleanPreferencesKey("advanced_provider")

    val state: Flow<AppSettingsState> = context.dataStore.data.map { p ->
        val packJson = p[kPackJson]
        AppSettingsState(
            mode = if (p[kMode] == AppMode.ONLINE.name) AppMode.ONLINE else AppMode.OFFLINE,
            provider = ProviderConfig(p[kEndpoint] ?: "", p[kModel] ?: "", p[kPresetId] ?: "generic"),
            hasApiKey = !p[kApiKeyEnc].isNullOrBlank(),
            presetPackUrl = p[kPackUrl] ?: "",
            presetPackVersion = p[kPackVersion] ?: 0,
            customPresets = packJson?.let { OnlineProtocol.parsePresetPack(it)?.presets } ?: emptyList(),
            learningCounts = LearningLogic.parse(p[kLearning]),
            cfAccountId = p[kCfAccount] ?: "",
            hasCfToken = !p[kCfTokenEnc].isNullOrBlank(),
            quota = QuotaState.parse(p[kQuota]),
            advancedProviderEnabled = p[kAdvanced] ?: false,
        )
    }

    suspend fun current(): AppSettingsState = state.first()

    suspend fun setMode(mode: AppMode) =
        context.dataStore.edit { it[kMode] = mode.name }

    /** [apiKey] null = keep existing; "" = clear. Returns false if encryption failed. */
    suspend fun saveProvider(cfg: ProviderConfig, apiKey: String?, packUrl: String): Boolean {
        var ok = true
        val enc = when {
            apiKey == null -> null
            apiKey.isBlank() -> ""
            else -> SecretStore.encrypt(apiKey).also { if (it == null) ok = false }
        }
        context.dataStore.edit { p ->
            p[kEndpoint] = cfg.endpoint.trim()
            p[kModel] = cfg.model.trim()
            p[kPresetId] = cfg.presetId
            p[kPackUrl] = packUrl.trim()
            if (enc != null) p[kApiKeyEnc] = enc
        }
        return ok
    }

    /** Cloudflare free-tier credentials; token encrypted like the generic key. */
    suspend fun saveCloudflare(accountId: String, token: String?): Boolean {
        var ok = true
        val enc = when {
            token == null -> null
            token.isBlank() -> ""
            else -> SecretStore.encrypt(token).also { if (it == null) ok = false }
        }
        context.dataStore.edit { p ->
            p[kCfAccount] = accountId.trim()
            if (enc != null) p[kCfTokenEnc] = enc
        }
        return ok
    }
    suspend fun cfToken(): String =
        SecretStore.decrypt(context.dataStore.data.first()[kCfTokenEnc])
    suspend fun recordQuota(neurons: Double) {
        val cur = QuotaState.parse(context.dataStore.data.first()[kQuota])
        val next = cur.record(QuotaState.todayUtc(), neurons)
        context.dataStore.edit { it[kQuota] = next.serialize() }
    }
    suspend fun setAdvancedProvider(enabled: Boolean) =
        context.dataStore.edit { it[kAdvanced] = enabled }

    suspend fun apiKey(): String =
        SecretStore.decrypt(context.dataStore.data.first()[kApiKeyEnc])

    suspend fun savePresetPack(pack: OnlineProtocol.PresetPack) =
        context.dataStore.edit {
            it[kPackJson] = OnlineProtocol.presetPackToJson(pack)
            it[kPackVersion] = pack.version
        }

    suspend fun recordLearning(key: String) {
        val cur = LearningLogic.parse(context.dataStore.data.first()[kLearning])
        context.dataStore.edit { it[kLearning] = LearningLogic.serialize(LearningLogic.record(cur, key)) }
    }

    suspend fun resetLearning() = context.dataStore.edit { it[kLearning] = "" }
}
