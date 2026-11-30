package com.example.casting_receiver.media.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.casting_receiver.app.MainActivity
import com.example.casting_receiver.media.controller.CastController
import com.example.casting_receiver.media.controller.PlaybackServiceStarter
import com.example.casting_receiver.media.player.MediaPlayerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject


class ReceiverPlaybackService : MediaSessionService() {

    private val playerManager: MediaPlayerManager by inject()
    private val castController: CastController by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        scope.launch { playerManager.player.collect(::attachPlayer) }
        scope.launch {
            castController.state.map { it.isActive }.distinctUntilChanged().collect { active ->
                if (!active) {
                    Log.i(TAG, "Cast session ended; stopping service")
                    releaseSession()
                    stopSelf()
                }
            }
        }
    }

    private fun attachPlayer(player: Player?) {
        val current = session
        when {
            player == null -> releaseSession()
            current == null -> {
                val activityIntent = PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session = MediaSession.Builder(this, player)
                    .setSessionActivity(activityIntent)
                    .build()
                    .also(::addSession)
            }
            current.player !== player -> current.player = player
        }
    }

    private fun releaseSession() {
        session?.let {
            removeSession(it)
            it.release()
        }
        session = null
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        castController.stop()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        releaseSession()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "PlaybackService"
    }
}

class AndroidPlaybackServiceStarter(private val context: Context) : PlaybackServiceStarter {
    override fun ensureStarted() {
        try {
            context.startService(Intent(context, ReceiverPlaybackService::class.java))
        } catch (e: IllegalStateException) {
            Log.w("PlaybackService", "Could not start playback service: ${e.message}")
        }
    }
}
