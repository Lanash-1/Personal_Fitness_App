package com.bodyfitness.app.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.bodyfitness.app.llm.BackendPref
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AppSettings(
  /** The model the coach uses; null until the user picks or downloads one. */
  val activeModelId: String? = null,
  val backend: BackendPref = BackendPref.CPU,
  val wifiOnlyDownloads: Boolean = true,
  /** True once the user has agreed that voice typing may go through the phone's speech service. */
  val voiceServiceAccepted: Boolean = false,
  /** True once the user has read what a web search sends, and where. */
  val webSearchAccepted: Boolean = false,
)

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val context: Context) {

  val settings: Flow<AppSettings> =
    context.settingsDataStore.data
      .map { prefs ->
        AppSettings(
          activeModelId = prefs[ACTIVE_MODEL],
          backend = prefs[BACKEND]?.let { name -> BackendPref.entries.firstOrNull { it.name == name } } ?: BackendPref.CPU,
          wifiOnlyDownloads = prefs[WIFI_ONLY] ?: true,
          voiceServiceAccepted = prefs[VOICE_SERVICE_ACCEPTED] ?: false,
          webSearchAccepted = prefs[WEB_SEARCH_ACCEPTED] ?: false,
        )
      }
      .distinctUntilChanged()

  suspend fun current(): AppSettings = settings.first()

  suspend fun setActiveModel(id: String?) {
    context.settingsDataStore.edit { prefs -> if (id == null) prefs.remove(ACTIVE_MODEL) else prefs[ACTIVE_MODEL] = id }
  }

  suspend fun setBackend(backend: BackendPref) {
    context.settingsDataStore.edit { it[BACKEND] = backend.name }
  }

  suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) {
    context.settingsDataStore.edit { it[WIFI_ONLY] = wifiOnly }
  }

  suspend fun setVoiceServiceAccepted(accepted: Boolean) {
    context.settingsDataStore.edit { it[VOICE_SERVICE_ACCEPTED] = accepted }
  }

  suspend fun setWebSearchAccepted(accepted: Boolean) {
    context.settingsDataStore.edit { it[WEB_SEARCH_ACCEPTED] = accepted }
  }

  private companion object {
    val WEB_SEARCH_ACCEPTED = booleanPreferencesKey("web_search_accepted")
    val VOICE_SERVICE_ACCEPTED = booleanPreferencesKey("voice_service_accepted")
    val ACTIVE_MODEL = stringPreferencesKey("active_model_id")
    val BACKEND = stringPreferencesKey("llm_backend")
    val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
  }
}
