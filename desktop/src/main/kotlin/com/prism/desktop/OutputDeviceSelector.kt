package com.prism.desktop

import androidx.compose.material3.*
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import com.prism.desktop.audio.NativeAudio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun OutputDeviceSelector(store: DesktopStore, player: DesktopPlayerConnection) {
    var selected by remember { mutableStateOf(store.get("audioOutputId")) }
    var open by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    var unavailable by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) {
            val endpoints = withContext(Dispatchers.IO) { NativeAudio.devices() }
            unavailable = endpoints == null
            devices = endpoints.orEmpty().asList().chunked(2).map { it[0] to it[1] }
        }
    }
    val choices = listOf("" to "Windows default") + devices
    Box {
        TextButton(onClick = { open = true }) {
            Text("Audio output · " + (choices.find { it.first == selected }?.second ?: store.get("audioOutputName")))
        }
        DropdownMenu(open, { open = false }) {
            if (unavailable) DropdownMenuItem(text = { Text("Device list unavailable") }, onClick = {}, enabled = false)
            choices.forEach { (id, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    selected = id
                    store.set("audioOutputId", id)
                    store.set("audioOutputName", name)
                    player.selectOutput(id)
                    open = false
                })
            }
        }
    }
}
