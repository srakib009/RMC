package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "voxsip_settings")

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

data class VoxSipSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val dtmfTonesEnabled: Boolean = true,
    val autoRegisterOnLaunch: Boolean = true,
    val amarIpBalance: String? = null,
    val amarIpLoggedIn: Boolean = false,
    val amarIpLastUpdatedMs: Long = 0L,
    val amarIpCookieHeader: String? = null,
    val amarIpPortalUrl: String? = null
)

class SettingsStore(private val context: Context) {
    private val keyTheme = stringPreferencesKey("theme_mode")
    private val keyDtmfTones = booleanPreferencesKey("dtmf_tones")
    private val keyAutoRegister = booleanPreferencesKey("auto_register")
    private val keyAmarIpBalance = stringPreferencesKey("amarip_balance")
    private val keyAmarIpLoggedIn = booleanPreferencesKey("amarip_logged_in")
    private val keyAmarIpUpdatedAt = longPreferencesKey("amarip_updated_at")
    private val keyAmarIpCookieEnc = stringPreferencesKey("amarip_cookie_enc")
    private val keyAmarIpPortalUrl = stringPreferencesKey("amarip_portal_url")

    val settings: Flow<VoxSipSettings> = context.dataStore.data.map { prefs ->
        val mode = runCatching {
            AppThemeMode.valueOf(prefs[keyTheme] ?: AppThemeMode.DARK.name)
        }.getOrDefault(AppThemeMode.DARK)
        val encCookie = prefs[keyAmarIpCookieEnc]
        val decCookie = if (!encCookie.isNullOrBlank()) CredentialCipher.decrypt(encCookie).takeIf { it.isNotBlank() } else null
        VoxSipSettings(
            themeMode = mode,
            dtmfTonesEnabled = prefs[keyDtmfTones] ?: true,
            autoRegisterOnLaunch = prefs[keyAutoRegister] ?: true,
            amarIpBalance = prefs[keyAmarIpBalance],
            amarIpLoggedIn = prefs[keyAmarIpLoggedIn] ?: false,
            amarIpLastUpdatedMs = prefs[keyAmarIpUpdatedAt] ?: 0L,
            amarIpCookieHeader = decCookie,
            amarIpPortalUrl = prefs[keyAmarIpPortalUrl]
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[keyTheme] = mode.name }
    }

    suspend fun setDtmfTonesEnabled(enabled: Boolean) {
        context.dataStore.edit { it[keyDtmfTones] = enabled }
    }

    suspend fun setAutoRegisterOnLaunch(enabled: Boolean) {
        context.dataStore.edit { it[keyAutoRegister] = enabled }
    }

    suspend fun updateAmarIpBalance(
        balance: String?,
        loggedIn: Boolean,
        cookieHeader: String? = null,
        portalUrl: String? = null
    ) {
        context.dataStore.edit { prefs ->
            if (balance != null) {
                prefs[keyAmarIpBalance] = balance
            } else if (!loggedIn) {
                prefs.remove(keyAmarIpBalance)
            }
            if (!loggedIn) {
                prefs.remove(keyAmarIpCookieEnc)
                prefs.remove(keyAmarIpPortalUrl)
            } else {
                if (!cookieHeader.isNullOrBlank()) {
                    prefs[keyAmarIpCookieEnc] = CredentialCipher.encrypt(cookieHeader)
                }
                if (!portalUrl.isNullOrBlank()) {
                    prefs[keyAmarIpPortalUrl] = portalUrl
                }
            }
            prefs[keyAmarIpLoggedIn] = loggedIn
            prefs[keyAmarIpUpdatedAt] = System.currentTimeMillis()
        }
    }
}
