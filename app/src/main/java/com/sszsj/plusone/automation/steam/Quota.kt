package com.sszsj.plusone.automation.steam

import android.content.Context
import android.content.SharedPreferences
import kotlin.random.Random

/**
 * 配额参数。**一律来自配置，不在代码里写死**（规格 §11 第 6 条），
 * 因为 Steam 的账号级限额历史上下修过。
 *
 * 默认值依据 `_research/fp_activationqueue.cs:11-14`：
 * Steam 硬限 30 包 / 90 分钟；插件默认只用 25（"allow you to manually redeem packages"）。
 */
data class QuotaConfig(
    val maxPerWindow: Int = 25,
    val windowMinutes: Long = 90,
    val minIntervalMillis: Long = 5_000,
    val jitterMillis: Long = 1_000,
    val cooldownMinutes: Long = 91,
) {
    val windowMillis: Long get() = windowMinutes * 60_000L
    val cooldownMillis: Long get() = cooldownMinutes * 60_000L
}

data class QuotaDecision(
    val allowed: Boolean,
    val used: Int,
    val limit: Int = 0,
    val retryAfterMillis: Long = 0L,
    val reason: String = "",
)

/**
 * 滑动窗口配额。
 *
 * 注意：失败请求也计入配额（规格 §4.4），所以 [QuotaStore.recordAttempt] 与"是否成功"无关。
 * 这是刻意的——Steam 的限额按"尝试"计，不是按"成功"计。
 */
class QuotaPolicy(
    private val config: QuotaConfig = QuotaConfig(),
    private val random: Random = Random.Default,
) {

    fun config(): QuotaConfig = config

    fun evaluate(history: List<Long>, pausedUntil: Long, now: Long): QuotaDecision {
        if (pausedUntil > now) {
            return QuotaDecision(
                allowed = false,
                used = countInWindow(history, now),
                retryAfterMillis = pausedUntil - now,
                reason = "已触发限流，冷却到 ${((pausedUntil - now) / 60_000) + 1} 分钟后",
            )
        }
        val recent = history.filter { it > now - config.windowMillis }.sorted()
        if (recent.size >= config.maxPerWindow) {
            val oldest = recent.first()
            val retryAfter = (oldest + config.windowMillis) - now
            return QuotaDecision(
                allowed = false,
                used = recent.size,
                retryAfterMillis = retryAfter.coerceAtLeast(1_000),
                reason = "${config.windowMinutes} 分钟内已用满 ${config.maxPerWindow} 次配额",
            )
        }
        val last = history.maxOrNull()
        if (last != null) {
            val nextAllowed = last + config.minIntervalMillis
            if (nextAllowed > now) {
                return QuotaDecision(
                    allowed = false,
                    used = recent.size,
                    retryAfterMillis = nextAllowed - now,
                    reason = "包间隔不足 ${config.minIntervalMillis / 1000} 秒",
                )
            }
        }
        return QuotaDecision(allowed = true, used = recent.size, limit = config.maxPerWindow)
    }

    fun countInWindow(history: List<Long>, now: Long): Int =
        history.count { it > now - config.windowMillis }

    /** 包间延迟：5 秒 ± 1 秒抖动（防的是同时打点，不是反风控伪装）。 */
    fun jitterDelay(): Long {
        val base = config.minIntervalMillis
        val delta = if (config.jitterMillis <= 0) 0L else random.nextLong(-config.jitterMillis, config.jitterMillis + 1)
        return (base + delta).coerceAtLeast(0L)
    }
}

/** 配额状态的持久化。用 SharedPreferences 存一行逗号分隔的时间戳，够用且没有事务负担。 */
class QuotaStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("plusone.quota", Context.MODE_PRIVATE)

    fun history(): List<Long> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return raw.split(',').mapNotNull { it.trim().toLongOrNull() }
    }

    fun pausedUntil(): Long = prefs.getLong(KEY_PAUSED_UNTIL, 0L)

    fun recordAttempt(now: Long) {
        val trimmed = history().filter { it > now - RETENTION_MILLIS }
        prefs.edit().putString(KEY_HISTORY, (trimmed + now).joinToString(",")).apply()
    }

    fun pause(until: Long) {
        prefs.edit().putLong(KEY_PAUSED_UNTIL, until).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_HISTORY).remove(KEY_PAUSED_UNTIL).apply()
    }

    companion object {
        private const val KEY_HISTORY = "attempt_history"
        private const val KEY_PAUSED_UNTIL = "paused_until"

        /** 只保留一个窗口多一点的历史，避免无限增长。 */
        private const val RETENTION_MILLIS = 3L * 60 * 60 * 1000
    }
}
