package com.example.casting_receiver.di

import com.example.casting_receiver.ads.AdManager
import com.example.casting_receiver.ads.AdPreferences
import com.example.casting_receiver.ads.AdProvider
import com.example.casting_receiver.ads.DefaultAdManager
import com.example.casting_receiver.ads.HousePromoAdProvider
import com.example.casting_receiver.app.ReceiverLifecycleObserver
import com.example.casting_receiver.data.local.DataStoreSettingsRepository
import com.example.casting_receiver.data.local.DataStoreTrustedDeviceStore
import com.example.casting_receiver.data.repository.ReceiverRepositoryImpl
import com.example.casting_receiver.domain.repository.ReceiverRepository
import com.example.casting_receiver.domain.repository.SettingsRepository
import com.example.casting_receiver.domain.usecase.ExecuteMediaCommandUseCase
import com.example.casting_receiver.media.controller.CastController
import com.example.casting_receiver.media.controller.DefaultCastController
import com.example.casting_receiver.media.controller.PlaybackServiceStarter
import com.example.casting_receiver.media.player.ExoMediaPlayerManager
import com.example.casting_receiver.media.player.MediaPlayerManager
import com.example.casting_receiver.media.service.AndroidPlaybackServiceStarter
import com.example.casting_receiver.network.discovery.AndroidNetworkMonitor
import com.example.casting_receiver.network.discovery.NetworkMonitor
import com.example.casting_receiver.network.discovery.NsdReceiverDiscovery
import com.example.casting_receiver.network.discovery.ReceiverDiscovery
import com.example.casting_receiver.network.http.HttpImageLoader
import com.example.casting_receiver.network.http.ImageLoader
import com.example.casting_receiver.network.pairing.DefaultPairingManager
import com.example.casting_receiver.network.pairing.PairingManager
import com.example.casting_receiver.network.pairing.TrustedDeviceStore
import com.example.casting_receiver.network.protocol.MediaPayloadMapper
import com.example.casting_receiver.network.protocol.MediaUrlValidator
import com.example.casting_receiver.network.protocol.ProtocolCodec
import com.example.casting_receiver.network.protocol.ReceiverInfoPayload
import com.example.casting_receiver.network.websocket.JavaWebSocketReceiverServer
import com.example.casting_receiver.network.websocket.ReceiverConnectionManager
import com.example.casting_receiver.network.websocket.ReceiverServer
import com.example.casting_receiver.presentation.home.HomeViewModel
import com.example.casting_receiver.presentation.player.PlayerViewModel
import com.example.casting_receiver.presentation.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module

val APP_SCOPE = named("appScope")
val MAIN_SCOPE = named("mainScope")
val IO_DISPATCHER = named("io")
val MAIN_DISPATCHER = named("main")

val appModule = module {
    single<CoroutineScope>(APP_SCOPE) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single<CoroutineScope>(MAIN_SCOPE) { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    single<CoroutineDispatcher>(IO_DISPATCHER) { Dispatchers.IO }
    single<CoroutineDispatcher>(MAIN_DISPATCHER) { Dispatchers.Main.immediate }

    single<SettingsRepository> { DataStoreSettingsRepository(androidContext(), get(APP_SCOPE)) }
    single<AdProvider> { HousePromoAdProvider() }
    single<AdManager> {
        val settings: SettingsRepository = get()
        val prefs = settings.settings
            .map { AdPreferences(it.adsEnabled, it.adConsent) }
            .stateIn(get(APP_SCOPE), SharingStarted.Eagerly, AdPreferences(adsEnabled = false, consent = settings.settings.value.adConsent))
        DefaultAdManager(get(), prefs)
    }

    single<ReceiverRepository> {
        ReceiverRepositoryImpl(
            settingsRepository = get(),
            server = get(),
            connectionManager = get(),
            pairing = get(),
            discovery = get(),
            networkMonitor = get(),
            appScope = get(APP_SCOPE),
        )
    }
    single { ReceiverLifecycleObserver(get(), get(), get(), get(MAIN_SCOPE)) }

    viewModel { HomeViewModel(get(), get(), get(), get()) }
    viewModel { PlayerViewModel(get(), get(), get()) }
    viewModel { SettingsViewModel(get(), get()) }
}

val networkModule = module {
    single { ProtocolCodec() }
    single {
        val settings: SettingsRepository = get()
        MediaUrlValidator(allowCleartextInternet = { settings.settings.value.allowCleartextInternetMedia })
    }
    single { MediaPayloadMapper(get()) }
    single<TrustedDeviceStore> { DataStoreTrustedDeviceStore(androidContext()) }
    single<PairingManager> { DefaultPairingManager(get()) }
    single<ReceiverServer> { JavaWebSocketReceiverServer(get(IO_DISPATCHER)) }
    single<ReceiverDiscovery> { NsdReceiverDiscovery(androidContext()) }
    single<NetworkMonitor> { AndroidNetworkMonitor(androidContext()) }
    single<ImageLoader> { HttpImageLoader(get(IO_DISPATCHER)) }
    single {
        val settings: SettingsRepository = get()
        val controller: CastController = get()
        ReceiverConnectionManager(
            server = get(),
            codec = get(),
            pairing = get(),
            executeCommand = get(),
            castState = controller.state,
            receiverInfo = {
                val s = settings.settings.value
                ReceiverInfoPayload(receiverId = s.receiverId, receiverName = s.receiverName)
            },
            mainDispatcher = get(MAIN_DISPATCHER),
        )
    }
}

val mediaModule = module {
    single<MediaPlayerManager> { ExoMediaPlayerManager(androidContext(), get(MAIN_SCOPE)) }
    single<PlaybackServiceStarter> { AndroidPlaybackServiceStarter(androidContext()) }
    single<CastController> {
        val metrics = androidContext().resources.displayMetrics
        DefaultCastController(
            player = get(),
            imageLoader = get(),
            adManager = get(),
            serviceStarter = get(),
            mainScope = get(MAIN_SCOPE),
            maxImageSize = {
                maxOf(metrics.widthPixels, 1280).coerceAtMost(3840) to maxOf(metrics.heightPixels, 720).coerceAtMost(2160)
            },
        )
    }
    single { ExecuteMediaCommandUseCase(get(), get(), get()) }
}

val allModules = listOf(appModule, networkModule, mediaModule)
