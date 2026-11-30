package app.coursepilot.network

import okhttp3.Cookie

object ChaoxingCookies {
    fun parse(header: String): List<Cookie> = header.split(';').mapNotNull { part ->
        val separator = part.indexOf('=')
        if (separator <= 0) return@mapNotNull null
        val name = part.substring(0, separator).trim()
        val value = part.substring(separator + 1).trim()
        if (name.isEmpty()) return@mapNotNull null
        Cookie.Builder().name(name).value(value).domain("chaoxing.com").path("/").build()
    }

    fun value(header: String, name: String): String? = header.split(';').firstNotNullOfOrNull { part ->
        val separator = part.indexOf('=')
        if (separator <= 0) return@firstNotNullOfOrNull null
        if (part.substring(0, separator).trim() != name) return@firstNotNullOfOrNull null
        part.substring(separator + 1).trim().takeIf { it.isNotEmpty() }
    }

    fun looksLoggedOut(body: String): Boolean {
        val lower = body.lowercase()
        return lower.contains("passport2.chaoxing.com") && lower.contains("登录")
    }
}
