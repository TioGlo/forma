package app.forma.coach.data

import java.security.GeneralSecurityException
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

private val Context.dataStore by preferencesDataStore("forma_settings")

@Serializable
data class DailyInsight(val dayKey: String, val text: String)

/** Non-secret preferences: profile, equipment, chosen AI provider and models, feature toggles. */
class SettingsStore(private val context: Context) {
    private object Keys {
        val profile = stringPreferencesKey("profile")
        val equipment = stringPreferencesKey("equipment")
        val model = stringPreferencesKey("model")
        val provider = stringPreferencesKey("ai_provider")
        val geminiModel = stringPreferencesKey("gemini_model")
        val onboarded = booleanPreferencesKey("onboarded")
        val healthSync = booleanPreferencesKey("health_sync")
        val insight = stringPreferencesKey("insight")
        val sounds = booleanPreferencesKey("sounds")
    }

    private fun <T> pref(read: (Preferences) -> T): Flow<T> =
        context.dataStore.data.map(read).distinctUntilChanged()

    val profile: Flow<Profile> = pref { p ->
        p[Keys.profile]?.let { runCatching { AppJson.decodeFromString<Profile>(it) }.getOrNull() } ?: Profile()
    }

    val equipment: Flow<List<EquipmentItem>> = pref { p ->
        p[Keys.equipment]?.let { runCatching { AppJson.decodeFromString<List<EquipmentItem>>(it) }.getOrNull() }
            ?: emptyList()
    }

    /** The chosen Claude model. */
    val modelId: Flow<String?> = pref { it[Keys.model] }

    /** Which AI provider the app uses: see AiProvider for the ids. Null until one is chosen. */
    val providerId: Flow<String?> = pref { it[Keys.provider] }
    val geminiModelId: Flow<String?> = pref { it[Keys.geminiModel] }
    val onboarded: Flow<Boolean> = pref { it[Keys.onboarded] ?: false }
    val healthSync: Flow<Boolean> = pref { it[Keys.healthSync] ?: true }
    val sounds: Flow<Boolean> = pref { it[Keys.sounds] ?: true }

    val insight: Flow<DailyInsight?> = pref { p ->
        p[Keys.insight]?.let { runCatching { AppJson.decodeFromString<DailyInsight>(it) }.getOrNull() }
    }

    suspend fun setProfile(profile: Profile) = updateProfile { profile }

    suspend fun updateProfile(change: (Profile) -> Profile) {
        context.dataStore.edit { p ->
            val current = p[Keys.profile]?.let { runCatching { AppJson.decodeFromString<Profile>(it) }.getOrNull() }
                ?: Profile()
            val changed = change(current)
            p[Keys.profile] = AppJson.encodeToString(changed)
            // Today's insight may name foods that no longer fit, so it is written again on request.
            if (!changed.eatsLike(current)) p.remove(Keys.insight)
        }
    }

    suspend fun setEquipment(items: List<EquipmentItem>) {
        context.dataStore.edit { it[Keys.equipment] = AppJson.encodeToString(items) }
    }

    suspend fun setModel(id: String) {
        context.dataStore.edit { it[Keys.model] = id }
    }

    suspend fun setProvider(id: String) {
        context.dataStore.edit { it[Keys.provider] = id }
    }

    suspend fun setGeminiModel(id: String) {
        context.dataStore.edit { it[Keys.geminiModel] = id.trim() }
    }

    suspend fun setOnboarded(done: Boolean) {
        context.dataStore.edit { it[Keys.onboarded] = done }
    }

    suspend fun setHealthSync(enabled: Boolean) {
        context.dataStore.edit { it[Keys.healthSync] = enabled }
    }

    suspend fun setSounds(enabled: Boolean) {
        context.dataStore.edit { it[Keys.sounds] = enabled }
    }

    suspend fun setInsight(insight: DailyInsight?) {
        context.dataStore.edit { p ->
            if (insight == null) p.remove(Keys.insight) else p[Keys.insight] = AppJson.encodeToString(insight)
        }
    }
}

/**
 * Holds the user's API keys (one per provider), encrypted with an AES-GCM key that lives in the
 * Android Keystore and never leaves the device's secure hardware. Only ciphertext is written to disk.
 */
class SecureStore(context: Context) {
    private val prefs = context.getSharedPreferences("forma_secure", Context.MODE_PRIVATE)

    val claude = Slot("api_key")
    val gemini = Slot("gemini_api_key")

    /** One stored key. */
    inner class Slot internal constructor(private val name: String) {
        private val _has = MutableStateFlow(prefs.contains(name))
        val has: StateFlow<Boolean> = _has

        @Volatile
        private var cached: String? = null

        fun get(): String? {
            cached?.let { return it }
            val stored = prefs.getString(name, null) ?: return null
            val result = runCatching { decrypt(stored) }
            result.getOrNull()?.let { key ->
                cached = key
                return key
            }
            // The Keystore key no longer matches what was stored (it was reset, or the data came from
            // another device), so the ciphertext can never be read again. Drop it, so the app asks for
            // the key rather than claiming one is saved. Other failures may pass and are left alone.
            val failure = result.exceptionOrNull()
            if (failure is GeneralSecurityException || failure is IllegalArgumentException) {
                forget()
                resetKey()
            }
            return null
        }

        /** Stores [key], or removes it when blank. Returns false if this device refused to encrypt it. */
        fun set(key: String?): Boolean {
            val trimmed = key?.trim().orEmpty()
            if (trimmed.isEmpty()) {
                forget()
                return true
            }
            // A Keystore entry that has gone bad is replaced once before giving up.
            val payload = runCatching { encrypt(trimmed) }
                .recoverCatching {
                    resetKey()
                    encrypt(trimmed)
                }
                .getOrNull() ?: return false
            prefs.edit().putString(name, payload).apply()
            cached = trimmed
            _has.value = true
            return true
        }

        /** The key with its middle hidden, for display. */
        fun masked(): String? = get()?.let { k ->
            if (k.length <= 12) "••••" else k.take(7) + "…" + k.takeLast(4)
        }

        private fun forget() {
            prefs.edit().remove(name).apply()
            cached = null
            _has.value = false
        }
    }

    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        require(bytes.size > IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }

    private fun resetKey() {
        runCatching { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS) }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "forma_api_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
