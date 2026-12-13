package com.sszsj.plusone.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreebieFilteringTest {

    // 用真实时间做基准：canAutoClaim / remainingText 内部读的是系统时钟
    private val now = System.currentTimeMillis()

    private fun item(
        id: String,
        title: String,
        platform: Platform = Platform.STEAM,
        endAt: Long? = now + 3_600_000,
        claimStatus: ClaimStatus = ClaimStatus.UNCLAIMED,
        freeType: FreeType = FreeType.KEEP,
        confidence: Confidence = Confidence.HIGH,
        claimChannel: ClaimChannel = ClaimChannel.API,
    ) = FreebieView(
        id = id,
        platform = platform,
        title = title,
        url = "https://example.com/$id",
        freeType = freeType,
        status = ItemStatus.ACTIVE,
        startAt = null,
        endAt = endAt,
        source = "test",
        confidence = confidence,
        fetchedAt = now,
        appId = null,
        subId = null,
        originalPrice = null,
        isF2pConversion = false,
        claimChannel = claimChannel,
        claimStatus = claimStatus,
        lastSeen = now,
        rawPlatform = platform.raw,
    )

    @Test
    fun `未领取的永远排在前面_不受排序方式影响`() {
        val unclaimedLate = item("u1", "AAA", endAt = now + 9 * 3_600_000L)
        val claimedEarly = item("c1", "BBB", endAt = now + 60_000L, claimStatus = ClaimStatus.CLAIMED)
        val ignoredEarly = item("i1", "CCC", endAt = now + 120_000L, claimStatus = ClaimStatus.IGNORED)

        for (sort in SortMode.entries) {
            val result = FreebieFiltering.apply(
                listOf(claimedEarly, ignoredEarly, unclaimedLate),
                FreebieFilter(sort = sort),
                now,
            )
            assertEquals("排序=$sort 时未领取应排第一", "u1", result.first().id)
        }
    }
    @Test
    fun `过期的默认隐藏`() {
        val items = listOf(
            item("a", "Alpha"),
            item("b", "Beta", endAt = now - 1_000),
        )
        val visible = FreebieFiltering.apply(items, FreebieFilter(), now)
        assertEquals(listOf("a"), visible.map { it.id })
    }

    @Test
    fun `勾选已结束才显示过期`() {
        val items = listOf(item("b", "Beta", endAt = now - 1_000))
        val visible = FreebieFiltering.apply(items, FreebieFilter(showExpired = true), now)
        assertEquals(listOf("b"), visible.map { it.id })
    }

    @Test
    fun `平台筛选是交集`() {
        val items = listOf(
            item("s", "Steam 游戏", Platform.STEAM),
            item("e", "Epic 游戏", Platform.EPIC),
        )
        val visible = FreebieFiltering.apply(items, FreebieFilter(platforms = setOf(Platform.EPIC)), now)
        assertEquals(listOf("e"), visible.map { it.id })
    }

    @Test
    fun `关键字匹配不区分大小写`() {
        val items = listOf(item("a", "Hollow Knight"), item("b", "Celeste"))
        val visible = FreebieFiltering.apply(items, FreebieFilter(query = "knight"), now)
        assertEquals(listOf("a"), visible.map { it.id })
    }

    @Test
    fun `按截止时间排序时没有截止时间的排最后`() {
        val items = listOf(
            item("none", "No deadline", endAt = null),
            item("later", "Later", endAt = now + 10_000_000),
            item("sooner", "Sooner", endAt = now + 10_000),
        )
        val visible = FreebieFiltering.apply(items, FreebieFilter(), now)
        assertEquals(listOf("sooner", "later", "none"), visible.map { it.id })
    }

    @Test
    fun `高可信与被放行的 page 通道可以自动入库，其余不行`() {
        assertTrue(item("a", "A").canAutoClaim)
        // 采集端拿不到包号、需要客户端走通道二的条目：允许出现按钮（引擎会再校验）
        assertTrue(item("p", "P", confidence = Confidence.LOW, claimChannel = ClaimChannel.PAGE).canAutoClaim)
        // 既不是 high、又没有 page 通道：没有包号来源，不给按钮
        assertFalse(item("b", "B", confidence = Confidence.MEDIUM).canAutoClaim)
        assertFalse(item("c", "C", freeType = FreeType.LIMITED).canAutoClaim)
        assertFalse(item("d", "D", claimStatus = ClaimStatus.CLAIMED).canAutoClaim)
        assertFalse(item("e", "E", endAt = now - 1).canAutoClaim)
    }

    @Test
    fun `按钮文案要说清楚是不是先校验`() {
        assertEquals("自动入库", item("a", "A").autoClaimLabel)
        assertEquals(
            "自动入库（先校验）",
            item("p", "P", confidence = Confidence.LOW, claimChannel = ClaimChannel.PAGE).autoClaimLabel,
        )
    }

    @Test
    fun `临期提醒只挑未领取且真的快结束的`() {
        val items = listOf(
            item("soon", "Soon", endAt = now + 2 * 3_600_000),
            item("far", "Far", endAt = now + 20 * 3_600_000),
            item("done", "Done", endAt = now + 2 * 3_600_000, claimStatus = ClaimStatus.CLAIMED),
            item("gone", "Gone", endAt = now - 1),
        )
        val soon = FreebieFiltering.expiringSoon(items, withinHours = 6, now = now)
        assertEquals(listOf("soon"), soon.map { it.id })
    }
}
