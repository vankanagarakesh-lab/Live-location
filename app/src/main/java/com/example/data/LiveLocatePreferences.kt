package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.liveLocateDataStore: DataStore<Preferences> by preferencesDataStore(name = "livelocate_prefs")

class LiveLocatePreferences(private val context: Context) {

    private object Keys {
        val DEVICE_ID = stringPreferencesKey("device_id")
        val PHONE_NUMBER = stringPreferencesKey("phone_number")
        val STALE_TIMEOUT_SEC = longPreferencesKey("stale_timeout_sec")
        val OFFLINE_TIMEOUT_SEC = longPreferencesKey("offline_timeout_sec")
        val SERVICE_ACTIVE = booleanPreferencesKey("service_active")
    }

    val staleTimeoutSeconds: Flow<Long> = context.liveLocateDataStore.data.map { prefs ->
        prefs[Keys.STALE_TIMEOUT_SEC] ?: DEFAULT_STALE_TIMEOUT_SEC
    }

    val offlineTimeoutSeconds: Flow<Long> = context.liveLocateDataStore.data.map { prefs ->
        prefs[Keys.OFFLINE_TIMEOUT_SEC] ?: DEFAULT_OFFLINE_TIMEOUT_SEC
    }

    val savedPhoneNumber: Flow<String> = context.liveLocateDataStore.data.map { prefs ->
        prefs[Keys.PHONE_NUMBER] ?: ""
    }

    val isServiceActive: Flow<Boolean> = context.liveLocateDataStore.data.map { prefs ->
        prefs[Keys.SERVICE_ACTIVE] ?: false
    }

    suspend fun getOrCreateDeviceId(): String {
        val current = context.liveLocateDataStore.data.first()[Keys.DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val generated = "android_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        context.liveLocateDataStore.edit { it[Keys.DEVICE_ID] = generated }
        return generated
    }

    suspend fun savePhoneNumber(phone: String) {
        context.liveLocateDataStore.edit { it[Keys.PHONE_NUMBER] = phone.trim() }
    }

    suspend fun updateTimeouts(staleSec: Long, offlineSec: Long) {
        val safeStale = staleSec.coerceIn(10L, 120L)
        val safeOffline = offlineSec.coerceIn(safeStale + 10L, 600L)
        context.liveLocateDataStore.edit {
            it[Keys.STALE_TIMEOUT_SEC] = safeStale
            it[Keys.OFFLINE_TIMEOUT_SEC] = safeOffline
        }
    }

    suspend fun setServiceActive(active: Boolean) {
        context.liveLocateDataStore.edit { it[Keys.SERVICE_ACTIVE] = active }
    }

    companion object {
        const val DEFAULT_STALE_TIMEOUT_SEC = 20L
        const val DEFAULT_OFFLINE_TIMEOUT_SEC = 60L
    }
}
