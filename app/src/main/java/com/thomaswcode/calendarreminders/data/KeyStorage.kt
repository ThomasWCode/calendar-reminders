package com.thomaswcode.calendarreminders.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.Base64
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settings: DataStore<Preferences> by preferencesDataStore("settings")

/** The Anthropic API key, kept encrypted. Nothing here logs it. */
class KeyStorage(private val store: DataStore<Preferences>, private val cipher: SecretCipher) {
    constructor(context: Context) : this(context.applicationContext.settings, KeystoreCipher())

    /** Whether a key is kept. */
    val saved: Flow<Boolean> = store.data.map { it[API_KEY] != null }

    /** The key, or null if there's none or it can't be read (its encryption key gone). */
    suspend fun key(): String? {
        val sealed = store.data.first()[API_KEY] ?: return null
        return runCatching { String(cipher.decrypt(Base64.getDecoder().decode(sealed))) }.getOrNull()
    }

    suspend fun save(key: String) {
        val sealed = Base64.getEncoder().encodeToString(cipher.encrypt(key.trim().toByteArray()))
        store.edit { it[API_KEY] = sealed }
    }

    suspend fun remove() {
        store.edit { it.remove(API_KEY) }
    }

    private companion object {
        val API_KEY = stringPreferencesKey("api_key")
    }
}
