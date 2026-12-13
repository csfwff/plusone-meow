package com.sszsj.plusone.domain

enum class SortMode { ENDING_SOON, NEWEST, TITLE }

data class FreebieFilter(
    val query: String = "",
    val platforms: Set<Platform> = emptySet(),
    val showExpired: Boolean = false,
    val showIgnored: Boolean = true,
    val sort: SortMode = SortMode.ENDING_SOON,
) {
    val isDefault: Boolean
        get() = query.isBlank() && platforms.isEmpty() && !showExpired && showIgnored && sort == SortMode.ENDING_SOON
}

/**
 * 列表过滤与排序。纯函数，单测覆盖（`FreebieFilterTest`）。
 *
 * 规则（规格 §4.2）：
 * - `expired` 默认隐藏，可通过"已结束"查看（保留 7 天由仓库层清理）；
 * - 关键字匹配标题与平台名；
 * - 默认按截止时间升序，没有截止时间的排最后。
 */
object FreebieFiltering {

    fun apply(
        items: List<FreebieView>,
        filter: FreebieFilter,
        now: Long = System.currentTimeMillis(),
    ): List<FreebieView> {
        val query = filter.query.trim()
        val filtered = items.filter { item ->
            val expired = item.endAt != null && item.endAt < now
            if (expired && !filter.showExpired) return@filter false
            if (!filter.showIgnored && item.claimStatus == ClaimStatus.IGNORED) return@filter false
            if (filter.platforms.isNotEmpty() && item.platform !in filter.platforms) return@filter false
            if (query.isNotEmpty()) {
                val haystack = "${item.title} ${item.platform.raw}".lowercase()
                if (!haystack.contains(query.lowercase())) return@filter false
            }
            true
        }
        // 一级排序：**未领取的永远在前面**（已领取/已忽略沉下去）。
        // 用户要的是"打开就看到还能领的"，所以这一层不跟随排序方式变化，
        // 二级才按用户选的排序方式排。
        val unclaimedFirst: Comparator<FreebieView> =
            compareBy({ it.claimStatus != ClaimStatus.UNCLAIMED })
        val secondary: Comparator<FreebieView> = when (filter.sort) {
            SortMode.ENDING_SOON -> compareBy(
                { it.endAt == null },
                { it.endAt ?: Long.MAX_VALUE },
            )

            SortMode.NEWEST -> compareByDescending { it.fetchedAt ?: 0L }
            SortMode.TITLE -> compareBy { it.title.lowercase() }
        }
        return filtered.sortedWith(unclaimedFirst.then(secondary))
    }

    /** 临期条目：用于顶部红色横幅（<6 小时），不需要任何后台任务。 */
    fun expiringSoon(
        items: List<FreebieView>,
        withinHours: Int,
        now: Long = System.currentTimeMillis(),
    ): List<FreebieView> {
        val threshold = now + withinHours * 3_600_000L
        return items.filter { item ->
            val end = item.endAt
            end != null && end in now..threshold && item.claimStatus != ClaimStatus.CLAIMED
        }.sortedBy { it.endAt }
    }
}
