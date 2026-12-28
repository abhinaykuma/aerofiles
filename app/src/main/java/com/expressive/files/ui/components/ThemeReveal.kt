package com.expressive.files.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal class ThemeReveal(
    val modifier: Modifier,
    val choose: (ThemeMode, Offset) -> Unit
)

// Only the Settings surface is recorded. No file or Vault layer is captured.
@Composable
internal fun rememberThemeReveal(mode: ThemeMode, applyMode: (ThemeMode) -> Unit): ThemeReveal {
    val current by rememberUpdatedState(mode)
    val systemDark = isSystemInDarkTheme()
    fun dark(value: ThemeMode) = value == ThemeMode.DARK || (value == ThemeMode.SYSTEM && systemDark)
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val progress = remember { Animatable(0f) }
    var old by remember { mutableStateOf<ImageBitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var topLeft by remember { mutableStateOf(Offset.Zero) }
    val circle = remember { Path() }
    val modifier = Modifier.onGloballyPositioned { topLeft = it.positionInRoot() }.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
        val snapshot = old ?: return@drawWithContent
        if (snapshot.width != size.width.toInt() || snapshot.height != size.height.toInt()) return@drawWithContent
        val radius = revealRadius(size.width, size.height, origin.x, origin.y)
        circle.reset()
        circle.addOval(Rect(origin, radius * progress.value.coerceIn(0f, 1f)))
        clipPath(circle, ClipOp.Difference) { drawImage(snapshot) }
    }
    return ThemeReveal(modifier) { next, center ->
        if (!busy && next != current) {
            if (dark(next) == dark(current) || layer.size.width.toLong() * layer.size.height !in 1L..4_500_000L) {
                applyMode(next)
            } else {
                busy = true
                scope.launch {
                    try {
                        origin = center - topLeft
                        progress.snapTo(0f)
                        old = try {
                            withTimeoutOrNull(350) { layer.toImageBitmap() }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            null
                        } catch (_: OutOfMemoryError) {
                            null
                        }
                        applyMode(next)
                        if (old != null && withTimeoutOrNull(1200) { snapshotFlow { current }.first { it == next } } != null) {
                            progress.animateTo(1f, MotionSpecs.effectsSpring(0.001f))
                        }
                    } finally {
                        old = null
                        busy = false
                    }
                }
            }
        }
    }
}
