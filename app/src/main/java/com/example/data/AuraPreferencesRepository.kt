package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Context.auraDataStore: DataStore<Preferences> by preferencesDataStore(name = "meo_aura_prefs")

class AuraPreferencesRepository private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private object Keys {
        val WAKE_NAME = stringPreferencesKey("wake_name")
        val CHARACTER_ID = intPreferencesKey("character_id")
        val VOICE_PROFILE = stringPreferencesKey("voice_profile")
        val VOICE_REPLY_ENABLED = booleanPreferencesKey("voice_reply_enabled")
        val BRAIN_LANGUAGE = stringPreferencesKey("brain_language")
        val CONTROLLED_APPS_JSON = stringPreferencesKey("controlled_apps_json")
        val VOICEPRINT_CSV = stringPreferencesKey("voiceprint_csv")
        val VOICEPRINT_THRESHOLD = floatPreferencesKey("voiceprint_threshold")
        val REQUIRE_OWNER_VOICE = booleanPreferencesKey("require_owner_voice")
        val REQUIRE_PHONE_PASSWORD = booleanPreferencesKey("require_phone_password")
        val OWNER_IDENTITY_VERIFIED = booleanPreferencesKey("owner_identity_verified")
        val APP_PIN_HASH = stringPreferencesKey("app_pin_hash")
        val OVERLAY_WHILE_SLEEPING = booleanPreferencesKey("overlay_while_sleeping")
        val OVERLAY_OPACITY = floatPreferencesKey("overlay_opacity")
        val OVERLAY_CLICK_THROUGH = booleanPreferencesKey("overlay_click_through")
        val PREFER_OFFLINE_SPEECH = booleanPreferencesKey("prefer_offline_speech")
        val AUTO_START_SERVICE = booleanPreferencesKey("auto_start_service")
    }

    val configFlow: StateFlow<AuraConfig> = appContext.auraDataStore.data
        .map { prefs ->
            AuraConfig(
                wakeName = prefs[Keys.WAKE_NAME]?.ifBlank { "meo" } ?: "meo",
                selectedCharacter = AuraCharacter.fromId(prefs[Keys.CHARACTER_ID] ?: 2),
                voiceProfile = VoiceProfile.fromId(prefs[Keys.VOICE_PROFILE]),
                voiceReplyEnabled = prefs[Keys.VOICE_REPLY_ENABLED] ?: true,
                brainLanguage = BrainLanguage.fromCode(prefs[Keys.BRAIN_LANGUAGE]),
                controlledApps = parseAppsJson(prefs[Keys.CONTROLLED_APPS_JSON]),
                voiceprint = parseVoiceprint(prefs[Keys.VOICEPRINT_CSV]),
                voiceprintThreshold = prefs[Keys.VOICEPRINT_THRESHOLD] ?: 0.72f,
                requireOwnerVoice = prefs[Keys.REQUIRE_OWNER_VOICE] ?: true,
                requirePhonePasswordForSecurity = prefs[Keys.REQUIRE_PHONE_PASSWORD] ?: true,
                isOwnerIdentityVerified = prefs[Keys.OWNER_IDENTITY_VERIFIED] ?: false,
                appPinHash = prefs[Keys.APP_PIN_HASH],
                showOverlayWhileSleeping = prefs[Keys.OVERLAY_WHILE_SLEEPING] ?: true,
                overlayOpacity = prefs[Keys.OVERLAY_OPACITY] ?: 0.80f,
                overlayClickThrough = prefs[Keys.OVERLAY_CLICK_THROUGH] ?: false,
                preferOfflineSpeechPack = prefs[Keys.PREFER_OFFLINE_SPEECH] ?: false,
                autoStartService = prefs[Keys.AUTO_START_SERVICE] ?: false
            )
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = AuraConfig()
        )

    suspend fun setWakeName(name: String) = withContext(Dispatchers.IO) {
        val clean = name.trim().lowercase().ifEmpty { "meo" }
        appContext.auraDataStore.edit { it[Keys.WAKE_NAME] = clean }
    }

    suspend fun setCharacter(character: AuraCharacter) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.CHARACTER_ID] = character.id }
    }

    suspend fun setVoiceProfile(profile: VoiceProfile) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.VOICE_PROFILE] = profile.id }
    }

    suspend fun setVoiceReplyEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.VOICE_REPLY_ENABLED] = enabled }
    }

    suspend fun setBrainLanguage(language: BrainLanguage) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.BRAIN_LANGUAGE] = language.code }
    }

    suspend fun setControlledApps(apps: List<ControlledAppInfo>) = withContext(Dispatchers.IO) {
        val serialized = serializeAppsJson(apps)
        appContext.auraDataStore.edit { it[Keys.CONTROLLED_APPS_JSON] = serialized }
    }

    suspend fun upsertControlledApp(app: ControlledAppInfo) = withContext(Dispatchers.IO) {
        val current = configFlow.value.controlledApps.toMutableList()
        val idx = current.indexOfFirst { it.packageName == app.packageName }
        if (idx >= 0) current[idx] = app else current.add(0, app)
        setControlledApps(current)
    }

    suspend fun removeControlledApp(packageName: String) = withContext(Dispatchers.IO) {
        val filtered = configFlow.value.controlledApps.filterNot { it.packageName == packageName }
        setControlledApps(filtered)
    }

    suspend fun saveVoiceprint(vector: FloatArray) = withContext(Dispatchers.IO) {
        val csv = vector.joinToString(",")
        appContext.auraDataStore.edit { it[Keys.VOICEPRINT_CSV] = csv }
    }

    suspend fun clearVoiceprint() = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it.remove(Keys.VOICEPRINT_CSV) }
    }

    suspend fun setVoiceprintThreshold(threshold: Float) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.VOICEPRINT_THRESHOLD] = threshold.coerceIn(0.45f, 0.92f) }
    }

    suspend fun setRequireOwnerVoice(enabled: Boolean) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.REQUIRE_OWNER_VOICE] = enabled }
    }

    suspend fun setRequirePhonePasswordForSecurity(enabled: Boolean) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.REQUIRE_PHONE_PASSWORD] = enabled }
    }

    suspend fun setOwnerIdentityVerified(verified: Boolean) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.OWNER_IDENTITY_VERIFIED] = verified }
    }

    suspend fun setAppPinHash(hash: String?) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit {
            if (hash == null) it.remove(Keys.APP_PIN_HASH) else it[Keys.APP_PIN_HASH] = hash
        }
    }

    suspend fun setOverlayWhileSleeping(enabled: Boolean) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.OVERLAY_WHILE_SLEEPING] = enabled }
    }

    suspend fun setOverlayOpacity(opacity: Float) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.OVERLAY_OPACITY] = opacity.coerceIn(0.30f, 0.96f) }
    }

    suspend fun setOverlayClickThrough(enabled: Boolean) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.OVERLAY_CLICK_THROUGH] = enabled }
    }

    suspend fun setPreferOfflineSpeechPack(enabled: Boolean) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.PREFER_OFFLINE_SPEECH] = enabled }
    }

    suspend fun setAutoStartService(enabled: Boolean) = withContext(Dispatchers.IO) {
        appContext.auraDataStore.edit { it[Keys.AUTO_START_SERVICE] = enabled }
    }

    private fun parseVoiceprint(csv: String?): FloatArray? {
        if (csv.isNullOrBlank()) return null
        return runCatching {
            csv.split(",").map { it.toFloat() }.toFloatArray()
        }.getOrNull()
    }

    private fun parseAppsJson(raw: String?): List<ControlledAppInfo> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        ControlledAppInfo(
                            packageName = obj.getString("pkg"),
                            displayName = obj.getString("name"),
                            voiceAlias = obj.optString("alias", obj.getString("name").lowercase()),
                            isImportedApk = obj.optBoolean("imported", false),
                            requirePhonePassword = obj.optBoolean("pwd", false),
                            isInstalledOnDevice = obj.optBoolean("installed", true)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeAppsJson(apps: List<ControlledAppInfo>): String {
        val array = JSONArray()
        for (app in apps) {
            array.put(
                JSONObject().apply {
                    put("pkg", app.packageName)
                    put("name", app.displayName)
                    put("alias", app.voiceAlias)
                    put("imported", app.isImportedApk)
                    put("pwd", app.requirePhonePassword)
                    put("installed", app.isInstalledOnDevice)
                }
            )
        }
        return array.toString()
    }

    companion object {
        @Volatile
        private var INSTANCE: AuraPreferencesRepository? = null

        fun getInstance(context: Context): AuraPreferencesRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AuraPreferencesRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
