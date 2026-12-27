package com.jarvis.assistant.ui.orb

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class SpherePoint(val x: Float, val y: Float, val z: Float)

data class ProjectedDot(
    val x: Float,
    val y: Float,
    val depth: Float, // -1f (back) .. +1f (front)
    val perspective: Float
)

object FibonacciSphere {
    const val DEFAULT_COUNT = 700
    private val GOLDEN_ANGLE = PI * (3.0 - sqrt(5.0))

    fun generate(count: Int = DEFAULT_COUNT): List<SpherePoint> {
        if (count <= 0) return emptyList()
        if (count == 1) return listOf(SpherePoint(0f, 1f, 0f))
        return List(count) { i ->
            val y = 1.0 - (i.toDouble() / (count - 1).toDouble()) * 2.0
            val radius = sqrt((1.0 - y * y).coerceAtLeast(0.0))
            val theta = GOLDEN_ANGLE * i
            SpherePoint(
                x = (cos(theta) * radius).toFloat(),
                y = y.toFloat(),
                z = (sin(theta) * radius).toFloat()
            )
        }
    }

    /**
     * Rotates around Y then X and projects 3D -> 2D with perspective 2.8 / (2.8 - z2 * 0.6).
     */
    fun project(
        point: SpherePoint,
        rotY: Float,
        rotX: Float,
        radiusScale: Float,
        centerX: Float,
        centerY: Float,
        baseRadius: Float
    ): ProjectedDot {
        val cosY = cos(rotY)
        val sinY = sin(rotY)
        val x1 = point.x * cosY + point.z * sinY
        val z1 = -point.x * sinY + point.z * cosY

        val cosX = cos(rotX)
        val sinX = sin(rotX)
        val y2 = point.y * cosX - z1 * sinX
        val z2 = point.y * sinX + z1 * cosX

        val perspective = 2.8f / (2.8f - z2 * 0.6f)
        val scaledRadius = baseRadius * radiusScale * perspective
        return ProjectedDot(
            x = centerX + x1 * scaledRadius,
            y = centerY + y2 * scaledRadius,
            depth = z2.coerceIn(-1f, 1f),
            perspective = perspective
        )
    }
}
