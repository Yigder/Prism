package com.prism.desktop

import kotlin.test.Test
import kotlin.test.assertTrue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

class ShellLayoutTest {
    @Test fun dockedPanesNeverOverlapAndReserveGutters() {
        for (width in 420..2560 step 20) for (sidebar in listOf(76f,240f,300f)) for (p in 0..20) for (q in 0..20) {
            val g=LargePanePolicy.shell(width.toFloat(),sidebar,p/20f,360f,q/20f,0f)
            assertTrue(g.center>=1f)
            assertTrue(g.centerStart>=g.left)
            assertTrue(g.centerEnd<=width-g.right+.001f)
            assertTrue(kotlin.math.abs(g.left+g.leftGap+g.center+g.rightGap+g.right-width)<.01f)
            assertTrue(g.leftGap in 0f..8f && g.rightGap in 0f..8f)
        }
    }
    @Test fun foregroundContrastForStandardAndArtworkTones() {
        val backgrounds=listOf(Color.Black,Color.White,Color(0xFF623A24),Color(0xFF1C1C1E),Color(0xFF353438),Color(0xFFF2F2F7),Color(0xFF757575))
        for(bg in backgrounds){
            val colors=desktopColors(bg)
            fun contrast(a:Color,b:Color):Float { val x=a.luminance();val y=b.luminance();return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f) }
            assertTrue(contrast(colors.onSurface,bg)>=4.5f)
            assertTrue(contrast(colors.onSurfaceVariant,bg)>=4.5f)
            assertTrue(contrast(colors.primary,bg)>=4.5f)
        }
    }
}
