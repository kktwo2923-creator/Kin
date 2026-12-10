package com.ktwo.cts.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal object UiLanguagePreference {
    private val KEY = stringPreferencesKey("ui_language")

    fun observe(store: DataStore<Preferences>): Flow<String?> =
        store.data.map { it.asMap()[KEY] as? String }

    suspend fun save(store: DataStore<Preferences>, key: String) {
        store.edit { it[KEY] = key }
    }
}
