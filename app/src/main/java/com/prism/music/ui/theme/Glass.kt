package com.prism.music.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prism.music.data.prefs.GlassKind
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass

/** The backdrop that glass surfaces in the current subtree refract. */
val LocalHazeState = compositionLocalOf<HazeState?> { null }

internal enum class GlassPath { LIQUID, FROSTED, SOLID }

/** Android 12: the first with real blur. */
private const val BLUR_SDK = 31

/**
 * How [GlassSurface] draws: Liquid Glass and Frosted need something behind to sample ([haze]) and Android 12's blur.
 * Without blur, Clear glass showed everything behind it sharp, so below Android 12 there's no glass: the surface is
 * solid (1.8.1.1), and nothing behind it needs copying ([glassSamplesThePage]).
 */
internal fun glassPath(sdk: Int, liquid: Boolean, frosted: Boolean, haze: Boolean, refract: Boolean = true): GlassPath = when {
    !haze || sdk < BLUR_SDK -> GlassPath.SOLID
    liquid && refract -> GlassPath.LIQUID
    liquid || frosted -> GlassPath.FROSTED
    else -> GlassPath.SOLID
}

/**
 * Whether anything will draw glass, which is the only reason to copy the whole page into a layer on every change of it
 * (hazeSource). With glass off (Performance mode: #343) or below Android 12 that was work for nothing.
 */
internal fun glassSamplesThePage(sdk: Int, liquid: Boolean, frosted: Boolean): Boolean = sdk >= BLUR_SDK && (liquid || frosted)

/**
 * The page as glass copies it ([on]: [glassSamplesThePage]), on the theme's [background]. The tab bar and the mini player
 * lay a blurred copy of the page over the page itself, so wherever the copy is see-through the page shows through them
 * sharp. With Pure black (no Ambient frost) or Frosted pages off, a page with the Default background draws none of its
 * own: the screen's black was behind the copy, not in it, and on Home the rows' text read through both bars with no blur
 * at all, only the glass's veil over it (1.8.7, the Minimal Look on a Galaxy A16). The screen has the same color behind
 * the page, so the page itself looks as before; only the glass's copy changes.
 */
internal fun Modifier.glassSource(haze: HazeState, on: Boolean, background: Color): Modifier =
    if (on) hazeSource(haze).background(background) else this

/**
 * Whether the tab bar and mini player sit wholly behind the keyboard, so nobody can see them. Their glass cost a Galaxy
 * A16's GPU about 10 ms of every frame there, for each letter typed (#355). A floating keyboard takes no room ([keyboardPx] 0).
 */
internal fun hiddenByKeyboard(keyboardPx: Int, heightPx: Float): Boolean = keyboardPx > 0 && keyboardPx >= heightPx

/**
 * What Regular and Clear are set to (Haze 2.0.1's own styles, read from its code). Regular: a 20-25 dp blur and a veil of 22%
 * black (55% white in light mode). Clear: a 1.25 dp blur, 18% black (17% white), stronger bending at the edges and a
 * brighter rim. Haze chooses between its dark and light values from the phone's dark mode, not from Prism's theme, so
 * [glassValues] gives it Prism's when the two differ.
 *
 * And what they looked like (#252, on a Galaxy A16 with Android 16 and an Android 13 emulator): behind Regular colors spread
 * further the higher the radius, but small things like text stayed a faint sharp outline at every radius from 6 to 40 dp.
 * Behind Clear colors kept their edges and small things softened. Both let a title be read through a bar (#429): since 1.8.4
 * a bar's body is [liquidOptics], which says why Regular kept that outline.
 */
internal data class GlassValues(
    val specular: Float, val edgeShadow: Float, val ambient: Float, val contrast: Float, val whitePoint: Float, val chroma: Float,
)

internal fun glassValues(dark: Boolean, clear: Boolean): GlassValues {
    val e = GlassMaterialPolicy.edges(dark, clear)
    return when {
        clear && dark -> GlassValues(e.specular, e.shadow, e.ambient, .12f, -.18f, 1f)
        clear -> GlassValues(e.specular, e.shadow, e.ambient, .08f, .17f, 1.05f)
        dark -> GlassValues(e.specular, e.shadow, e.ambient, .08f, -.22f, 1.1f)
        else -> GlassValues(e.specular, e.shadow, e.ambient, 0f, .55f, 1.5f)
    }
}

/**
 * Frosted Glass's blur, in dp; [thin] is Liquid Glass · Clear on a flat bar: shapes and colors keep their places, text
 * can't be read (6 dp until #429).
 */
internal fun frostedBlurDp(blur: Float, thin: Boolean): Float = GlassMaterialPolicy.blurRadius(if (thin) 8f else 28f, blur)

/**
 * What's behind Frosted Glass is sampled at half size (Haze's own default is 0.79) on its usual blur: at 28 dp the two look the
 * same, and an A16's graphics chip does up to a sixth less for each frame on a playlist (Home: a little). A [thin] frost keeps
 * what's behind it nearly sharp, so it keeps the finer sampling.
 */
internal fun frostedInput(thin: Boolean): dev.chrisbanes.haze.HazePerformanceMode =
    if (thin) dev.chrisbanes.haze.HazePerformanceMode.Default else dev.chrisbanes.haze.HazePerformanceMode.Performance

/** Frosted Glass's own veil at the Frost slider's [frost] (1 = 0.55 dark, 0.62 light, as it has always been). */
internal fun frostedWash(dark: Boolean, frost: Float, thin: Boolean): Float =
    ((if (thin) (if (dark) 0.24f else 0.30f) else if (dark) 0.55f else 0.62f) * frost).coerceAtMost(0.95f)

/** Liquid Glass's veil toward black or white at the Frost slider's [frost]. */
internal fun liquidWhitePoint(dark: Boolean, clear: Boolean, frost: Float): Float =
    (glassValues(dark, clear).whitePoint * frost).coerceIn(-0.95f, 0.95f)

/**
 * Prism's own tint over Liquid Glass · Clear. None in dark mode since 1.8.2: 12% black over Clear's 18% made it darker than
 * Regular's 22%, so over a soft background the two came out about the same (#252).
 */
internal fun clearTint(dark: Boolean, frost: Float): Color =
    if (dark) Color.Transparent else Color.White.copy(alpha = (0.10f * frost).coerceAtMost(0.9f))

/** A slider's value, landing on Prism's own 100% when it's let go close to it. */
internal fun glassSnap(v: Float): Float = if (kotlin.math.abs(v - 1f) < 0.04f) 1f else v

/** Full range, including zero additional blur. Refraction, depth and tint do not depend on the blur slider. */

/**
 * A surface that renders as refractive Liquid Glass when enabled in
 * Appearance settings, or as a soft translucent card otherwise.
 *
 * @param onMedia true for glass sitting over artwork/video (uses lighter, clearer optics)
 */
internal val LocalTabletOpticalMask = androidx.compose.runtime.compositionLocalOf { false }

@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    tint: Color = Color.Unspecified,
    onMedia: Boolean = false,
    elevation: Dp = 10.dp,
    /**
     * The surface is part of a page (inside the NavHost, which is the haze source itself). Haze can't draw glass
     * that samples its own source, so the search box came out with no background at all with Liquid or Frosted
     * Glass on (issue #5): in a page it's frosted with the page's own fill instead.
     */
    inPage: Boolean = false,
    /**
     * False for flat, edge-to-edge bars (the docked tab bar): frosted even with Liquid Glass on. As a lens it bent
     * everything behind it across the tabs and showed its edges at the screen's sides (#273, 1.7.9.3).
     */
    refract: Boolean = true,
    navigationLens: Boolean = false,
    adaptive: Boolean = false,
    lensVisibility: Float = 1f,
    content: @Composable BoxScope.() -> Unit,
) {
    val settings = LocalAppSettings.current
    val tabletOpticalMask = LocalTabletOpticalMask.current
    val haze = LocalHazeState.current.takeUnless { inPage }
    val systemDark = LocalIsDark.current
    val adaptiveBackdrop = LocalGlassBackdrop.current ?: MaterialTheme.colorScheme.background
    val inheritedDark = LocalAdaptiveGlassDark.current
    val rootTone = LocalRootAppearance.current?.tone
    val dark = if (adaptive) rootTone?.let { it.value >= .5f } ?: inheritedDark ?: adaptiveGlassDark(adaptiveBackdrop) else systemDark
    // External shadow is a separate draw operation, outside Haze and its authoritative mask.
    // A lens/flat bar/explicitly zero-elevation nested control must not stack a second shadow.
    val shadowStrength = settings.view.glass.shadow
    val shadowTone = if (adaptive) rootTone?.value ?: (if (dark) 1f else 0f) else if (dark) 1f else 0f
    val externalAlpha = GlassMaterialPolicy.shadowAlpha(shadowStrength, shadowTone)
    val surfaceBounds = if (navigationLens || elevation <= 0.dp || !refract) modifier else modifier.dropShadow(
        shape, Shadow(radius = GlassMaterialPolicy.SHADOW_RADIUS_DP.dp, color = Color.Black.copy(alpha = externalAlpha),
            offset = DpOffset(0.dp, GlassMaterialPolicy.SHADOW_OFFSET_DP.dp), spread = 0.dp),
    )
    val input = remember(haze, adaptive) {
        if (adaptive && haze != null) HazeInput.Sources(state = haze, retention = HazeSourceRetention.ClearWhenUnavailable)
        else HazeInput.Backdrop(haze)
    }
    val contentWithInk: @Composable BoxScope.() -> Unit = {
        val boxScope = this
        if (adaptive) androidx.compose.runtime.CompositionLocalProvider(LocalAdaptiveGlassDark provides dark) {
            AdaptiveGlassContent(adaptiveBackdrop) { content(boxScope) }
        } else content(boxScope)
    }
    if (inPage && !adaptive && com.prism.music.ui.components.LocalFrosted.current) {
        Box(
            surfaceBounds
                .clip(shape)
                .background(if (tint.isSpecified) tint else if (onMedia) Color.Black.copy(alpha = 0.35f) else com.prism.music.ui.components.frostFill(1.4f))
                .rim(Color.White.copy(alpha = if (dark || onMedia) 0.18f else 0.6f), Color.White.copy(alpha = 0.03f), shape, all = refract),
            content = contentWithInk,
        )
    } else if (glassPath(android.os.Build.VERSION.SDK_INT, settings.liquidGlass, settings.frostedGlass, haze != null, refract) == GlassPath.LIQUID) {
        val clear = onMedia || settings.glassKind == GlassKind.CLEAR
        val look = settings.view.glass
        // Haze 2.2 observes State reads in remembered style programs. Animated tone is root-owned,
        // not a per-control animation or a new GlassStyle on every frame.
        val localTone = androidx.compose.runtime.rememberUpdatedState(if (dark) 1f else 0f)
        val toneState = if (adaptive) rootTone ?: localTone else localTone
        val lookState = androidx.compose.runtime.rememberUpdatedState(look)
        val lensState = androidx.compose.runtime.rememberUpdatedState(lensVisibility)
        val tintState = androidx.compose.runtime.rememberUpdatedState(tint)
        val style = remember(shape, clear, onMedia, navigationLens, adaptive, toneState) {
            val baseStyle = if (clear) GlassStyle.clear else GlassStyle.regular
            baseStyle.then {
                shape(shape)
                val look = lookState.value
                val tone = toneState.value.coerceIn(0f, 1f)
                val light = glassValues(false, clear)
                val night = glassValues(true, clear)
                val lightEdge = GlassMaterialPolicy.edges(false, clear)
                val darkEdge = GlassMaterialPolicy.edges(true, clear)
                fun blend(a: Float, b: Float) = a + (b - a) * tone
                val lens = if (navigationLens) GlassMaterialPolicy.unit(lensState.value, 1f) else 0f
                // One native rim and one directional outline. No extra border around the refractive layer.
                edgeSoftness(1.2.dp)
                lightPosition(androidx.compose.ui.BiasAlignment(-.25f, -.65f))
                edgeOutline(Color.Black.copy(alpha = if (navigationLens) 0f else blend(lightEdge.outline, darkEdge.outline)),
                    if (navigationLens) 0.dp else .55.dp, blend(lightEdge.outlineEnds, darkEdge.outlineEnds))
                rimHighlight(GlassMaterialPolicy.calibratedHighlight(blend(lightEdge.rim, darkEdge.rim), look.highlights) * (if (navigationLens) .45f * lens else 1f),
                    1.dp, blend(lightEdge.sides, darkEdge.sides))
                specularIntensity(GlassMaterialPolicy.calibratedHighlight(blend(lightEdge.specular, darkEdge.specular) * (if (navigationLens) .52f else 1f), look.highlights))
                edgeShadow(Color.Black.copy(alpha = blend(lightEdge.shadow, darkEdge.shadow) * (if (navigationLens) .40f else 1f)))
                ambientResponse(blend(lightEdge.ambient, darkEdge.ambient))
                contrast(blend(light.contrast, night.contrast))
                whitePoint(blend(light.whitePoint, night.whitePoint))
                chromaMultiplier(if (adaptive) 1f else blend(light.chroma, night.chroma))
                if (adaptive) {
                    // Lift dark glass off pure black with a neutral charcoal veil, not a black tint.
                    // The optical source, masks and live refraction stay identical to Build 4.
                    val wash = GlassMaterialPolicy.unit(look.wash, com.prism.music.data.prefs.PrismGlassDefaults.WASH)
                    val white = blend(light.whitePoint, night.whitePoint) * look.frost
                    whitePoint((white * (1f - wash * .45f)).coerceIn(-.95f, .95f))
                    val baseVeil = androidx.compose.ui.graphics.lerp(Color(0xFFF2F2F7), Color(0xFF525254), tone)
                    val selectedVeil = androidx.compose.ui.graphics.lerp(Color(0xFFC6C6CA), Color(0xFF101012), tone)
                    val veil = androidx.compose.ui.graphics.lerp(baseVeil, selectedVeil, lens)
                    val baseAlpha = GlassMaterialPolicy.washAlpha(wash, false)
                    val selectedAlpha = GlassMaterialPolicy.washAlpha(wash, true)
                    tint(veil.copy(alpha = baseAlpha + (selectedAlpha - baseAlpha) * lens))
                    chromaMultiplier(1f - .18f * wash)
                }
                else if (tintState.value.isSpecified) tint(tintState.value)
                else if (onMedia) tint(Color.Black.copy(alpha = .12f))
                else {
                    if (clear) clearTint(tone >= .5f, look.frost).let { if (it.alpha > 0f) tint(it) }
                    whitePoint(liquidWhitePoint(tone >= .5f, clear, look.frost))
                }
                // Floating chrome never switches diffusion preset as its bounds morph.
                val baseOptics = liquidOptics(clear, look.blur).let {
                    if (adaptive && !clear) it.copy(blurRadius = OpticalSizeValue.Fixed(GlassMaterialPolicy.blurRadius(24f, look.blur).dp)) else it
                }
                optics(if (navigationLens) baseOptics.copy(
                    refractionStrength = baseOptics.refractionStrength + (.38f - baseOptics.refractionStrength) * lens,
                    refractionDisplacement = baseOptics.refractionDisplacement + (18.dp - baseOptics.refractionDisplacement) * lens,
                    refractionDetailIntensity = baseOptics.refractionDetailIntensity + (.38f - baseOptics.refractionDetailIntensity) * lens,
                ) else baseOptics)
            }
        }
        val surfaceModifier = surfaceBounds

        if (adaptive) Box(surfaceModifier, propagateMinConstraints = true) {
            // Optical layer has no interactive descendants. Ripple redraws don't invalidate its content.
            Box(Modifier.matchParentSize()
                // Mask only shader output, not the external shadow or the parent lens overshoot.
                .then(if (tabletOpticalMask) Modifier.clip(shape) else Modifier)
                .hazeGlass(input = input, style = style))
            Box(Modifier.clip(shape), propagateMinConstraints = true, content = contentWithInk)
        } else Box(surfaceModifier.hazeGlass(input = input, style = style).clip(shape), content = contentWithInk)
    } else if (glassPath(android.os.Build.VERSION.SDK_INT, settings.liquidGlass, settings.frostedGlass, haze != null, refract) == GlassPath.FROSTED) {
        val scheme = MaterialTheme.colorScheme
        val look = settings.view.glass
        // Liquid Glass reaches this path only on a flat bar (the docked tab bar). Regular and Clear drew exactly the same
        // here, so on that bar there was nothing to tell them apart (#252): Clear's is a thin frost.
        val thin = settings.liquidGlass && settings.glassKind == GlassKind.CLEAR
        val wash = when {
            adaptive -> (if (dark) androidx.compose.ui.graphics.lerp(Color.Black, Color(0xFF525254), look.wash) else Color.White).copy(alpha = frostedWash(dark, look.frost, thin))
            tint.isSpecified -> tint
            onMedia -> Color.Black.copy(alpha = 0.28f)
            else -> scheme.surfaceContainerHigh.copy(alpha = frostedWash(dark, look.frost, thin))
        }
        val blurDp = frostedBlurDp(look.blur, thin)
        val style = remember(wash, blurDp) {
            HazeBlurStyle {
                blurRadius(blurDp.dp)
                noiseFactor(0f)
                colorEffects(listOf(HazeColorEffect.tint(wash)))
            }
        }
        Box(
            surfaceBounds
                .clip(shape)
                .hazeBlur(input = input, style = style, performanceMode = frostedInput(thin))
                .rim(Color.White.copy(alpha = if (dark || onMedia) 0.18f else 0.55f), Color.White.copy(alpha = 0.03f), shape, all = refract),
            content = contentWithInk,
        )
    } else {
        val scheme = MaterialTheme.colorScheme
        // Opaque: with no glass, rows scrolling under the mini player read through even a 3% see-through fill.
        // Glass asked for where there's no blur (Android 11 or older): a see-through tint thick enough to read over.
        val noBlur = android.os.Build.VERSION.SDK_INT < BLUR_SDK && (settings.liquidGlass || settings.frostedGlass)
        val fill = if (adaptive) (if (dark) Color(0xFF292929) else Color(0xFFF1F1F1)) else if (onMedia) Color.Black.copy(alpha = if (noBlur) 0.55f else 0.35f) else scheme.surfaceContainerHigh
        Box(
            surfaceBounds
                .clip(shape)
                .background(if (!adaptive && tint.isSpecified) (if (noBlur) tint.copy(alpha = tint.alpha.coerceAtLeast(0.88f)) else tint) else fill)
                .rim(Color.White.copy(alpha = if (dark || onMedia) 0.16f else 0.6f), Color.White.copy(alpha = 0.02f), shape, all = refract),
            content = contentWithInk,
        )
    }
}

/**
 * The glass's lit edge: brightest at the top ([top]), fading to [bottom] down its sides. Not [all] (a flat bar from one
 * side of the screen to the other, the docked tab bar), only the top edge's hairline: down the screen's sides the edge
 * showed as two bright lines (#290).
 */
private fun Modifier.rim(top: Color, bottom: Color, shape: RoundedCornerShape, all: Boolean): Modifier =
    if (all) border(0.4.dp, Brush.verticalGradient(listOf(top.copy(alpha = top.alpha * .30f), Color.Transparent, Color.Transparent)), shape)
    else drawWithContent {
        drawContent()
        drawLine(top, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), 0.6.dp.toPx())
    }
