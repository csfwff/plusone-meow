package com.sszsj.plusone.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 时间工具。服务端契约统一使用 ISO-8601 UTC（`2026-11-29T06:00:00Z`）。
 * 所有展示均按本机时区。
 */
object Clock {
    var now: () -> Long = { System.currentTimeMillis() }

    fun nowInstant(): Instant = Instant.ofEpochMilli(now())
}

object TimeUtil {

    private val displayFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())

    private val fullFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

    /** 解析 ISO-8601，失败返回 null（采集端字段可能是空串或格式漂移）。 */
    fun parseIsoOrNull(raw: String?): Instant? {
        if (raw.isNullOrBlank()) return null
        return runCatching { Instant.parse(raw.trim()) }.getOrNull()
    }

    fun parseEpochOrNull(raw: String?): Long? = parseIsoOrNull(raw)?.toEpochMilli()

    fun formatDisplay(epochMillis: Long?): String =
        if (epochMillis == null) "—" else displayFormatter.format(Instant.ofEpochMilli(epochMillis))

    fun formatFull(epochMillis: Long): String = fullFormatter.format(Instant.ofEpochMilli(epochMillis))

    /** 人类可读的剩余时间：`3 天 2 小时`。已过期返回 null。 */
    fun remainingText(endAt: Long?, now: Long = System.currentTimeMillis()): String? {
        if (endAt == null) return null
        val diff = endAt - now
        if (diff <= 0) return null
        val d = Duration.ofMillis(diff)
        val days = d.toDays()
        val hours = d.toHours() % 24
        val minutes = d.toMinutes() % 60
        return when {
            days > 0 -> "$days 天 $hours 小时"
            hours > 0 -> "$hours 小时 $minutes 分钟"
            else -> "$minutes 分钟"
        }
    }

    fun minutesSince(epochMillis: Long?, now: Long = System.currentTimeMillis()): Long? {
        if (epochMillis == null) return null
        return ((now - epochMillis) / 60_000L).coerceAtLeast(0)
    }
}
