package com.autosplit.app.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "autosplit_session")

data class SessionState(
    val householdId: String? = null,
    val signedInMemberId: String? = null,
    val authToken: String? = null,
    val refreshToken: String? = null,
    val userEmail: String? = null,
    val rentRemindersEnabled: Boolean = true,
    val shakeToAddEnabled: Boolean = true,
    val darkThemeOverride: Boolean? = null
) {
    val isAuthenticated: Boolean
        get() = !householdId.isNullOrBlank() && !signedInMemberId.isNullOrBlank()
}

class SessionPreferences(private val context: Context) {

    private object Keys {
        val HOUSEHOLD_ID = stringPreferencesKey("household_id")
        val SIGNED_IN_MEMBER_ID = stringPreferencesKey("signed_in_member_id")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val RENT_REMINDERS_ENABLED = booleanPreferencesKey("rent_reminders_enabled")
        val SHAKE_TO_ADD_ENABLED = booleanPreferencesKey("shake_to_add_enabled")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val sessionFlow: Flow<SessionState> = context.sessionDataStore.data.map { prefs ->
        SessionState(
            householdId = prefs[Keys.HOUSEHOLD_ID],
            signedInMemberId = prefs[Keys.SIGNED_IN_MEMBER_ID],
            authToken = prefs[Keys.AUTH_TOKEN],
            refreshToken = prefs[Keys.REFRESH_TOKEN],
            userEmail = prefs[Keys.USER_EMAIL],
            rentRemindersEnabled = prefs[Keys.RENT_REMINDERS_ENABLED] ?: true,
            shakeToAddEnabled = prefs[Keys.SHAKE_TO_ADD_ENABLED] ?: true,
            darkThemeOverride = prefs[Keys.DARK_THEME]
        )
    }

    suspend fun saveSession(
        householdId: String,
        signedInMemberId: String,
        authToken: String? = null,
        refreshToken: String? = null,
        userEmail: String? = null
    ) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.HOUSEHOLD_ID] = householdId
            prefs[Keys.SIGNED_IN_MEMBER_ID] = signedInMemberId
            if (authToken.isNullOrBlank()) prefs.remove(Keys.AUTH_TOKEN) else prefs[Keys.AUTH_TOKEN] = authToken
            if (refreshToken.isNullOrBlank()) prefs.remove(Keys.REFRESH_TOKEN) else prefs[Keys.REFRESH_TOKEN] = refreshToken
            if (userEmail.isNullOrBlank()) prefs.remove(Keys.USER_EMAIL) else prefs[Keys.USER_EMAIL] = userEmail
        }
    }

    suspend fun setRentRemindersEnabled(enabled: Boolean) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.RENT_REMINDERS_ENABLED] = enabled
        }
    }

    suspend fun setShakeToAddEnabled(enabled: Boolean) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.SHAKE_TO_ADD_ENABLED] = enabled
        }
    }

    suspend fun setDarkTheme(isDark: Boolean) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = isDark
        }
    }

    suspend fun initializeThemeIfUnset(systemIsDark: Boolean) {
        context.sessionDataStore.edit { prefs ->
            if (!prefs.contains(Keys.DARK_THEME)) {
                prefs[Keys.DARK_THEME] = systemIsDark
            }
        }
    }

    /**
     * Clears active session credentials on sign-out while preserving Room's account-isolated
     * offline cache and pending queue under each account's own user ID.
     */
    suspend fun clearSession() {
        context.sessionDataStore.edit { prefs ->
            prefs.remove(Keys.HOUSEHOLD_ID)
            prefs.remove(Keys.SIGNED_IN_MEMBER_ID)
            prefs.remove(Keys.AUTH_TOKEN)
            prefs.remove(Keys.REFRESH_TOKEN)
            prefs.remove(Keys.USER_EMAIL)
        }
    }
}
