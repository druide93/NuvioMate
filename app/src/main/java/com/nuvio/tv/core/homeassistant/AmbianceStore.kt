package com.nuvio.tv.core.homeassistant

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.ambianceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "home_assistant_ambiance",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/** The lights as they were before the ambiance, kept on disk so a crash mid-film doesn't lose them. */
@Serializable
data class StoredSnapshot(val takenAtMs: Long, val lights: List<LightSnapshot>)

/** Ambiance settings (Cinéma, Sport, Nuit) and the pending "as before" snapshot. */
@Singleton
class AmbianceStore @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val dataStore = context.ambianceDataStore
    private val ambiancesKey = stringPreferencesKey("ambiances")
    private val snapshotKey = stringPreferencesKey("snapshot")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * Cinéma, Sport and Nuit, in that order ([Ambiance.IDS]); one not saved yet is made from the
     * Cinéma one's lights ([Ambiance.blank]). Only emits when they change, not when the snapshot
     * stored next to them does.
     */
    val ambiances: Flow<List<Ambiance>> = dataStore.data
        .map { prefs -> complete(decode(prefs[ambiancesKey])) }
        .distinctUntilChanged()

    val cinema: Flow<Ambiance> = ambiances.map { all -> all.first { it.id == Ambiance.CINEMA } }.distinctUntilChanged()

    suspend fun update(id: String, change: (Ambiance) -> Ambiance) {
        dataStore.edit { prefs ->
            val all = complete(decode(prefs[ambiancesKey]))
            prefs[ambiancesKey] = json.encodeToString(all.map { if (it.id == id) change(it) else it })
        }
    }

    /** The same change to every ambiance (a light added or taken off: the lights are shared). */
    suspend fun updateAll(change: (Ambiance) -> Ambiance) {
        dataStore.edit { prefs ->
            prefs[ambiancesKey] = json.encodeToString(complete(decode(prefs[ambiancesKey])).map(change))
        }
    }

    suspend fun updateCinema(change: (Ambiance) -> Ambiance) = update(Ambiance.CINEMA, change)

    private fun complete(saved: List<Ambiance>): List<Ambiance> {
        val cinema = saved.firstOrNull { it.id == Ambiance.CINEMA } ?: Ambiance()
        return Ambiance.IDS.map { id -> if (id == Ambiance.CINEMA) cinema else saved.firstOrNull { it.id == id } ?: Ambiance.blank(id, cinema) }
    }

    suspend fun snapshot(): StoredSnapshot? = dataStore.data.first()[snapshotKey]
        ?.let { runCatching { json.decodeFromString<StoredSnapshot>(it) }.getOrNull() }

    suspend fun setSnapshot(value: StoredSnapshot?) {
        dataStore.edit { prefs ->
            if (value == null) prefs.remove(snapshotKey) else prefs[snapshotKey] = json.encodeToString(value)
        }
    }

    private fun decode(text: String?): List<Ambiance> =
        text?.let { runCatching { json.decodeFromString<List<Ambiance>>(it) }.getOrNull() }.orEmpty()
}
