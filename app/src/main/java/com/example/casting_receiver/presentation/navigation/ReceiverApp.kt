package com.example.casting_receiver.presentation.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.casting_receiver.presentation.home.HomeScreen
import com.example.casting_receiver.presentation.home.HomeViewModel
import com.example.casting_receiver.presentation.player.PlayerScreen
import com.example.casting_receiver.presentation.settings.SettingsScreen
import org.koin.androidx.compose.koinViewModel

enum class Destination { HOME, SETTINGS, PLAYER }

@Composable
fun ReceiverApp(onRequestPermission: () -> Unit) {
    val homeViewModel: HomeViewModel = koinViewModel()
    val playerVisible by homeViewModel.playerVisible.collectAsStateWithLifecycle()
    var destination by rememberSaveable { mutableStateOf(Destination.HOME) }
    val target = if (playerVisible) Destination.PLAYER else destination

    AnimatedContent(
        targetState = target,
        transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(250)) },
        label = "nav",
    ) { screen ->
        when (screen) {
            Destination.HOME -> HomeScreen(
                viewModel = homeViewModel,
                onOpenSettings = { destination = Destination.SETTINGS },
                onRequestPermission = onRequestPermission,
            )
            Destination.SETTINGS -> SettingsScreen(viewModel = koinViewModel(), onBack = { destination = Destination.HOME })
            Destination.PLAYER -> PlayerScreen(viewModel = koinViewModel())
        }
    }
}
