package com.prism.music.ui

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.EnterExitState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.prism.music.data.model.*

internal data class CollectionOrigin(val sourceEntry: String, val route: String, val token: String)
internal data class CollectionLink(val sourceEntry: String, val token: String)
internal fun collectionRoute(item: BrowseItem): String? = when (item) {
    is ArtistItem -> Routes.artist(item.id)
    is AlbumItem -> Routes.album(item.id)
    is PlaylistItem -> if (item.isMix) null else Routes.playlist(item.id)
    else -> null
}
internal val LocalCollectionEntry = compositionLocalOf<String?> { null }
internal val LocalCollectionVisibility = compositionLocalOf<AnimatedContentScope?> { null }
@OptIn(ExperimentalSharedTransitionApi::class)
internal val LocalCollectionTransition = compositionLocalOf<SharedTransitionScope?> { null }

/** Each destination gets its own visibility scope and real back-stack identity. */
internal fun NavGraphBuilder.collectionComposable(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable (NavBackStackEntry) -> Unit,
) = composable(route, arguments) { entry ->
    CompositionLocalProvider(LocalCollectionEntry provides entry.id, LocalCollectionVisibility provides this) {
        content(entry)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.collectionArtworkMotion(sourceToken: String? = null, destination: Boolean = false): Modifier {
    val scope = LocalCollectionTransition.current ?: return this
    val visibility = LocalCollectionVisibility.current ?: return this
    val entry = LocalCollectionEntry.current ?: return this
    val nav = LocalNavigator.current
    val token = if (destination) nav.artworkLinks[entry]?.token else sourceToken?.let { "$entry:$it" }
    if (token == null) return this
    return with(scope) {
        this@collectionArtworkMotion.sharedBounds(
            sharedContentState = rememberSharedContentState(token),
            animatedVisibilityScope = visibility,
            enter = fadeIn(tween(300)), exit = fadeOut(tween(300)),
            boundsTransform = { _, _ -> tween(360) },
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
        )
    }
}

internal data class ArtworkOriginBinding(val token: String?, val open: () -> Unit)

@Composable
internal fun rememberArtworkOrigin(item: BrowseItem, onClick: () -> Unit): ArtworkOriginBinding {
    val entry = LocalCollectionEntry.current
    if (entry == null || collectionRoute(item) == null) return ArtworkOriginBinding(null, onClick)
    val navigator = LocalNavigator.current
    val token = androidx.compose.runtime.saveable.rememberSaveable(item.id) { java.util.UUID.randomUUID().toString() }
    return ArtworkOriginBinding(token) { navigator.withArtworkOrigin(item, "$entry:$token", onClick) }
}

/** Artwork is lifted above the page by sharedBounds. Lift only the overlapping foreground
 * while its matched artwork is in flight; use the same seekable visibility transition so
 * a held or cancelled predictive pop cannot hide the title before the artwork moves. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.collectionForegroundMotion(): Modifier {
    val scope = LocalCollectionTransition.current ?: return this
    val visibility = LocalCollectionVisibility.current ?: return this
    val entry = LocalCollectionEntry.current ?: return this
    if (LocalNavigator.current.artworkLinks[entry] == null) return this
    val alpha = visibility.transition.animateFloat(transitionSpec = {
        tween(360, easing = if (targetState == EnterExitState.PostExit) CubicBezierEasing(.65f, 0f, 1f, 1f)
            else CubicBezierEasing(0f, 0f, .35f, 1f))
    }, label = "collection foreground flight") { if (it == EnterExitState.Visible) 1f else 0f }
    return with(scope) {
        this@collectionForegroundMotion.renderInSharedTransitionScopeOverlay(zIndexInOverlay = 1f)
            .graphicsLayer { this.alpha = if (scope.isTransitionActive) alpha.value else 1f }
    }
}
