package ai.finvo.dot.mobile.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.roundToInt

data class DotCylinderPose(
    val x: Double,
    val y: Double,
    val z: Double,
    val yawDeg: Double,
    val scale: Double,
    val opacity: Double,
    val shadeOpacity: Double,
    val zIndex: Double,
    val isFront: Boolean,
    val isSide: Boolean,
    val isVisible: Boolean
) {
    companion object {
        const val STAGE_WIDTH = 368.0
        const val STAGE_HEIGHT = 266.0
        const val CARD_WIDTH = 232.0
        const val CARD_HEIGHT = 248.0
        const val CORNER_RADIUS = 20.0
        const val PERSPECTIVE = 1600.0

        fun forIndex(index: Int, theta: Double, count: Int): DotCylinderPose =
            forOffset(signedOffset(index = index, theta = theta, count = count), count = count)

        fun forOffset(offset: Double, count: Int): DotCylinderPose {
            val distance = abs(offset)
            val direction = if (offset >= 0) 1.0 else -1.0
            val t1 = minOf(distance, 1.0)
            val tOut = smoothstep(from = 1.0, to = 1.45, value = distance)

            val x = direction * (CARD_WIDTH * t1 + 88.0 * tOut)
            val y = 5.0 * t1 + 4.0 * tOut
            val z = -176.0 * (1.0 - cos(t1 * PI / 3.0)) - 50.0 * tOut
            val yawDeg = direction * (20.0 * t1 + 6.0 * tOut)
            val scale = 1.0 - 0.10 * t1 - 0.05 * tOut
            val opacity = if (count == 2) {
                1.0 - smoothstep(from = 0.72, to = 0.98, value = distance)
            } else {
                1.0 - smoothstep(from = 1.04, to = 1.42, value = distance)
            }
            val shadeOpacity = smoothstep(from = 0.0, to = 1.0, value = distance)
            val isFront = offset > -0.5 && offset <= 0.5
            val isVisible = opacity > 0.002
            val isSide = isVisible && !isFront && distance <= 1.35
            val zIndex = if (isFront) 10_000.0 else 9_000.0 - (distance * 1_000.0).roundToInt().toDouble()

            return DotCylinderPose(
                x = x,
                y = y,
                z = z,
                yawDeg = yawDeg,
                scale = scale,
                opacity = opacity,
                shadeOpacity = shadeOpacity,
                zIndex = zIndex,
                isFront = isFront,
                isSide = isSide,
                isVisible = isVisible
            )
        }

        fun signedOffset(index: Int, theta: Double, count: Int): Double {
            if (count <= 0 || !theta.isFinite()) return 0.0
            val circumference = count.toDouble()
            val offset = (index.toDouble() - (theta % circumference)) % circumference
            val half = circumference / 2.0
            return when {
                offset > half -> offset - circumference
                offset <= -half -> offset + circumference
                else -> offset
            }
        }

        fun smoothstep(from: Double, to: Double, value: Double): Double {
            if (from == to) return if (value < from) 0.0 else 1.0
            val t = ((value - from) / (to - from)).coerceIn(0.0, 1.0)
            return t * t * (3.0 - 2.0 * t)
        }
    }
}
