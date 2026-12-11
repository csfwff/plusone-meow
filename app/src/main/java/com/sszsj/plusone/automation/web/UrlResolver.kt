package com.sszsj.plusone.automation.web

import android.content.Context

/**
 * 跳转链接 → 真实商店页的**记忆表**。
 *
 * 起因：GamerPower 给的链接是它自己的跳转页（`gamerpower.com/open/...`），
 * 每次领取都要先跳一次，既慢又让"这是哪个商店的页面"变得靠猜。
 * 但我们每次成功打开页面时，WebView 都已经自己跟到了最终地址（`webView.url`），
 * 那就是真实商店页——记下来，下次直接用它，不用再跳。
 *
 * Steam / Epic / itch / Fanatical 全都适用，因为它只认"同一个 URL 会落到哪"。
 */
object UrlResolver {

    private const val PREFS = "plusone_urls"
    private const val MAX = 400

    fun remember(context: Context, from: String?, to: String?) {
        val src = from?.trim().orEmpty()
        val dst = to?.trim().orEmpty()
        if (src.isBlank() || dst.isBlank()) return
        if (!src.startsWith("http")) return
        if (src == dst) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "u_" + src.hashCode().toString(16)
        prefs.edit().putString(key, "$src\t$dst\t${System.currentTimeMillis()}").apply()

        // 简单裁剪：条目太多时清掉旧的（不追求精确 LRU）
        if (prefs.all.size > MAX) {
            val entries = prefs.all.entries
                .mapNotNull { (k, v) -> (v as? String)?.split('\t')?.takeIf { it.size >= 3 }?.let { k to it } }
                .sortedByDescending { it.second[2].toLongOrNull() ?: 0L }
            val editor = prefs.edit()
            entries.drop(MAX / 2).forEach { editor.remove(it.first) }
            editor.apply()
        }
    }

    /** 已知的最终地址；没有就返回原值。 */
    fun resolve(context: Context, url: String): String {
        val src = url.trim()
        if (src.isBlank()) return url
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString("u_" + src.hashCode().toString(16), null) ?: return url
        val parts = raw.split('\t')
        if (parts.size < 2 || parts[0] != src) return url
        return parts[1].ifBlank { url }
    }
}
