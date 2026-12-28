package com.ghzzz.bmw.ql.domain

import kotlin.math.*

/** The whole tray follows one damped radial translation in dial units. */
class TraySpring(count: Int) {
    private val angle = Math.toRadians((ArcGeometry.FIRST + ArcGeometry.end(count)) / 2.0)
    val axisX = cos(angle).toFloat()
    val axisY = sin(angle).toFloat()
    companion object {
        const val DURATION = 365L
        const val TRAVEL = 192f
        const val INTERACTIVE = 24f

        fun displacement(ms: Float): Float {
            if (ms <= 0f) return TRAVEL
            if (ms >= DURATION || !ms.isFinite()) return 0f
            val t = ms * .001
            val value = TRAVEL * exp(-14.4 * t) * (cos(17.45 * t) + (14.4 / 17.45) * sin(17.45 * t))
            // Smooth the last sub-pixel return to rest without replaying another bounce.
            return value.toFloat() * (1f - ArcGeometry.smooth((ms - 305f) / 60f))
        }
    }
}
