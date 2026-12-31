package com.ghzzz.bmw.m

/** Bounded foreground-only measurement statistics. No history is stored or transmitted. */
internal class LuxWindow(private val startedMs: Long) {
    var count = 0
        private set
    private var firstNs = 0L
    private var lastNs = 0L
    private var lastUiMs = startedMs
    var latest = 0f
        private set
    var minimum = 0f
        private set
    var maximum = 0f
        private set
    val sampleSpanMs get() = if (count == 0) 0L else (lastNs - firstNs) / 1_000_000L

    enum class Offer { IGNORE, ACCEPT, RENDER, INVALID, EXPIRED }
    fun offer(timestampNs: Long, lux: Float, observedMs: Long): Offer {
        if (observedMs < startedMs || observedMs - startedMs >= DURATION_MS) return Offer.EXPIRED
        if (timestampNs <= 0 || !lux.isFinite() || lux < 0f) return Offer.INVALID
        if (count >= MAX_SAMPLES || (count != 0 && (timestampNs <= lastNs ||
                    timestampNs - lastNs < SAMPLE_INTERVAL_US * 1000L))) return Offer.IGNORE
        if (count == 0) {
            firstNs = timestampNs
            minimum = lux
            maximum = lux
        } else {
            minimum = minOf(minimum, lux)
            maximum = maxOf(maximum, lux)
        }
        lastNs = timestampNs
        latest = lux
        count++
        return if (observedMs - lastUiMs >= UI_INTERVAL_MS) {
            lastUiMs = observedMs
            Offer.RENDER
        } else Offer.ACCEPT
    }

    companion object {
        const val DURATION_MS = 20_000L
        const val SAMPLE_INTERVAL_US = 500_000
        const val UI_INTERVAL_MS = 1000L
        const val MAX_SAMPLES = 60
    }
}
