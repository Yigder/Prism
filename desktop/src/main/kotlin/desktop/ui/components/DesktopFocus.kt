package desktop.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScrollModifierNode
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.findNearestAncestor
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Draws a visible high-contrast 2dp keyboard focus ring whenever this composable has focus (B51).
 * Keeps keyboard Tab/Shift+Tab navigation clearly visible across chrome and custom controls.
 */
fun Modifier.desktopFocusRing(
    shape: Shape = RoundedCornerShape(8.dp),
    color: Color? = null,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val ringColor = color ?: MaterialTheme.colorScheme.primary
    this
        .onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(2.dp, ringColor, shape) else Modifier)
}

/**
 * Attaches button role and screen-reader [label] to a custom clickable icon container so Windows
 * screen readers (via Java Access Bridge) announce the button's name and role cleanly (B51).
 */
fun Modifier.accessibleButtonSemantics(label: String): Modifier = semantics(mergeDescendants = true) {
    role = Role.Button
    contentDescription = label
}

// Keep the shell's focus target in place when a controller connects or disconnects.
internal fun Modifier.navigationFocus(enabled: Boolean): Modifier = this then NavigationFocus(enabled)

private data class NavigationFocus(val enabled: Boolean) : ModifierNodeElement<NavigationFocusNode>() {
    override fun create() = NavigationFocusNode(enabled)
    override fun update(node: NavigationFocusNode) { node.enabled = enabled }
}

/** Bound the shell's outline to the visible pane without adding a focus stop or focus group. */
internal fun Modifier.navigationViewport(): Modifier = this then NavigationViewport

private data object NavigationViewport : ModifierNodeElement<NavigationViewportNode>() {
    override fun create() = NavigationViewportNode()
    override fun update(node: NavigationViewportNode) = Unit
}

private class NavigationViewportNode : Modifier.Node(), FocusEventModifierNode {
    override fun onFocusEvent(focusState: FocusState) = reportFocus(focusState.hasFocus)
    override fun onDetach() = reportFocus(false)

    private fun reportFocus(hasFocus: Boolean) {
        val shell = findNearestAncestor(NavigationFocusNode::class) as? NavigationFocusNode ?: return
        if (hasFocus) shell.viewport = this
        else if (shell.viewport === this) shell.viewport = null
    }
}

/** Desktop Compose handles Tab. Supply spatial navigation for arrows the focused control didn't use. */
private class NavigationFocusNode(enabled: Boolean) : DelegatingNode(), DrawModifierNode, KeyInputModifierNode,
    CompositionLocalConsumerModifierNode, PointerInputModifierNode, TraversableNode, NestedScrollConnection {
    override val traverseKey: Any get() = NavigationFocusNode::class
    var viewport: NavigationViewportNode? = null
    private val focus = delegate(FocusTargetModifierNode())
    private var navigating = false
    var enabled = enabled
        set(value) {
            field = value
            if (!value) navigating = false
        }

    init {
        delegate(nestedScrollModifierNode(this, dispatcher = null))
    }

    // The focused card can keep moving in a child layer after the last key event. Re-read its
    // bounds at draw time for every scroll step, without consuming any of that scroll.
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (navigating && consumed != Offset.Zero) invalidateDraw()
        return Offset.Zero
    }

    private fun focusRect(strokeWidth: Float): Rect? {
        if (focus.focusState.isFocused) return null
        val rect = focus.getFocusedRect() ?: return null
        // getFocusedRect ignores ancestor clipping while the item scrolls into view.
        val pane = viewport?.takeIf { it.isAttached } ?: return rect
        val bounds = requireLayoutCoordinates().localBoundingBoxOf(pane.requireLayoutCoordinates())
        // Search and card labels start at the very edge of their focus target. Leave the text clear.
        return rect.inflate(strokeWidth).intersect(bounds).takeUnless { it.isEmpty }
    }

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        if (enabled && event.key == Key.Tab) navigating = true
        if (navigating) invalidateDraw()
        return false
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!enabled || event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed) return false
        val direction = when (event.key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            else -> return false
        }
        navigating = true
        invalidateDraw()
        // Enter the shell first. A directional search from the shell itself would only look for siblings.
        currentValueOf(LocalFocusManager).moveFocus(if (focus.focusState.isFocused) FocusDirection.Enter else direction)
        return true
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (navigating && pointerEvent.type == PointerEventType.Press) {
            navigating = false
            invalidateDraw()
        }
    }

    override fun onCancelPointerInput() = Unit

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!navigating) return
        val strokeWidth = 5.dp.toPx()
        val rect = focusRect(strokeWidth)?.deflate(strokeWidth / 2)?.takeUnless { it.isEmpty } ?: return
        val corner = CornerRadius(8.dp.toPx())
        drawRoundRect(Color.Black, rect.topLeft, rect.size, corner, style = Stroke(strokeWidth))
        drawRoundRect(Color.White, rect.topLeft, rect.size, corner, style = Stroke(3.dp.toPx()))
    }
}
