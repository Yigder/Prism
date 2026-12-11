package com.prism.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Independent desktop environments: never inherit the outgoing page's content colour. */
internal fun desktopColors(background: Color): ColorScheme {
    val dark = background.luminance() < .179f
    val ink = if (dark) Color.White else Color.Black
    fun ratio(a: Color, b: Color): Float {
        val x = a.luminance(); val y = b.luminance()
        return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f)
    }
    fun readable(color: Color, against: Color, target: Float): Color {
        val endpoint = if (ratio(Color.White,against)>ratio(Color.Black,against)) Color.White else Color.Black
        for (i in 0..20) {
            val candidate=lerp(color,endpoint,i/20f)
            if(ratio(candidate,against)>=target) return candidate
        }
        return endpoint
    }
    val secondary=readable(lerp(ink,background,.24f),background,4.5f)
    val accent=readable(Color(0xFFFA4166),background,4.5f)
    val onAccent=if(ratio(Color.Black,accent)>=4.5f) Color.Black else Color.White
    val grouped=if(dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    return (if(dark) darkColorScheme() else lightColorScheme()).copy(
        background=background,onBackground=ink,surface=background,onSurface=ink,
        surfaceVariant=grouped,onSurfaceVariant=secondary,primary=accent,onPrimary=onAccent,
        surfaceTint=Color.Transparent,outline=lerp(ink,background,.48f),outlineVariant=lerp(ink,background,.84f),
        secondary=secondary,onSecondary=if(secondary.luminance()<.179f) Color.White else Color.Black
    )
}

@Composable internal fun DesktopEnvironment(background: Color, content:@Composable ()->Unit) {
    val colors=remember(background){desktopColors(background)}
    MaterialTheme(colorScheme=colors) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface, content=content)
    }
}

/** Transparent, accessible controls. Transport glyphs are vectors, not font symbols. */
@Composable internal fun DesktopControl(glyph:String,label:String,onClick:()->Unit,enabled:Boolean=true,size:Int=40,selected:Boolean=false) {
    val color=if(selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    IconButton(onClick=onClick,enabled=enabled,modifier=Modifier.size(size.dp).semantics { contentDescription=label }) {
        if(glyph in setOf("play","pause","previous","next")) {
            Canvas(Modifier.size((size*.48f).dp)) {
                val c=color.copy(alpha=if(enabled)1f else .38f)
                val w=this.size.width;val h=this.size.height
                fun triangle(x:Float,y:Float,width:Float,height:Float,reverse:Boolean=false) {
                    val p=Path().apply { if(reverse){moveTo(x+width,y);lineTo(x,y+height/2);lineTo(x+width,y+height)}else{moveTo(x,y);lineTo(x+width,y+height/2);lineTo(x,y+height)};close() }
                    drawPath(p,c)
                }
                when(glyph){
                    "play" -> triangle(w*.19f,h*.08f,w*.72f,h*.84f)
                    "pause" -> {drawRoundRect(c,Offset(w*.22f,h*.1f),Size(w*.18f,h*.8f),androidx.compose.ui.geometry.CornerRadius(w*.05f));drawRoundRect(c,Offset(w*.60f,h*.1f),Size(w*.18f,h*.8f),androidx.compose.ui.geometry.CornerRadius(w*.05f))}
                    "previous" -> {triangle(w*.08f,h*.15f,w*.43f,h*.7f,true);triangle(w*.48f,h*.15f,w*.43f,h*.7f,true)}
                    "next" -> {triangle(w*.08f,h*.15f,w*.43f,h*.7f);triangle(w*.48f,h*.15f,w*.43f,h*.7f)}
                }
            }
        } else Text(glyph,color=color.copy(alpha=if(enabled)1f else .38f),fontSize=(size*.51f).sp,fontWeight=FontWeight.Medium)
    }
}

/** Retain M3's keyboard, semantics and drag implementation; replace only the visual track/thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PlayerSlider(value:Float,onChange:(Float)->Unit,onFinished:()->Unit,range:ClosedFloatingPointRange<Float>,modifier:Modifier=Modifier,enabled:Boolean=true) {
    val ink=MaterialTheme.colorScheme.onSurface
    Slider(value=value.coerceIn(range.start,range.endInclusive),onValueChange=onChange,onValueChangeFinished=onFinished,valueRange=range,modifier=modifier.fillMaxWidth().height(32.dp),enabled=enabled,
        track={state -> Canvas(Modifier.fillMaxWidth().height(24.dp)) {
            val f=((state.value-range.start)/(range.endInclusive-range.start).coerceAtLeast(.001f)).coerceIn(0f,1f)
            val y=size.height/2f
            val rtl=layoutDirection==androidx.compose.ui.unit.LayoutDirection.Rtl
            val a=if(rtl)size.width else 0f;val b=if(rtl)0f else size.width
            drawLine(ink.copy(alpha=.23f),Offset(a,y),Offset(b,y),5.dp.toPx(),StrokeCap.Round)
            if(f>0f)drawLine(ink.copy(alpha=if(enabled).94f else .38f),Offset(a,y),Offset(a+(b-a)*f,y),5.dp.toPx(),StrokeCap.Round)
        }},thumb={Box(Modifier.size(12.dp).background(ink.copy(alpha=if(enabled)1f else .38f),CircleShape))})
}

/** Right-button context action only; primary clicks, scroll and resize retain their own handlers. */
@Composable internal fun Modifier.desktopContextAction(enabled:Boolean=true,onContext:()->Unit):Modifier {
    val callback by rememberUpdatedState(onContext)
    return if(!enabled) this else this.pointerInput(Unit) {
        awaitPointerEventScope {
            while(true) {
                val event=awaitPointerEvent()
                if(event.type==PointerEventType.Press && event.buttons.isSecondaryPressed) {
                    event.changes.forEach { it.consume() }
                    callback()
                }
            }
        }
    }
}
