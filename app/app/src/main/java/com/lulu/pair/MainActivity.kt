package com.lulu.pair

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lulu.pair.ui.LuluApp
import com.lulu.pair.ui.ChatViewModel
import com.lulu.pair.ui.theme.LuluTheme

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LuluTheme {
                val state by vm.state.collectAsStateWithLifecycle()
                LuluApp(state = state, vm = vm)
            }
        }
    }
}
