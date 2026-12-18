package dev.caraalink.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun versionFromTag() {
        assertEquals("1.1.0", UpdateChecker.versionOf("v1.1.0"))
        assertEquals("1.1.0", UpdateChecker.versionOf("halo-awan-v1.1.0"))
        assertEquals(null, UpdateChecker.versionOf("latest"))
    }

    @Test
    fun onlyNewerCounts() {
        assertTrue(UpdateChecker.isNewer("1.2.0", "1.1.0"))
        assertTrue(UpdateChecker.isNewer("1.10.0", "1.9.0"))
        assertTrue(UpdateChecker.isNewer("1.1.1", "1.1"))
        assertFalse(UpdateChecker.isNewer("1.1.0", "1.1.0"))
        assertFalse(UpdateChecker.isNewer("1.0.9", "1.1.0"))
    }
}
