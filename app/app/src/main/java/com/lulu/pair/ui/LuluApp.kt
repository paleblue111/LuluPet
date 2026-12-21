package com.lulu.pair.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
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
import androidx.compose.ui.unit.dp
import com.lulu.pair.data.Message
import com.lulu.pair.data.MemoryDraft
import com.lulu.pair.data.NestDraft

/** 顶层：配对页 / 聊天页二选一，设置页从聊天页推入。 */
@Composable
fun LuluApp(state: ChatUiState, vm: ChatViewModel) {
    val snack = remember { SnackbarHostState() }
    var settingsOpen by remember { mutableStateOf(false) }

    var nestOpen by remember(state.paired) { mutableStateOf(false) }
    var memoryOpen by remember(state.paired) { mutableStateOf(false) }
    var seed by remember(state.paired) { mutableStateOf<MemoryDraft?>(null) }
    fun openMemory(d: MemoryDraft?) {
        vm.clearMemoryDialog()
        seed = d
        memoryOpen = true
    }
    var selected by remember(state.paired) { mutableStateOf<Message?>(null) }
    var draft by remember(state.paired) { mutableStateOf<NestDraft?>(null) }

    state.error?.let { err ->
        LaunchedEffect(err) {
            snack.showSnackbar(err)
            vm.dismissError()
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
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
                    onUmbrella = vm::sendUmbrella,
                    onRequestLocation = vm::requestLocation,
                    onShareLocation = vm::shareLocation,
                    onSticker = vm::sendSticker,
                    onAnswer = vm::answer,
                    onOpenNest = { nestOpen = true },
                    onMessage = { selected = it },
                    onSource = vm::viewSource,
                    onSeen = { vm.nestCommand(it.action("seen")) },
                    onOpenSettings = { settingsOpen = true },
                )
            }
        }

        AnimatedVisibility(visible = settingsOpen && state.paired,
            enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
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

        AnimatedVisibility(visible = nestOpen && state.paired,
            enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
            NestScreen(state, vm, onClose = { nestOpen = false }, onEdit = { draft = it }, onMemory = ::openMemory)
        }
        if (memoryOpen && state.paired) {
            MemoryScreen(state, vm, seed, onClose = { vm.clearMemoryDialog(); memoryOpen = false; seed = null },
                onAsked = { memoryOpen = false; nestOpen = false; seed = null })
        }
        selected?.let { msg ->
            MessageActions(msg, state, vm, onClose = { selected = null }, onEdit = { selected = null; draft = it }, onMemory = {
                selected = null
                openMemory(MemoryDraft(title = msg.text.orEmpty(), sourceId = msg.id, subject = msg.from))
            })
        }
        draft?.let { d ->
            NestEditor(d, state, onClose = { draft = null }) { frame ->
                if (vm.nestCommand(frame)) { draft = null; nestOpen = true }
            }
        }
        state.results?.let { OriginalSheet(it, vm::viewSource, vm::closeResults) }

        SnackbarHost(snack, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .imePadding().padding(horizontal = 16.dp, vertical = 12.dp)) { data ->
            Snackbar(data, shape = MaterialTheme.shapes.medium)
        }
    }
}
