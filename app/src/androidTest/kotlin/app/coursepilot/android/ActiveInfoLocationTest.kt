package app.coursepilot.android.data.attendance

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActiveInfoLocationTest {
    @Test
    fun parsesTeacherLocationFromActiveInfo() {
        val body = """
            {"data":{"locationText":"河南省郑州市某校区","locationLatitude":"34.817",
            "locationLongitude":"113.516","locationRange":100}}
        """.trimIndent()
        val result = ChaoxingAttendanceSubmitter().parseActiveInfoLocation(body)
        assertNotNull(result)
        assertEquals(34.817, result!!.latitude, 0.0001)
        assertEquals(113.516, result.longitude, 0.0001)
        assertEquals(100f, result.rangeMeters)
        assertNull(
            ChaoxingAttendanceSubmitter().parseActiveInfoLocation(
                """{"data":{"locationLatitude":"-1","locationLongitude":"-1"}}""",
            ),
        )
        assertNull(
            ChaoxingAttendanceSubmitter().parseActiveInfoLocation(
                """{"data":{"latitude":34.8,"longitude":113.5}}""",
            ),
        )
        val nested = ChaoxingAttendanceSubmitter().parseActiveInfoLocation(
            """{"data":{"location":{"latitude":34.817,"longitude":113.516,"address":"校区"}}}""",
        )
        assertNotNull(nested)
        assertEquals(34.817, nested!!.latitude, 0.0001)
        val loose = ChaoxingAttendanceSubmitter().parseActiveInfoLocation(
            "var locationLatitude='34.817'; var locationLongitude='113.516';",
        )
        assertNotNull(loose)
        assertEquals(34.817, loose!!.latitude, 0.0001)
    }
}
