package com.lulu.pair.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** 顶层：配对页 / 聊天页二选一，设置页从聊天页推入。 */
@Composable
fun LuluApp(state: ChatUiState, vm: ChatViewModel) {
    val snack = remember { SnackbarHostState() }
    var settingsOpen by remember { mutableStateOf(false) }

    state.error?.let { err ->
        LaunchedEffect(err) {
            snack.showSnackbar(err)
            vm.dismissError()
        }
    }

    Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = state.paired,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "pair",
        ) { paired ->
            if (!paired) {
                PairScreen(
                    initialUrl = "",
                    onPair = { url, code, seat -> vm.pair(url, code, seat) },
                )
            } else {
                ChatScreen(
                    state = state,
                    onInput = vm::setInput,
                    onSend = vm::send,
                    onAiToggle = vm::toggleAiMode,
                    onHeart = vm::sendHeart,
                    onRequestLocation = vm::requestLocation,
                    onShareLocation = vm::shareLocation,
                    onSticker = vm::sendSticker,
                    onAnswer = vm::answer,
                    onOpenSettings = { settingsOpen = true },
                )
            }
        }

        if (settingsOpen) {
            SettingsScreen(
                state = state,
                onClose = { settingsOpen = false },
                onAiEnabled = vm::setAiEnabled,
                onUnpair = {
                    settingsOpen = false
                    vm.unpair()
                },
            )
        }

        SnackbarHost(snack, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
    }
}
