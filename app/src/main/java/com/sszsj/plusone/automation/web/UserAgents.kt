package com.sszsj.plusone.automation.web

/**
 * 统一 UA：直接设成标准移动端 Chrome，**不是**从默认值里删 `; wv`。
 * 字符串替换在不同 WebView 版本上不可靠（规格 §0 第 11 条）。
 */
object UserAgents {
    const val STANDARD_CHROME_MOBILE: String =
        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"
}
