package com.sszsj.plusone.automation

import android.content.Context
import android.content.SharedPreferences

/**
 * 防手滑的频率限制。
 *
 * 设计取舍（用户明确要求"不要限制成 1 次"）：
 * - **同一条目冷却 10 分钟**：避免对着一个按钮反复砸；
 * - **同一平台间隔 20 秒**：避免连续请求看起来像脚本；
 * - **一小时最多 12 次尝试**：兜底总量；
 * - **需要人工（验证码/找不到按钮/失败）后 24 小时内不再自动碰该条目**，
 *   但用户仍可以自己点开页面手动完成——限制只作用于"自动"。
 *
 * 这些都是"别把账号往风控里送"的措施，不是平台强制的。
 */
class AttemptLimiter(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("plusone_limits", Context.MODE_PRIVATE)

    data class Verdict(val allowed: Boolean, val reason: String = "")

    fun check(itemKey: String, platform: String): Verdict {
        val now = System.currentTimeMillis()

        val manualAt = prefs.getLong("manual_$itemKey", 0L)
        if (manualAt > 0 && now - manualAt < MANUAL_HOLD_MS) {
            val mins = (MANUAL_HOLD_MS - (now - manualAt)) / 60_000 + 1
            return Verdict(false, "这条上次需要人工处理，$mins 分钟内不再自动尝试（可手动打开领取）")
        }

        val itemAt = prefs.getLong("item_$itemKey", 0L)
        if (itemAt > 0 && now - itemAt < ITEM_COOLDOWN_MS) {
            val secs = (ITEM_COOLDOWN_MS - (now - itemAt)) / 1000 + 1
            return Verdict(false, "这条刚试过，${secs} 秒后再试")
        }

        val platAt = prefs.getLong("plat_$platform", 0L)
        if (platAt > 0 && now - platAt < PLATFORM_GAP_MS) {
            val secs = (PLATFORM_GAP_MS - (now - platAt)) / 1000 + 1
            return Verdict(false, "$platform 刚操作过，${secs} 秒后再试")
        }

        val hour = now / 3_600_000L
        val stored = prefs.getString(KEY_HOUR, "").orEmpty()
        val count = if (stored.startsWith("$hour:")) {
            stored.substringAfter(':').toIntOrNull() ?: 0
        } else {
            0
        }
        if (count >= MAX_PER_HOUR) {
            return Verdict(false, "一小时内已自动尝试 $count 次，先缓一缓")
        }

        return Verdict(true)
    }

    /** 记录一次尝试。needsManual 时同时落下 24 小时的人工标记。 */
    fun record(itemKey: String, platform: String, needsManual: Boolean) {
        val now = System.currentTimeMillis()
        val hour = now / 3_600_000L
        val stored = prefs.getString(KEY_HOUR, "").orEmpty()
        val count = if (stored.startsWith("$hour:")) {
            stored.substringAfter(':').toIntOrNull() ?: 0
        } else {
            0
        }
        prefs.edit()
            .putLong("item_$itemKey", now)
            .putLong("plat_$platform", now)
            .putString(KEY_HOUR, "$hour:${count + 1}")
            .apply { if (needsManual) putLong("manual_$itemKey", now) }
            .apply()
    }

    fun reset() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val ITEM_COOLDOWN_MS = 10 * 60 * 1000L
        const val PLATFORM_GAP_MS = 20 * 1000L
        const val MANUAL_HOLD_MS = 24 * 60 * 60 * 1000L
        const val MAX_PER_HOUR = 12
        private const val KEY_HOUR = "hour_bucket"
    }
}
