package com.sszsj.plusone.automation.web

import android.content.Context
import android.webkit.WebSettings

object UserAgents {

    /**
     * 桌面 Chrome UA：**只给 Epic 领取流程用**。
     *
     * EpicFree（github.com/siajdfvty/EpicFree）实测路线：桌面版商店页 DOM 稳定，
     * 且 hCaptcha 对桌面页几乎只出「我是人类」复选框；手机 UA 会领到图片挑战，
     * 而图片挑战在 WebView 里渲染不出来。这里声明桌面形态是为了**选择页面变体**，
     * 不是为了骗过验证码——图片挑战出现时仍然交给人。
     */
    const val DESKTOP_CHROME: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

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
