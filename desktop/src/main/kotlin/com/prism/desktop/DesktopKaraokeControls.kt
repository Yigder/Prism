package com.prism.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prism.desktop.audio.DesktopKaraoke
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Owned by the application, not by a transient settings/track action popup. */
internal class DesktopKaraokeController(private val worker:DesktopKaraoke,private val player:DesktopPlayerConnection,private val scope:CoroutineScope) {
    data class Ui(val key:String?=null,val busy:Boolean=false,val enabled:Boolean=false,val stage:String="",val progress:Float=0f,val level:Float=0f,val nextStatus:String="")
    private val mutable=MutableStateFlow(Ui());val state=mutable.asStateFlow()
    private var task:Job?=null
    @Volatile private var generation=0L
    private var staged: com.prism.desktop.audio.DesktopStemPair? = null

    fun trackChanged(key: String?) {
        if (mutable.value.key == key) return
        val prepared = staged
        val level = mutable.value.level
        if (prepared != null && prepared.key == key && player.enableKaraoke(prepared, level)) {
            staged = null
            mutable.value = Ui(key = key, enabled = true, stage = "Neural karaoke active", progress = 1f, level = level)
        } else {
            cancel()
            mutable.value = Ui(key = key, level = level)
        }
    }

    fun clearUpcoming() {
        staged = null
        player.clearNextStems()
        if (mutable.value.nextStatus.isNotEmpty()) mutable.value = mutable.value.copy(nextStatus = "")
    }

    suspend fun prepareNext(current: String, next: String) {
        clearUpcoming()
        if (next == current || !mutable.value.enabled) return
        val request = generation
        fun status(message: String) {
            if (generation == request && mutable.value.key == current)
                mutable.value = mutable.value.copy(nextStatus = message)
        }
        staged = null
        try {
            status("Preparing next track")
            val pair = worker.prepare(next) { _, _ -> }
            currentCoroutineContext().ensureActive()
            if (request == generation && player.stageNextStems(current, pair)) {
                staged = pair
                status("Next track ready")
            }
        } catch (cancel: CancellationException) {
            status("")
            throw cancel
        } catch (_: Exception) {
            status("Next track preparation unavailable")
        } catch (_: LinkageError) {
            status("Next track preparation unavailable")
        }
    }
    fun prepare(key:String){
        cancel();val g=++generation;mutable.value=Ui(key,true,stage="Preparing Sing",level=mutable.value.level)
        task=scope.launch{
            try{
                val pair=worker.prepare(key){stage,progress->if(g==generation)mutable.value=mutable.value.copy(stage=stage,progress=progress.coerceIn(0f,1f))}
                ensureActive()
                if(g==generation&&player.enableKaraoke(pair,mutable.value.level))mutable.value=mutable.value.copy(busy=false,enabled=true,stage="Neural karaoke active",progress=1f)
                else if(g==generation)mutable.value=mutable.value.copy(busy=false,stage="Track changed; stems cached")
            }catch(e:CancellationException){if(g==generation)mutable.value=mutable.value.copy(busy=false,stage="Cancelled");throw e}
            catch(e:Exception){if(g==generation)mutable.value=mutable.value.copy(busy=false,stage="Neural separation unavailable (${e.javaClass.simpleName})")}
            catch(e:LinkageError){if(g==generation)mutable.value=mutable.value.copy(busy=false,stage="ONNX native runtime could not load")}
        }
    }
    fun level(value:Float){val level=value.coerceIn(0f,1f);mutable.value=mutable.value.copy(level=level);player.karaokeLevel(level)}
    fun cancel(){staged=null;generation++;task?.cancel();task=null;player.disableKaraoke();mutable.value=mutable.value.copy(busy=false,enabled=false,stage="",nextStatus="")}
}

@Composable internal fun DesktopKaraokeControls(controller:DesktopKaraokeController,key:String?) {
    if(key==null)return
    val state by controller.state.collectAsState()
    Text("Sing · Neural karaoke",style=MaterialTheme.typography.titleMedium)
    Text("Separate vocals using Prism's original Spleeter model. First preparation downloads the verified model and prepares this track; playback continues while it works.",style=MaterialTheme.typography.bodySmall)
    if(state.busy){Row(verticalAlignment=Alignment.CenterVertically){LinearProgressIndicator(progress={state.progress},modifier=Modifier.weight(1f));TextButton(onClick=controller::cancel){Text("Cancel")}}}
    else if(state.enabled&&state.key==key)TextButton(onClick=controller::cancel){Text("Turn Sing off")}
    else Button(onClick={controller.prepare(key)}){Text("Prepare neural karaoke")}
    if(state.stage.isNotBlank())Text(state.stage,style=MaterialTheme.typography.bodySmall)
    if (state.enabled && state.nextStatus.isNotBlank()) Text(state.nextStatus, style = MaterialTheme.typography.bodySmall)
    Text("Vocals ${(state.level*100).toInt()}%")
    Slider(state.level,controller::level,enabled=!state.busy)
}
