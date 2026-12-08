package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.AspectRatioOption
import com.example.domain.ResolutionOption
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(name = "openreel_prefs")

data class StudioSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val remoteApiBaseUrl: String = "http://10.0.2.2:8080/",
    val remoteApiToken: String = "",
    val defaultResolution: ResolutionOption = ResolutionOption.HD_720P,
    val defaultAspectRatio: AspectRatioOption = AspectRatioOption.RATIO_16_9,
    val defaultFps: Int = 30
)

class StudioPreferences(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val REMOTE_API_URL = stringPreferencesKey("remote_api_url")
        val REMOTE_API_TOKEN = stringPreferencesKey("remote_api_token")
        val DEFAULT_RESOLUTION = stringPreferencesKey("default_resolution")
        val DEFAULT_ASPECT_RATIO = stringPreferencesKey("default_aspect_ratio")
        val DEFAULT_FPS = intPreferencesKey("default_fps")
    }

    val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
        StudioSettings(
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name)
            }.getOrDefault(ThemeMode.DARK),
            remoteApiBaseUrl = prefs[Keys.REMOTE_API_URL] ?: "http://10.0.2.2:8080/",
            remoteApiToken = prefs[Keys.REMOTE_API_TOKEN] ?: "",
            defaultResolution = ResolutionOption.fromName(
                prefs[Keys.DEFAULT_RESOLUTION] ?: ResolutionOption.HD_720P.name
            ),
            defaultAspectRatio = AspectRatioOption.fromName(
                prefs[Keys.DEFAULT_ASPECT_RATIO] ?: AspectRatioOption.RATIO_16_9.name
            ),
            defaultFps = prefs[Keys.DEFAULT_FPS] ?: 30
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.studioDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setRemoteApiConfig(baseUrl: String, token: String) {
        val normalized = normalizeBaseUrl(baseUrl)
        context.studioDataStore.edit {
            it[Keys.REMOTE_API_URL] = normalized
            it[Keys.REMOTE_API_TOKEN] = token.trim()
        }
    }

    suspend fun setExportDefaults(
        resolution: ResolutionOption,
        aspectRatio: AspectRatioOption,
        fps: Int
    ) {
        context.studioDataStore.edit {
            it[Keys.DEFAULT_RESOLUTION] = resolution.name
            it[Keys.DEFAULT_ASPECT_RATIO] = aspectRatio.name
            it[Keys.DEFAULT_FPS] = fps
        }
    }

    companion object {
        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "http://10.0.2.2:8080/"
            val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "https://$trimmed"
            }
            return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
        }
    }
}
