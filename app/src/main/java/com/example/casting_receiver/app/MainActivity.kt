package com.example.casting_receiver.app

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.example.casting_receiver.presentation.components.TvCanvas
import com.example.casting_receiver.presentation.theme.ReceiverColors
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.casting_receiver.domain.repository.ReceiverRepository
import com.example.casting_receiver.domain.repository.SettingsRepository
import com.example.casting_receiver.media.controller.CastController
import com.example.casting_receiver.media.model.PlaybackStatus
import com.example.casting_receiver.presentation.navigation.ReceiverApp
import com.example.casting_receiver.presentation.theme.ReceiverTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {

    private val repository: ReceiverRepository by inject()
    private val settingsRepository: SettingsRepository by inject()
    private val castController: CastController by inject()

    private var askedThisSession = false

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        repository.setLocalNetworkPermission(granted)
        if (granted) {
            repository.stop()
            repository.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ReceiverTheme {
                Box(Modifier.fillMaxSize().background(ReceiverColors.Background)) {
                    TvCanvas {
                        ReceiverApp(onRequestPermission = ::onPermissionRequestedFromUi)
                    }
                }
            }
        }
        observeKeepScreenOn()
    }

    override fun onResume() {
        super.onResume()
        val granted = hasLocalNetworkPermission()
        repository.setLocalNetworkPermission(granted)
        if (!granted && !askedThisSession) {
            askedThisSession = true
            permissionLauncher.launch(LOCAL_NETWORK_PERMISSION)
        }
    }

    private fun observeKeepScreenOn() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(settingsRepository.settings, castController.state) { settings, cast ->
                    settings.keepScreenOn && cast.isActive && cast.playback.status in KEEP_AWAKE_STATES
                }.distinctUntilChanged().collect { keepOn ->
                    if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    private fun onPermissionRequestedFromUi() {
        if (Build.VERSION.SDK_INT < API_LOCAL_NETWORK_PERMISSION) return
        if (shouldShowRequestPermissionRationale(LOCAL_NETWORK_PERMISSION) || !askedThisSession) {
            askedThisSession = true
            permissionLauncher.launch(LOCAL_NETWORK_PERMISSION)
        } else {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun hasLocalNetworkPermission(): Boolean =
        Build.VERSION.SDK_INT < API_LOCAL_NETWORK_PERMISSION ||
            ContextCompat.checkSelfPermission(this, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val API_LOCAL_NETWORK_PERMISSION = 37
        const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        val KEEP_AWAKE_STATES = setOf(PlaybackStatus.LOADING, PlaybackStatus.BUFFERING, PlaybackStatus.PLAYING)
    }
}
