package com.example.data.local

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppLanguage
import com.example.data.model.DarkModePreference
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "jelajah_prefs")

class PreferencesManager(private val context: Context) {
    private val keyLanguage = stringPreferencesKey("preferred_language")
    private val keyDarkMode = stringPreferencesKey("dark_mode_pref")
    private val keyAutoVoice = booleanPreferencesKey("auto_voice_nav")
    private val keyShareLocation = booleanPreferencesKey("share_live_location")

    val languageFlow: Flow<AppLanguage> = context.dataStore.data.map { prefs ->
        AppLanguage.fromCode(prefs[keyLanguage])
    }

    val darkModeFlow: Flow<DarkModePreference> = context.dataStore.data.map { prefs ->
        DarkModePreference.fromRaw(prefs[keyDarkMode])
    }

    val autoVoiceNavFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[keyAutoVoice] ?: true
    }

    val shareLocationFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[keyShareLocation] ?: false
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.dataStore.edit { it[keyLanguage] = language.code }
    }

    suspend fun setDarkMode(pref: DarkModePreference) {
        context.dataStore.edit { it[keyDarkMode] = pref.name }
    }

    suspend fun setAutoVoiceNav(enabled: Boolean) {
        context.dataStore.edit { it[keyAutoVoice] = enabled }
    }

    suspend fun setShareLocation(enabled: Boolean) {
        context.dataStore.edit { it[keyShareLocation] = enabled }
    }
}

class ConnectivityMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun isCurrentlyOnline(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    val isOnlineFlow: Flow<Boolean> = callbackFlow {
        trySend(isCurrentlyOnline())

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(true)
            }

            override fun onLost(network: Network) {
                trySend(isCurrentlyOnline())
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                trySend(
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                )
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivityManager.registerNetworkCallback(request, callback)

        awaitClose {
            try {
                connectivityManager.unregisterNetworkCallback(callback)
            } catch (_: Exception) {
            }
        }
    }.distinctUntilChanged()
}
