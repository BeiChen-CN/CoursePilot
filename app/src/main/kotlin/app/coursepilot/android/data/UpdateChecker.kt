package app.coursepilot.android.data

import android.content.Context
import android.content.pm.PackageManager
import app.coursepilot.android.BuildConfig
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class UpdateInfo(
    val versionName: String,
    val tag: String,
    val notes: String,
    val apkName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
)

sealed interface UpdateCheck {
    data class Available(val info: UpdateInfo) : UpdateCheck
    data class UpToDate(val versionName: String) : UpdateCheck
    data class Unavailable(val reason: String) : UpdateCheck
}

sealed interface UpdateDownload {
    data class Ready(val file: File) : UpdateDownload
    data class Failed(val reason: String) : UpdateDownload
}

class UpdateChecker(
    private val context: Context,
    private val owner: String,
    private val repo: String,
    private val currentVersionName: String = BuildConfig.VERSION_NAME,
    private val packageName: String = BuildConfig.APPLICATION_ID,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    val configured: Boolean get() = owner.isNotBlank() && repo.isNotBlank()

    suspend fun check(): UpdateCheck = withContext(Dispatchers.IO) {
        if (!configured) return@withContext UpdateCheck.Unavailable("未配置公开的发布仓库")
        try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/$owner/$repo/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "CoursePilot/$currentVersionName")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code == 404) return@withContext UpdateCheck.Unavailable("发布仓库不存在或不可公开读取")
                if (response.code == 403) return@withContext UpdateCheck.Unavailable("GitHub 请求受限，请稍后再试")
                if (!response.isSuccessful) return@withContext UpdateCheck.Unavailable("检查失败（HTTP ${response.code}）")
                val body = response.body?.string().orEmpty()
                parseLatest(body)
            }
        } catch (t: Throwable) {
            UpdateCheck.Unavailable(t.message ?: "网络请求失败")
        }
    }

    private fun parseLatest(body: String): UpdateCheck {
        val root = runCatching { JSONObject(body) }.getOrElse {
            return UpdateCheck.Unavailable("发布信息格式无法解析")
        }
        if (root.optBoolean("draft") || root.optBoolean("prerelease")) {
            return UpdateCheck.Unavailable("最新发布不是稳定版")
        }
        val tag = root.optString("tag_name")
        val versionName = tag.removePrefix("v").trim()
        if (versionName.isBlank()) return UpdateCheck.Unavailable("发布缺少版本标签")
        if (compareVersions(versionName, currentVersionName) <= 0) {
            return UpdateCheck.UpToDate(currentVersionName)
        }
        val assets = root.optJSONArray("assets") ?: return UpdateCheck.Unavailable("发布缺少附件")
        var apk: JSONObject? = null
        var sumsUrl: String? = null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name")
            when {
                name.endsWith(".apk", ignoreCase = true) -> {
                    if (apk != null) return UpdateCheck.Unavailable("发布包含多个 APK，拒绝猜测")
                    apk = asset
                }
                name.equals("SHA256SUMS", ignoreCase = true) ||
                    name.equals("sha256sums.txt", ignoreCase = true) -> {
                    sumsUrl = asset.optString("browser_download_url")
                }
            }
        }
        val apkAsset = apk ?: return UpdateCheck.Unavailable("发布中没有 APK")
        val apkUrl = apkAsset.optString("browser_download_url")
        val apkName = apkAsset.optString("name")
        if (apkUrl.isBlank() || apkName.isBlank()) return UpdateCheck.Unavailable("APK 地址无效")
        val digestValue = apkAsset.optString("digest").removePrefix("sha256:")
        val sha256 = when {
            digestValue.matches(HEX64) -> digestValue.lowercase()
            sumsUrl != null -> fetchSums(sumsUrl, apkName)
            else -> null
        } ?: return UpdateCheck.Unavailable("发布没有可验证的 SHA-256")
        return UpdateCheck.Available(
            UpdateInfo(
                versionName = versionName,
                tag = tag,
                notes = root.optString("body").take(8_000),
                apkName = apkName,
                apkUrl = apkUrl,
                sha256 = sha256,
                sizeBytes = apkAsset.optLong("size"),
            ),
        )
    }

    private fun fetchSums(url: String, apkName: String): String? {
        val request = Request.Builder().url(url).header("User-Agent", "CoursePilot/$currentVersionName").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val lines = response.body?.string().orEmpty().lines()
            return lines.firstOrNull { line ->
                line.split(Regex("\\s+")).any { it == apkName }
            }?.trim()?.split(Regex("\\s+"))?.firstOrNull()
                ?.takeIf { it.matches(HEX64) }
                ?.lowercase()
        }
    }

    suspend fun download(info: UpdateInfo): UpdateDownload = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, info.apkName)
            val request = Request.Builder()
                .url(info.apkUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "CoursePilot/$currentVersionName")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext UpdateDownload.Failed("下载失败（HTTP ${response.code}）")
                val body = response.body ?: return@withContext UpdateDownload.Failed("下载内容为空")
                target.outputStream().use { output -> body.byteStream().copyTo(output) }
            }
            val actual = sha256(target)
            if (!actual.equals(info.sha256, ignoreCase = true)) {
                target.delete()
                return@withContext UpdateDownload.Failed("SHA-256 校验失败，已删除下载文件")
            }
            verifyArchive(target, info, expectedCert = installedCertSha256())?.let {
                target.delete()
                return@withContext UpdateDownload.Failed(it)
            }
            UpdateDownload.Ready(target)
        } catch (t: Throwable) {
            UpdateDownload.Failed(t.message ?: "下载失败")
        }
    }

    private fun verifyArchive(file: File, info: UpdateInfo, expectedCert: String?): String? {
        @Suppress("DEPRECATION")
        val archive = context.packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES,
        ) ?: return "下载文件不是有效 APK"
        val signing = archive.signingInfo ?: return "APK 缺少签名信息"
        val signers = if (signing.hasMultipleSigners()) signing.apkContentsSigners
        else signing.signingCertificateHistory
        val cert = signers.firstOrNull()?.toByteArray()?.let { sha256(it) }
        @Suppress("DEPRECATION")
        val installedVersionCode = context.packageManager.getPackageInfo(packageName, 0).versionCode
        return UpdateVerifier.verify(
            apkPackage = archive.packageName,
            expectedPackage = packageName,
            apkVersionName = archive.versionName,
            expectedVersionName = info.versionName,
            apkVersionCode = archive.versionCode.toLong(),
            installedVersionCode = installedVersionCode.toLong(),
            apkCert = cert,
            expectedCert = expectedCert,
        )
    }

    fun installedCertSha256(): String? = runCatching {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signing = info.signingInfo ?: return null
        val signers = if (signing.hasMultipleSigners()) signing.apkContentsSigners
        else signing.signingCertificateHistory
        signers.firstOrNull()?.toByteArray()?.let { sha256(it) }
    }.getOrNull()

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        private val HEX64 = Regex("[0-9a-fA-F]{64}")

        fun compareVersions(left: String, right: String): Int {
            fun parts(value: String) = value.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(left)
            val b = parts(right)
            for (index in 0 until maxOf(a.size, b.size)) {
                val diff = (a.getOrElse(index) { 0 }).compareTo(b.getOrElse(index) { 0 })
                if (diff != 0) return diff
            }
            return 0
        }
    }
}
