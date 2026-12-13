package com.trekkova.tk01.core.math

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CircularSmootherTest {
    @Test
    fun `359 to 1 degree transition wraps smoothly without 180 degree snap`() {
        val smoother = CircularSmoother()
        smoother.update(359.0)

        for (step in 1..40) {
            val heading = smoother.update(1.0)
            val nearNorth = heading >= 358.5 || heading <= 1.5
            assertTrue(
                nearNorth,
                "Compass snapped across south at step=$step: heading=$heading",
            )
        }
        assertTrue(smoother.currentHeadingDeg in 0.5..1.2)
    }

    @Test
    fun `1 to 359 degree transition wraps smoothly without 180 degree snap`() {
        val smoother = CircularSmoother()
        smoother.update(1.0)

        for (step in 1..40) {
            val heading = smoother.update(359.0)
            val nearNorth = heading >= 358.5 || heading <= 1.5
            assertTrue(
                nearNorth,
                "Compass snapped across south at step=$step: heading=$heading",
            )
        }
        assertTrue(smoother.currentHeadingDeg in 358.8..359.5)
    }
}
