package com.sszsj.plusone.data.remote

import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * 让原生 OkHttp 复用 WebView 的 Cookie。
 *
 * 这是"不加载页面、不受 CORS 限制就能发 Steam 请求"的关键：
 * 用户在 WebView 里登录 → Cookie 落在系统的 CookieManager → 原生请求直接带上去。
 *
 * 红线：这里只**读本机 Cookie 用于本机请求**，绝不上传（规格 §7）。
 */
class WebViewCookieJar(
    private val cookieManagerProvider: () -> CookieManager? = { runCatching { CookieManager.getInstance() }.getOrNull() },
    private val onSync: (HttpUrl, List<Cookie>) -> Unit = { _, _ -> },
) : CookieJar {

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val cm = cookieManagerProvider() ?: return
        cookies.forEach { cookie ->
            runCatching { cm.setCookie(url.toString(), cookie.toString()) }
        }
        runCatching { cm.flush() }
        onSync(url, cookies)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val cm = cookieManagerProvider() ?: return emptyList()
        val raw = runCatching { cm.getCookie(url.toString()) }.getOrNull().orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(';').mapNotNull { pair ->
            val token = pair.trim()
            if (token.isEmpty()) null else runCatching { Cookie.parse(url, token) }.getOrNull()
        }
    }

    fun headerFor(url: String): String? {
        val cm = cookieManagerProvider() ?: return null
        return runCatching { cm.getCookie(url) }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}

/** 从 Cookie 头里取某个键的值（Steam 的 `steamLoginSecure` / `sessionid` 都这么取）。 */
fun parseCookieValue(cookieHeader: String?, name: String): String? {
    if (cookieHeader.isNullOrBlank()) return null
    return cookieHeader.split(';').map { it.trim() }.firstOrNull { it.startsWith("$name=") }
        ?.substringAfter('=')
        ?.takeIf { it.isNotBlank() }
}
