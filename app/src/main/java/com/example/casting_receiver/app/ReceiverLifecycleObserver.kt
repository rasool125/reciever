package com.example.casting_receiver.app

import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.example.casting_receiver.domain.repository.ReceiverRepository
import com.example.casting_receiver.domain.repository.SettingsRepository
import com.example.casting_receiver.media.controller.CastController
import com.example.casting_receiver.media.model.MediaKind
import com.example.casting_receiver.media.model.PlaybackStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch


class ReceiverLifecycleObserver(
    private val repository: ReceiverRepository,
    private val settings: SettingsRepository,
    private val castController: CastController,
    private val mainScope: CoroutineScope,
) : DefaultLifecycleObserver {

    private var backgroundWatch: Job? = null
    var isInForeground: Boolean = false
        private set

    override fun onStart(owner: LifecycleOwner) {
        isInForeground = true
        backgroundWatch?.cancel()
        mainScope.launch {
            if (settings.load().autoStart) repository.start()
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        isInForeground = false
        castController.onBackgrounded()
        if (isBackgroundAudioActive()) {
            Log.i(TAG, "Backgrounded with music playing; keeping receiver available")
            backgroundWatch?.cancel()
            backgroundWatch = mainScope.launch {
                castController.state.first { !it.isActive || it.current?.kind != MediaKind.AUDIO }
                if (!isInForeground) repository.stop()
            }
        } else {
            repository.stop()
        }
    }

    private fun isBackgroundAudioActive(): Boolean {
        val s = castController.state.value
        return s.current?.kind == MediaKind.AUDIO &&
            s.playback.status in setOf(PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING, PlaybackStatus.LOADING)
    }

    private companion object {
        const val TAG = "ReceiverLifecycle"
    }
}
