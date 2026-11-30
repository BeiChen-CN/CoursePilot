package app.coursepilot.android.data.attendance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LocationRequirementParserTest {
    @Test
    fun rejectsTeacherPlaceholderCoordinates() {
        val html = """
            <input id="locationLatitude" value="-1">
            <input id="locationLongitude" value="-1">
            <input id="locationText" value="河南省郑州市某校区">
        """.trimIndent()
        assertNull(ChaoxingAttendanceSubmitter.parseLocationRequirementHtml(html))
    }

    @Test
    fun acceptsValidTeacherCoordinates() {
        val html = """
            <input id="locationLatitude" value="34.817">
            <input id="locationLongitude" value="113.516">
            <input id="locationText" value="河南省郑州市某校区">
            <input id="locationRange" value="100">
        """.trimIndent()
        val result = ChaoxingAttendanceSubmitter.parseLocationRequirementHtml(html)
        assertNotNull(result)
        assertEquals(34.817, result!!.latitude, 0.0001)
        assertEquals(113.516, result.longitude, 0.0001)
        assertEquals(100f, result.rangeMeters)
    }
}
