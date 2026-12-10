package com.sszsj.plusone.automation.web

import android.content.Context
import android.webkit.WebSettings

object UserAgents {

    /**
     * 备用 UA：只在拿不到系统 UA 时使用。
     *
     * 注意别把它当默认值用——写死一个版本号会制造"身份矛盾"：
     * 引擎是 Chrome 158，UA 却说 131，机型还谎报成 Pixel。hCaptcha 这类风控最喜欢抓这种不一致。
     */
    const val STANDARD_CHROME_MOBILE: String =
        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"

    /**
     * 用系统 WebView 的**真实** UA，只去掉 `; wv` 标记。
     *
     * 这样版本号、机型、平台都和真实引擎一致——不做假身份，只是不主动标明"我是 WebView"。
     * 真机对比（2026-12-10）：小黑盒用腾讯 X5 内核能过 Epic 的人机验证，
     * 而系统 WebView 我们之前报着假 UA，反而一直被挑战。
     */
    fun realUa(context: Context): String {
        val system = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
        if (system.isNullOrBlank()) return STANDARD_CHROME_MOBILE
        return system.replace("; wv", "").replace(" wv;", "")
    }
}
