package app.coursepilot.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateVerifierTest {
    private fun verify(
        pkg: String? = "app.coursepilot.android",
        version: String? = "1.1.0",
        code: Long = 2,
        installed: Long = 1,
        cert: String? = "abc",
        expectedCert: String? = "ABC",
    ) = UpdateVerifier.verify(
        apkPackage = pkg,
        expectedPackage = "app.coursepilot.android",
        apkVersionName = version,
        expectedVersionName = "1.1.0",
        apkVersionCode = code,
        installedVersionCode = installed,
        apkCert = cert,
        expectedCert = expectedCert,
    )

    @Test
    fun acceptsMatchingMetadata() {
        assertNull(verify())
        assertNull(verify(version = "v1.1.0"))
    }

    @Test
    fun rejectsWrongPackage() {
        assertEquals("APK 包名不符", verify(pkg = "other.package"))
    }

    @Test
    fun rejectsWrongVersionName() {
        assertEquals("APK 版本名与发布标签不符", verify(version = "1.0.9"))
        assertEquals("APK 版本名与发布标签不符", verify(version = "v1.1.0-debug"))
    }

    @Test
    fun rejectsSameOrLowerVersionCode() {
        assertEquals("APK 版本号不高于已安装版本", verify(code = 1))
        assertEquals("APK 版本号不高于已安装版本", verify(code = 0, installed = 1))
    }

    @Test
    fun rejectsMissingOrWrongCertificate() {
        assertEquals("无法读取已安装应用签名", verify(expectedCert = null))
        assertEquals("APK 缺少签名信息", verify(cert = null))
        assertEquals("APK 签名指纹不符", verify(cert = "def"))
    }
}
