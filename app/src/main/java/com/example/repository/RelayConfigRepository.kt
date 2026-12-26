package com.example.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.model.RelayConfig
import com.example.model.RelayUrlValidator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.relayDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "movielink_relay_prefs")

class RelayConfigRepository(private val context: Context) {

  private object Keys {
    val RELAY_BASE_URL = stringPreferencesKey("relay_base_url")
    val HOST_REG_KEY = stringPreferencesKey("host_reg_key")
    val SELECTED_MOVIE_URI = stringPreferencesKey("selected_movie_uri")
  }

  val relayConfigFlow: Flow<RelayConfig> =
    context.relayDataStore.data.map { prefs ->
      val defaultUrl =
        BuildConfig.MOVIELINK_RELAY_URL.takeIf { RelayUrlValidator.validate(it).isValid } ?: ""
      val defaultKey =
        BuildConfig.MOVIELINK_HOST_REGISTRATION_KEY.takeIf { it.isNotBlank() && it != "none" } ?: ""

      val savedUrl = prefs[Keys.RELAY_BASE_URL]
      val effectiveUrl =
        if (savedUrl != null && RelayUrlValidator.validate(savedUrl).isValid) {
          RelayUrlValidator.validate(savedUrl).normalizedUrl
        } else {
          defaultUrl
        }

      RelayConfig(
        relayBaseUrl = "http://127.0.0.1:18080", // the server built into the app
        hostRegistrationKey = prefs[Keys.HOST_REG_KEY] ?: defaultKey,
      )
    }

  val selectedMovieUriFlow: Flow<String?> =
    context.relayDataStore.data.map { prefs ->
      prefs[Keys.SELECTED_MOVIE_URI]?.takeIf { it.isNotBlank() }
    }

  suspend fun saveRelayConfig(relayBaseUrl: String, hostRegistrationKey: String) {
    val validated = RelayUrlValidator.validate(relayBaseUrl)
    val cleanUrl = if (validated.isValid) validated.normalizedUrl else relayBaseUrl.trim().trimEnd('/')
    val cleanKey = hostRegistrationKey.trim()
    context.relayDataStore.edit { prefs ->
      prefs[Keys.RELAY_BASE_URL] = cleanUrl
      prefs[Keys.HOST_REG_KEY] = cleanKey
    }
  }

  suspend fun saveSelectedMovieUri(uri: String?) {
    context.relayDataStore.edit { prefs ->
      if (uri.isNullOrBlank()) {
        prefs.remove(Keys.SELECTED_MOVIE_URI)
      } else {
        prefs[Keys.SELECTED_MOVIE_URI] = uri
      }
    }
  }
}
