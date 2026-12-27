package com.jarvis.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlin.math.min
import kotlin.math.sin

@Composable
fun JarvisOrb(
    state: OrbState,
    audioLevel: Float,
    contentDescription: String,
    modifier: Modifier = Modifier,
    pulseEnabled: Boolean = true
) {
    val palette = LocalJarvisPalette.current
    val points = remember { FibonacciSphere.generate(FibonacciSphere.DEFAULT_COUNT) }
    val currentState by rememberUpdatedState(state)
    val currentLevel by rememberUpdatedState(audioLevel.coerceIn(0f, 1f))
    val currentPulse by rememberUpdatedState(pulseEnabled)

    var rotY by remember { mutableFloatStateOf(0f) }
    var rotX by remember { mutableFloatStateOf(0.28f) }
    var phase by remember { mutableFloatStateOf(0f) }
    var smoothedLevel by remember { mutableFloatStateOf(0f) }
    var smoothedScale by remember { mutableFloatStateOf(1f) }
    var smoothedAlpha by remember { mutableFloatStateOf(0.42f) }

    LaunchedEffect(Unit) {
        var lastNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = now

            phase += dt
            val activeState = currentState
            val targetLevel = if (currentPulse) currentLevel else 0f
            val levelRate = (dt * 12f).coerceIn(0f, 1f)
            smoothedLevel += (targetLevel - smoothedLevel) * levelRate

            val ySpeed = when (activeState) {
                OrbState.STANDBY -> 0.16f
                OrbState.LISTENING -> 0.34f + smoothedLevel * 0.45f
                OrbState.THINKING -> 1.65f
                OrbState.SPEAKING -> 0.42f + smoothedLevel * 0.5f
            }
            rotY += ySpeed * dt
            rotX = 0.28f + sin(phase * 0.45f) * 0.08f

            val breath = if (currentPulse) sin(phase * 1.4f) * 0.025f else 0f
            val targetScale = when (activeState) {
                OrbState.STANDBY -> 1.0f + breath
                OrbState.LISTENING -> 1.0f + smoothedLevel * 0.26f
                OrbState.THINKING -> 0.72f + (if (currentPulse) sin(phase * 4.2f) * 0.03f else 0f)
                OrbState.SPEAKING -> 1.0f + smoothedLevel * 0.34f
            }
            val targetAlpha = when (activeState) {
                OrbState.STANDBY -> 0.42f
                OrbState.LISTENING -> 0.85f + smoothedLevel * 0.15f
                OrbState.THINKING -> 0.78f
                OrbState.SPEAKING -> 1.0f
            }

            val smoothRate = (dt * 8f).coerceIn(0f, 1f)
            smoothedScale += (targetScale - smoothedScale) * smoothRate
            smoothedAlpha += (targetAlpha - smoothedAlpha) * smoothRate
        }
    }

    val dotColor = palette.foreground
    val dotBuffer = remember(points.size) { arrayOfNulls<ProjectedDot>(points.size) }

    Canvas(
        modifier = modifier.semantics { this.contentDescription = contentDescription }
    ) {
        val baseRadius = min(size.width, size.height) * 0.34f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val minDotPx = 0.9.dp.toPx()
        val maxDotExtraPx = 2.6.dp.toPx()
        val speakBoost = if (currentState == OrbState.SPEAKING) 1f + smoothedLevel * 0.55f else 1f
        val listenSpread = if (currentState == OrbState.LISTENING) smoothedLevel * 0.14f else 0f

        for (i in points.indices) {
            val radialJitter = if (listenSpread > 0.001f) {
                1f + listenSpread * sin(i * 0.37f + phase * 6f)
            } else {
                1f
            }
            dotBuffer[i] = FibonacciSphere.project(
                point = points[i],
                rotY = rotY,
                rotX = rotX,
                radiusScale = smoothedScale * radialJitter,
                centerX = cx,
                centerY = cy,
                baseRadius = baseRadius
            )
        }

        // Crisp monochrome circles only; no glow, no blur, no gradients.
        for (dot in dotBuffer) {
            val projected = dot ?: continue
            val normDepth = ((projected.depth + 1f) * 0.5f).coerceIn(0f, 1f)
            val radius = (minDotPx + normDepth * maxDotExtraPx) * speakBoost
            val alpha = (0.18f + normDepth * 0.82f) * smoothedAlpha
            drawCircle(
                color = dotColor.copy(alpha = alpha.coerceIn(0.05f, 1f)),
                radius = radius,
                center = Offset(projected.x, projected.y)
            )
        }
    }
}
