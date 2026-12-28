package com.sszsj.plusone.automation.web

/**
 * 页面驱动的抽象。
 *
 * 存在的理由有两个：
 * 1. 让状态机可以单测——测试里塞一个假的 driver 就能跑完整流程；
 * 2. 让 WebView 细节（主线程、回调、超时）集中在一个实现里，状态机只关心语义。
 */
interface PageDriver {

    /** 打开页面并等待 DOM 可用。 */
    suspend fun load(url: String)

    /** 当前页面地址（主线程读取）。流程用它避免重复加载已打开的页面。 */
    suspend fun currentUrl(): String

    /** 求值一段 JS，返回原始结果字符串（字符串结果会带引号）。 */
    suspend fun eval(script: String): String

    /** 给页面一点时间完成 hydrate/渲染。 */
    suspend fun settle(millis: Long)
}

/**
 * 两个地址是否指向同一页面（流程复用判断用）。
 * 规范化：小写、去协议、去尾部斜杠——`https://www.gog.com/` 和 `https://www.gog.com` 同页。
 * 路径不同就算不同页：宁可贵一次加载，也别在错误页面上跑流程。
 */
fun samePageUrl(a: String, b: String): Boolean {
    fun norm(u: String): String {
        var value = u.trim().lowercase()
        value = value.removePrefix("https://").removePrefix("http://")
        while (value.endsWith("/")) value = value.dropLast(1)
        return value
    }
    return norm(a) == norm(b)
}

/**
 * 把 `evaluateJavascript` 的返回值还原成裸字符串。
 *
 * 它返回的是**JSON 字面量**，所以必须按 JSON 规则解码：`\u003C`（`<`）、`\t`、`\n`、`\"`
 * 都可能出现。之前手写 replace 只处理了引号和换行，结果存下来的 HTML 里全是 `\u003C`，
 * 看起来像"解析不出来"——真机抓包时踩过这个坑。
 */
fun unquoteJsResult(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.length < 2 || !trimmed.startsWith("\"") || !trimmed.endsWith("\"")) return trimmed
    return runCatching {
        kotlinx.serialization.json.Json
            .parseToJsonElement(trimmed)
            .let { it as kotlinx.serialization.json.JsonPrimitive }
            .content
    }.getOrElse {
        // 极端情况（WebView 返回了非法 JSON）退回最保守的处理
        trimmed.substring(1, trimmed.length - 1)
            .replace("\\u003C", "<")
            .replace("\\u003E", ">")
            .replace("\\n", "\n")
            .replace("\\t", "\t")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }
}
