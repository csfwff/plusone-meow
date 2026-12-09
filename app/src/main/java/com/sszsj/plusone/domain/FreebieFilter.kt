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
        return when (filter.sort) {
            SortMode.ENDING_SOON -> filtered.sortedWith(
                compareBy(
                    { it.endAt == null },
                    { it.endAt ?: Long.MAX_VALUE },
                ),
            )

            SortMode.NEWEST -> filtered.sortedByDescending { it.fetchedAt ?: 0L }
            SortMode.TITLE -> filtered.sortedBy { it.title.lowercase() }
        }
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
