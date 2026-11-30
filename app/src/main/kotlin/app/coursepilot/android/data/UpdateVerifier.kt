package app.coursepilot.android.data

/**
 * Pure post-download checks. SHA-256 is checked against the file bytes by
 * [UpdateChecker]; this type covers the APK metadata/signature gate.
 */
internal object UpdateVerifier {
    fun verify(
        apkPackage: String?,
        expectedPackage: String,
        apkVersionName: String?,
        expectedVersionName: String,
        apkVersionCode: Long,
        installedVersionCode: Long,
        apkCert: String?,
        expectedCert: String?,
    ): String? {
        if (apkPackage != expectedPackage) return "APK 包名不符"
        if (apkVersionName?.removePrefix("v") != expectedVersionName.removePrefix("v")) {
            return "APK 版本名与发布标签不符"
        }
        if (apkVersionCode <= installedVersionCode) return "APK 版本号不高于已安装版本"
        if (expectedCert.isNullOrBlank()) return "无法读取已安装应用签名"
        if (apkCert.isNullOrBlank()) return "APK 缺少签名信息"
        if (!apkCert.equals(expectedCert, ignoreCase = true)) return "APK 签名指纹不符"
        return null
    }
}
