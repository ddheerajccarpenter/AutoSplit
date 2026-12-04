package com.autosplit.app.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "autosplit_session")

data class SessionState(
    val householdId: String? = null,
    val signedInMemberId: String? = null,
    val authToken: String? = null
) {
    val isAuthenticated: Boolean
        get() = !householdId.isNullOrBlank() && !signedInMemberId.isNullOrBlank()
}

class SessionPreferences(private val context: Context) {

    private object Keys {
        val HOUSEHOLD_ID = stringPreferencesKey("household_id")
        val SIGNED_IN_MEMBER_ID = stringPreferencesKey("signed_in_member_id")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
    }

    val sessionFlow: Flow<SessionState> = context.sessionDataStore.data.map { prefs ->
        SessionState(
            householdId = prefs[Keys.HOUSEHOLD_ID],
            signedInMemberId = prefs[Keys.SIGNED_IN_MEMBER_ID],
            authToken = prefs[Keys.AUTH_TOKEN]
        )
    }

    suspend fun saveSession(
        householdId: String,
        signedInMemberId: String,
        authToken: String? = null
    ) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.HOUSEHOLD_ID] = householdId
            prefs[Keys.SIGNED_IN_MEMBER_ID] = signedInMemberId
            if (authToken.isNullOrBlank()) {
                prefs.remove(Keys.AUTH_TOKEN)
            } else {
                prefs[Keys.AUTH_TOKEN] = authToken
            }
        }
    }

    suspend fun clearSession() {
        context.sessionDataStore.edit { it.clear() }
    }
}
