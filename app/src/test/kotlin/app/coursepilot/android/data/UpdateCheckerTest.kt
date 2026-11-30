package app.coursepilot.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun comparesSemanticVersionsNumerically() {
        assertTrue(UpdateChecker.compareVersions("1.0.1", "1.0.0") > 0)
        assertEquals(0, UpdateChecker.compareVersions("1.0.0", "1.0"))
        assertTrue(UpdateChecker.compareVersions("1.10.0", "1.9.9") > 0)
        assertTrue(UpdateChecker.compareVersions("2.0.0", "10.0.0") < 0)
        assertEquals(0, UpdateChecker.compareVersions("1.0.0-debug", "1.0.0"))
        assertEquals(0, UpdateChecker.compareVersions("1.0.0", "v1.0.0-debug"))
        assertTrue(UpdateChecker.compareVersions("1.0.0", "v1.1.0") < 0)
    }
}
