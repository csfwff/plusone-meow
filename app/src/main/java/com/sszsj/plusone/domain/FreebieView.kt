package com.sszsj.plusone.domain

import com.sszsj.plusone.core.TimeUtil

/** 列表/详情共用的视图模型（已解析枚举、已算好过期状态）。 */
data class FreebieView(
    val id: String,
    val platform: Platform,
    val title: String,
    val url: String,
    val freeType: FreeType,
    val status: ItemStatus,
    val startAt: Long?,
    val endAt: Long?,
    val source: String,
    val confidence: Confidence,
    val fetchedAt: Long?,
    val appId: String?,
    val subId: String?,
    val originalPrice: String?,
    val isF2pConversion: Boolean,
    val claimChannel: ClaimChannel,
    val claimStatus: ClaimStatus,
    val lastSeen: Long,
    /** 采集端给出的原始标题，用于诊断 */
    val rawPlatform: String,
) {
    val isExpired: Boolean
        get() = status == ItemStatus.EXPIRED ||
            (endAt != null && endAt < System.currentTimeMillis())

    val remainingText: String?
        get() = TimeUtil.remainingText(endAt)

    /** 是否允许出现"自动入库"按钮：keep + high + 非过期 + 未领取。 */
    val canAutoClaim: Boolean
        get() = freeType == FreeType.KEEP &&
            confidence == Confidence.HIGH &&
            !isExpired &&
            claimStatus != ClaimStatus.CLAIMED

    /** 是否值得给"去领"按钮（keep/limited/key 都值得点，DLC/unknown 只给链接）。 */
    val isWorthClaiming: Boolean
        get() = freeType == FreeType.KEEP || freeType == FreeType.LIMITED || freeType == FreeType.KEY
}
