package uk.hamdigital.core

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import uk.hamdigital.rig.MemoryArchive

// Keep the radio-backed portion of the local channel list out of manual preset edits.
private val Context.memoryStore by preferencesDataStore("radio_memories")

internal class RadioMemoryArchive(context: Context) : MemoryArchive {
    private val store = context.applicationContext.memoryStore

    override suspend fun load(source: String) = store.data.first()[stringPreferencesKey(source)].orEmpty()

    override suspend fun save(source: String, records: String) {
        store.edit { it[stringPreferencesKey(source)] = records }
    }
}
