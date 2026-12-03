package net.mildhope.nxtes

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    @Test
    fun comparesVersionsByNumber() {
        assertTrue(isNewer("1.4.0", "1.3.0"))
        assertTrue(isNewer("1.10.0", "1.9.2"))
        assertTrue(isNewer("2.0", "1.9.9"))
        assertFalse(isNewer("1.3.0", "1.3.0"))
        assertFalse(isNewer("1.3.0", "1.4.0"))
        assertFalse(isNewer("1.4.0", "1.4.0-debug"))
    }
}
