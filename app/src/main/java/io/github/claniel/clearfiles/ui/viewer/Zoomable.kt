package io.github.claniel.clearfiles.ui.viewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

/** Zoom and pan of one picture or page. Scale 1 means "fits the screen". */
@Stable
class ZoomState(private val maxScale: Float = 6f) {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    internal var size = IntSize.Zero

    val isZoomed: Boolean get() = scale > 1.01f

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    private fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1) / 2f
        val maxY = size.height * (s - 1) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    /** Zooms by [zoom] keeping the point under [centroid] still, then moves by [pan]. */
    fun transform(centroid: Offset, pan: Offset, zoom: Float) {
        val newScale = (scale * zoom).coerceIn(1f, maxScale)
        val center = Offset(size.width / 2f, size.height / 2f)
        val c = centroid - center
        val newOffset = c - (c - offset) * (newScale / scale) + pan
        scale = newScale
        offset = if (newScale <= 1f) Offset.Zero else clamp(newOffset, newScale)
    }

    /** Double tap: zoom in on the tapped spot, or back out. */
    fun toggle(at: Offset, target: Float = 2.5f) {
        if (isZoomed) {
            reset()
        } else {
            transform(at, Offset.Zero, target / scale)
        }
    }

    /** Pans by [delta] and returns the part that could not be used because an edge was reached. */
    fun panBy(delta: Offset): Offset {
        val wanted = offset + delta
        val clamped = clamp(wanted, scale)
        offset = clamped
        return wanted - clamped
    }
}

/**
 * Pinch to zoom, drag to pan while zoomed, double tap to zoom. When not zoomed, one finger
 * drags are left alone, so a pager or list underneath can still swipe and scroll.
 */
fun Modifier.zoomable(
    state: ZoomState,
    onTap: (() -> Unit)? = null,
    /** When set, vertical drags while zoomed go here (used to scroll a list of PDF pages). */
    onVerticalOverflow: ((Float) -> Unit)? = null,
): Modifier = this
    .onSizeChanged { state.size = it }
    .pointerInput(state) {
        detectTapGestures(
            onTap = { onTap?.invoke() },
            onDoubleTap = { state.toggle(it) },
        )
    }
    .pointerInput(state) {
        awaitEachGesture {
            // The Initial pass runs before lists and pagers see the event, so a pinch (or a drag
            // while zoomed) is taken here and does not also scroll or swipe what is underneath.
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val fingers = event.changes.count { it.pressed }
                if (fingers >= 2 || state.isZoomed) {
                    val zoom = event.calculateZoom()
                    val pan = event.calculatePan()
                    val centroid = event.calculateCentroid(useCurrent = true)
                    if (fingers >= 2) {
                        state.transform(centroid, pan, zoom)
                    } else {
                        val left = state.panBy(pan)
                        if (onVerticalOverflow != null && left.y != 0f) onVerticalOverflow(left.y)
                    }
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }

fun Modifier.zoomGraphics(state: ZoomState): Modifier = graphicsLayer {
    scaleX = state.scale
    scaleY = state.scale
    translationX = state.offset.x
    translationY = state.offset.y
}
