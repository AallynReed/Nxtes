package net.mildhope.nxtes.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SmoothTest {
    @Test
    fun aWobblyLineGetsStraighterAndKeepsItsEnds() {
        val wobble = FloatArray(20) { if (it % 2 == 0) 1f else -1f }
        val smooth = smoothChannel(smoothChannel(wobble))
        assertEquals(wobble.first(), smooth.first())
        assertEquals(wobble.last(), smooth.last())
        assertTrue((2 until 18).all { abs(smooth[it]) < 0.5f })
    }

    @Test
    fun aStraightLineStaysPut() {
        val line = FloatArray(10) { it * 3f }
        val smooth = smoothChannel(line)
        for (i in 2 until 8) assertEquals(line[i], smooth[i], 1e-4f)
    }
}
