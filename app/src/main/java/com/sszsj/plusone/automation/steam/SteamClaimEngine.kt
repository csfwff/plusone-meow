package com.sszsj.plusone.automation.steam

import com.sszsj.plusone.core.Clock
import com.sszsj.plusone.data.settings.SettingsStore
import com.sszsj.plusone.domain.FreeType
import com.sszsj.plusone.domain.FreebieView
import com.sszsj.plusone.domain.Platform

/**
 * Steam 入库编排。
 *
 * 顺序是刻意的，每一步都在"还没发请求"时就能否掉：
 * 1. 功能开关 → 2. 硬校验（真 -100% 吗）→ 3. 登录态 → 4. 包号 → 5. 配额 → 6. 发请求。
 *
 * 第 2 步是 v0.6 §4.4 那条 DOM 判据的补丁：页面上的 `add_to_cart_<subid>` 表单
 * 在常驻免费游戏页面上指向的是**付费包**（CS2 的 `54029` = $14.99 Prime），
 * 所以只有 `appdetails` 确认当前确实 -100% 且 0 元，才允许往下走。
 */
class SteamClaimEngine(
    private val endpoints: SteamEndpoints = SteamEndpoints(),
    private val quotaStore: QuotaStore,
    private val quotaPolicy: QuotaPolicy = QuotaPolicy(),
    private val settings: SettingsStore,
    private val clock: () -> Long = { Clock.now() },
) {

    /** 配额/冷却的一次快照，给 UI 展示。 */
    fun quotaSnapshot(): QuotaDecision {
        val now = clock()
        return quotaPolicy.evaluate(quotaStore.history(), quotaStore.pausedUntil(), now)
    }

    suspend fun claim(item: FreebieView, allowChannelTwo: Boolean = false): ClaimOutcome {
        if (item.platform != Platform.STEAM) return ClaimOutcome.Skipped("不是 Steam 条目")

        if (item.freeType != FreeType.KEEP) {
            return ClaimOutcome.NeedManual("${item.freeType.raw} 类型不进入自动入库（只有 keep 可以）")
        }
        if (item.claimStatus == com.sszsj.plusone.domain.ClaimStatus.CLAIMED) {
            return ClaimOutcome.AlreadyOwned
        }

        val appId = item.appId?.takeIf { it.isNotBlank() } ?: extractAppId(item.url)
        if (appId == null) return ClaimOutcome.NeedManual("条目里没有 app id，无法校验")

        return claimApp(appId, item.subId, allowChannelTwo)
    }

    /**
     * 按 app id 执行一次入库。
     *
     * 诊断页也走这里，这样"手动验证一次"和"列表里自动领"是同一条代码路径，
     * 不会出现"诊断能跑、列表不能跑"的假象。
     */
    suspend fun claimApp(
        appId: String,
        knownSubId: String? = null,
        allowChannelTwo: Boolean = true,
    ): ClaimOutcome {
        val state = settings.state.value
        if (!state.riskAccepted) return ClaimOutcome.NeedManual("请先在设置里确认风险说明")
        if (!state.steamAutoClaimEnabled) return ClaimOutcome.NeedManual("Steam 自动入库默认关闭，请先在设置里打开")

        // —— 硬校验：这一步是安全闸门，宁可多一个请求也不误发 ——
        val details = endpoints.appDetails(appId)
            ?: return ClaimOutcome.NeedManual("拿不到商店信息（可能网络或地区问题）")

        val freeToKeepNow = details.isFreeToKeepNow()
        if (!freeToKeepNow && !details.isFree) {
            return ClaimOutcome.NeedManual(
                "当前不是 100% 限免（折扣 ${details.discountPercent}%），没有免费包可领",
            )
        }

        if (!endpoints.isLoggedIn()) return ClaimOutcome.NeedLogin

        val resolution = resolveSubIdOrNull(knownSubId, appId, allowChannelTwo)
        val subId = resolution?.first
        val source = resolution?.second

        if (details.isFree && !freeToKeepNow) {
            // 常驻 F2P：只有页面上**真的渲染出**「添加到库」并把包号内联在
            // AddFreeLicense(n) 里才允许动（实测 app 2073620 就是这种形态）。
            // 拿不到这条证据就交还用户——常驻免费页面上的加购表单可能是付费包。
            if (subId == null || source != SubIdSource.PAGE_INLINE) {
                return ClaimOutcome.NeedManual(
                    "常驻免费游戏：登录后页面上没有可用的「添加到库」按钮，请手动处理",
                )
            }
        } else if (subId == null) {
            return ClaimOutcome.NeedManual("没拿到可用的包号，请到商店页手动确认")
        }

        val now = clock()
        val decision = quotaPolicy.evaluate(quotaStore.history(), quotaStore.pausedUntil(), now)
        if (!decision.allowed) return ClaimOutcome.Skipped(decision.reason, decision.retryAfterMillis)

        // 失败请求也计入配额：Steam 的限额按"尝试"算
        quotaStore.recordAttempt(now)

        val outcome = endpoints.claimFreeLicense(subId!!)
        if (outcome is ClaimOutcome.RateLimited) {
            quotaStore.pause(now + quotaPolicy.config().cooldownMillis)
        }

        // `[]` 这类"没信息"的响应，靠页面变化复核一次（真机实测：领完后
        // 页面里的 AddFreeLicense(n) 会消失、按钮变成"在库中"）
        if (outcome is ClaimOutcome.NeedManual) {
            val html = endpoints.storePage(appId)
            if (html != null) {
                val shape = SubIdParser.parse(html)
                if (ClaimVerifier.looksOwnedAfterClaim(shape, subId)) {
                    return ClaimOutcome.AlreadyOwned
                }
            }
        }
        return outcome
    }

    /**
     * 包号解析顺序（规格 §4.4，按真机实测修正）：
     * 1. 采集端预解析的 `extra.sub_id`；
     * 2. 登录态商店页里**内联**的 `AddFreeLicense(n)` —— 实测 app 2073620 的
     *    「添加到库」按钮就是 `onclick="AddFreeLicense( 1268275, ... )"`，包号直接可读；
     * 3. `data-packageid`；
     * 4. 加购表单里的 `subid`（这条最弱：CS2 页面上它指向 $14.99 的 Prime 包）。
     *
     * 通道二只读页面、不点按钮：能读到 JSON 就绝不靠"点完算成功"。
     */
    suspend fun resolveSubId(
        item: FreebieView,
        appId: String,
        allowChannelTwo: Boolean,
    ): Pair<String, SubIdSource>? =
        resolveSubIdOrNull(item.subId, appId, allowChannelTwo)

    private suspend fun resolveSubIdOrNull(
        knownSubId: String?,
        appId: String,
        allowChannelTwo: Boolean,
    ): Pair<String, SubIdSource>? {
        knownSubId?.takeIf { it.isNotBlank() }?.let { return it to SubIdSource.COLLECTOR }

        val state = settings.state.value
        if (!allowChannelTwo || !state.steamChannelTwoEnabled) return null

        val html = endpoints.storePage(appId) ?: return null
        val shape = SubIdParser.parse(html)

        shape.addFreeLicenseArgs.firstOrNull()?.let { return it to SubIdSource.PAGE_INLINE }
        shape.dataPackageIds.firstOrNull()?.let { return it to SubIdSource.PAGE_INLINE }
        shape.formInputSubIds.firstOrNull()?.let { return it to SubIdSource.PAGE_FORM }
        shape.formSubIds.firstOrNull()?.let { return it to SubIdSource.PAGE_FORM }
        return null
    }

    /** 登录态商店页的购买区形态，给诊断页展示，也用来决定通道二是否可行。 */
    suspend fun inspectPage(appId: String): Pair<PurchasePageShape, String>? {
        val html = endpoints.storePage(appId) ?: return null
        return SubIdParser.parse(html) to html
    }

    companion object {
        private val appUrlRegex = Regex("""/app/(\d+)""")

        fun extractAppId(url: String): String? =
            appUrlRegex.find(url)?.groupValues?.getOrNull(1)
    }
}

/** 包号是从哪儿读出来的。只有 [PAGE_INLINE] 能给常驻免费游戏兜底。 */
enum class SubIdSource { COLLECTOR, PAGE_INLINE, PAGE_FORM }
