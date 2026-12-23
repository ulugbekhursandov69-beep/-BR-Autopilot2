package com.brautopilot.app.core.settings

import android.content.Context
import com.brautopilot.app.core.security.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * Stores non-secret settings in private SharedPreferences and backend auth token in Android Keystore.
 * Never stores OpenAI API keys inside the Android app.
 */
class SettingsRepository(
    context: Context,
    private val secretStore: SecretStore
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun current(): AppSettings = _settings.value

    fun update(next: AppSettings) {
        val clean = next.sanitized()
        prefs.edit()
            .putString(KEY_SETTINGS_JSON, json.encodeToString(AppSettings.serializer(), clean))
            .apply()
        _settings.value = clean
    }

    fun getBackendToken(): String = runCatching {
        secretStore.getSecret(KEY_BACKEND_TOKEN).orEmpty()
    }.getOrDefault("")

    fun setBackendToken(token: String) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            secretStore.removeSecret(KEY_BACKEND_TOKEN)
        } else {
            secretStore.putSecret(KEY_BACKEND_TOKEN, trimmed)
        }
    }

    private fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS_JSON, null) ?: return AppSettings()
        return runCatching {
            json.decodeFromString(AppSettings.serializer(), raw).sanitized()
        }.getOrDefault(AppSettings())
    }

    companion object {
        private const val PREFS_NAME = "br_autopilot_settings"
        private const val KEY_SETTINGS_JSON = "settings_json"
        private const val KEY_BACKEND_TOKEN = "backend_auth_token"
    }
}
