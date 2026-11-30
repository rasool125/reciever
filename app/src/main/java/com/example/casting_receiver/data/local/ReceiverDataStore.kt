package com.example.casting_receiver.data.local

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.casting_receiver.ads.AdConsentStatus
import com.example.casting_receiver.data.model.ReceiverSettings
import com.example.casting_receiver.domain.repository.SettingsRepository
import com.example.casting_receiver.network.pairing.TrustedDevice
import com.example.casting_receiver.network.pairing.TrustedDeviceStore
import com.example.casting_receiver.network.protocol.ProtocolConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.UUID

val Context.receiverDataStore: DataStore<Preferences> by preferencesDataStore(name = "receiver_settings")

private object Keys {
    val RECEIVER_ID = stringPreferencesKey("receiver_id")
    val RECEIVER_NAME = stringPreferencesKey("receiver_name")
    val PORT = intPreferencesKey("port")
    val AUTO_START = booleanPreferencesKey("auto_start")
    val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
    val PAIRING_LIFETIME = intPreferencesKey("pairing_lifetime_min")
    val ADS_ENABLED = booleanPreferencesKey("ads_enabled")
    val AD_CONSENT = stringPreferencesKey("ad_consent")
    val ALLOW_CLEARTEXT = booleanPreferencesKey("allow_cleartext_internet")
    val TRUSTED_DEVICES = stringPreferencesKey("trusted_devices")
}

private fun Flow<Preferences>.safe(): Flow<Preferences> = catch { e ->
    if (e is IOException) emit(emptyPreferences()) else throw e
}

class DataStoreSettingsRepository(
    private val context: Context,
    private val scope: CoroutineScope,
) : SettingsRepository {

    private val store = context.receiverDataStore
    private val _settings = MutableStateFlow(ReceiverSettings(receiverName = defaultName()))
    override val settings: StateFlow<ReceiverSettings> = _settings.asStateFlow()

    init {
        scope.launch {
            ensureReceiverId()
            store.data.safe().map(::toSettings).collect { _settings.value = it }
        }
    }

    override suspend fun load(): ReceiverSettings {
        ensureReceiverId()
        return toSettings(store.data.safe().first())
    }

    private suspend fun ensureReceiverId() {
        if (store.data.safe().first()[Keys.RECEIVER_ID].isNullOrBlank()) {
            store.edit { if (it[Keys.RECEIVER_ID].isNullOrBlank()) it[Keys.RECEIVER_ID] = UUID.randomUUID().toString() }
        }
    }

    private fun toSettings(p: Preferences) = ReceiverSettings(
        receiverId = p[Keys.RECEIVER_ID].orEmpty(),
        receiverName = p[Keys.RECEIVER_NAME]?.takeIf { it.isNotBlank() } ?: defaultName(),
        port = p[Keys.PORT]?.takeIf { it in ProtocolConstants.MIN_PORT..ProtocolConstants.MAX_PORT } ?: ProtocolConstants.DEFAULT_PORT,
        autoStart = p[Keys.AUTO_START] ?: true,
        keepScreenOn = p[Keys.KEEP_SCREEN_ON] ?: true,
        pairingCodeLifetimeMinutes = p[Keys.PAIRING_LIFETIME]?.takeIf { it in ReceiverSettings.PAIRING_LIFETIME_OPTIONS } ?: 5,
        adsEnabled = p[Keys.ADS_ENABLED] ?: true,
        adConsent = p[Keys.AD_CONSENT]?.let { runCatching { AdConsentStatus.valueOf(it) }.getOrNull() } ?: AdConsentStatus.UNKNOWN,
        allowCleartextInternetMedia = p[Keys.ALLOW_CLEARTEXT] ?: false,
    )

    private fun defaultName(): String {
        val deviceName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        } else null
        return (deviceName?.takeIf { it.isNotBlank() } ?: ReceiverSettings.DEFAULT_NAME).take(ReceiverSettings.MAX_NAME_LENGTH)
    }

    override suspend fun setReceiverName(name: String) {
        val clean = name.filterNot { it.isISOControl() }.trim().take(ReceiverSettings.MAX_NAME_LENGTH)
        store.edit { if (clean.isEmpty()) it.remove(Keys.RECEIVER_NAME) else it[Keys.RECEIVER_NAME] = clean }
    }

    override suspend fun setPort(port: Int) {
        require(port in ProtocolConstants.MIN_PORT..ProtocolConstants.MAX_PORT) { "Port out of range" }
        store.edit { it[Keys.PORT] = port }
    }

    override suspend fun setAutoStart(enabled: Boolean) { store.edit { it[Keys.AUTO_START] = enabled } }
    override suspend fun setKeepScreenOn(enabled: Boolean) { store.edit { it[Keys.KEEP_SCREEN_ON] = enabled } }
    override suspend fun setPairingCodeLifetime(minutes: Int) { store.edit { it[Keys.PAIRING_LIFETIME] = minutes } }
    override suspend fun setAdsEnabled(enabled: Boolean) { store.edit { it[Keys.ADS_ENABLED] = enabled } }
    override suspend fun setAdConsent(status: AdConsentStatus) { store.edit { it[Keys.AD_CONSENT] = status.name } }
    override suspend fun setAllowCleartextInternetMedia(enabled: Boolean) { store.edit { it[Keys.ALLOW_CLEARTEXT] = enabled } }
}

@Serializable
private data class TrustedDeviceDto(
    val clientId: String,
    val deviceName: String,
    val tokenHash: String,
    val pairedAtMs: Long,
    val lastSeenMs: Long,
)
class DataStoreTrustedDeviceStore(context: Context) : TrustedDeviceStore {
    private val store = context.receiverDataStore
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(TrustedDeviceDto.serializer())

    override val devices: Flow<List<TrustedDevice>> = store.data.safe().map { decode(it[Keys.TRUSTED_DEVICES]) }

    private fun decode(raw: String?): List<TrustedDevice> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString(serializer, raw).map { TrustedDevice(it.clientId, it.deviceName, it.tokenHash, it.pairedAtMs, it.lastSeenMs) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun encode(list: List<TrustedDevice>): String =
        json.encodeToString(serializer, list.map { TrustedDeviceDto(it.clientId, it.deviceName, it.tokenHash, it.pairedAtMs, it.lastSeenMs) })

    override suspend fun getAll(): List<TrustedDevice> = devices.first()

    override suspend fun upsert(device: TrustedDevice) {
        store.edit { prefs ->
            val list = decode(prefs[Keys.TRUSTED_DEVICES]).filterNot { it.clientId == device.clientId } + device
            prefs[Keys.TRUSTED_DEVICES] = encode(list)
        }
    }

    override suspend fun remove(clientId: String) {
        store.edit { prefs ->
            prefs[Keys.TRUSTED_DEVICES] = encode(decode(prefs[Keys.TRUSTED_DEVICES]).filterNot { it.clientId == clientId })
        }
    }

    override suspend fun clear() {
        store.edit { it.remove(Keys.TRUSTED_DEVICES) }
    }
}
