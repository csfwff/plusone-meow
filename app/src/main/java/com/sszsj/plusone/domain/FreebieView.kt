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
    /** 手游赠品（Epic 移动端）：WebView 里点不出结果，只能去移动端领。 */
    val isMobile: Boolean = false,
    /** Unity 等平台的当周优惠码：下单时必须输入，读出来给用户看。 */
    val coupon: String? = null,
    val claimChannel: ClaimChannel,
    val claimStatus: ClaimStatus,
    val lastSeen: Long,
    /** 采集端给出的原始标题，用于诊断 */
    val rawPlatform: String,
    /** 封面图，可能为空 */
    val imageUrl: String? = null,
) {
    val isExpired: Boolean
        get() = status == ItemStatus.EXPIRED ||
            (endAt != null && endAt < System.currentTimeMillis())

    val remainingText: String?
        get() = TimeUtil.remainingText(endAt)

    /**
     * 是否允许出现"自动入库"按钮。
     *
     * v0.6 原本写"只有 keep + high 可以"。但采集端跑在 Actions 上是**未登录**的，
     * 而未登录的 F2P 页面没有 `AddFreeLicense(...)`，所以这类条目永远拿不到 high
     * —— 结果就是通道二在列表里永远不出现。
     *
     * 真正的安全闸门不在 confidence 这个采集端自评字段上，而在引擎里：
     * 1. 发请求前 `appdetails` 必须确认当前确实免费；
     * 2. 常驻 F2P 必须从**本机登录态页面**读到内联的 `AddFreeLicense(n)`（`PAGE_INLINE`）才允许发。
     *
     * 所以这里放行 `claimChannel == PAGE`（即采集端只看到免费卡、包号要客户端自己读）的条目，
     * 按钮文案会标明"先校验"。
     */
    /**
     * 能不能走**自动入库**。
     *
     * 必须限定 Steam：自动入库引擎（addfreelicense + 包号校验）只对 Steam 有效。
     * 之前没限定，Fab 这种"一手接口 + high 置信度"的条目会错误地出现「入库」按钮，
     * 点下去却调用 Steam 引擎——那是彻底错的按钮。
     */
    val canAutoClaim: Boolean
        get() = platform == Platform.STEAM &&
            freeType == FreeType.KEEP &&
            !isExpired &&
            claimStatus != ClaimStatus.CLAIMED &&
            (confidence == Confidence.HIGH || claimChannel == ClaimChannel.PAGE)

    /** 按钮文案：高可信的直接领，其余的先校验再领（说的是真话，不是装饰）。 */
    val autoClaimLabel: String
        get() = if (confidence == Confidence.HIGH) "自动入库" else "自动入库（先校验）"

    /** 为什么没有自动入库按钮——详情页要能解释清楚。 */
    fun autoClaimBlockReason(): String? = when {
        claimStatus == ClaimStatus.CLAIMED -> "你已标记为领取。"
        isExpired -> "条目已过期。"
        platform != Platform.STEAM -> "只有 Steam 支持自动入库，其它平台请打开领取页。"
        freeType != FreeType.KEEP -> "${freeType.raw} 类型不进入自动入库（只有 keep 可以）。"
        confidence == Confidence.HIGH || claimChannel == ClaimChannel.PAGE -> null
        else -> "没有可用包号，只能手动领取。"
    }

    /** 是否值得给"去领"按钮（keep/limited/key 都值得点，DLC/unknown 只给链接）。 */
    val isWorthClaiming: Boolean
        get() = freeType == FreeType.KEEP || freeType == FreeType.LIMITED || freeType == FreeType.KEY
}
