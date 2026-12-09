package com.sszsj.plusone.automation.steam

/**
 * `purchaseresultdetail` 的语义。
 *
 * 数值**全部**来自 SteamKit2 的 `EPurchaseResultDetail`（`_research/steamkit_purchaseresult.cs:426-512`），
 * 不是凭记忆写的；新增枚举时必须回到源码核对。
 *
 * 成功只有一个值：0（NoDetail）。这也是 ASF 的判定方式——它把 NoDetail / BadActivationCode /
 * DuplicateActivationCode 都记成 redeemed，而 HTTP 这条路上只有 0 会出现。
 */
object PurchaseResultDetail {

    const val NO_DETAIL = 0
    const val ALREADY_PURCHASED = 9
    const val TIMEOUT = 4
    const val INVALID_PACKAGE = 5
    const val INVALID_DATA = 7
    const val RESTRICTED_COUNTRY = 13
    const val REGION_NOT_SUPPORTED = 19
    const val STORE_BILLING_COUNTRY_MISMATCH = 23
    const val ACCOUNT_LOCKED = 44
    const val EXCEEDED_STEAM_LIMIT = 46
    const val OVERLAPPING_PACKAGES_IN_CART = 47
    const val OVERLAPPING_PACKAGES_IN_PENDING_TRANSACTION = 52
    const val RATE_LIMITED = 53

    private val success = setOf(NO_DETAIL)
    private val alreadyOwned = setOf(ALREADY_PURCHASED)
    private val rateLimited = setOf(RATE_LIMITED, EXCEEDED_STEAM_LIMIT)
    private val regionBlocked = setOf(RESTRICTED_COUNTRY, REGION_NOT_SUPPORTED, STORE_BILLING_COUNTRY_MISMATCH)
    private val packageInvalid = setOf(INVALID_PACKAGE, INVALID_DATA)
    private val overlapping = setOf(OVERLAPPING_PACKAGES_IN_CART, OVERLAPPING_PACKAGES_IN_PENDING_TRANSACTION)

    fun classify(code: Int): ClaimOutcome = when {
        code in success -> ClaimOutcome.Claimed
        code in alreadyOwned -> ClaimOutcome.AlreadyOwned
        code in rateLimited -> ClaimOutcome.RateLimited(91)
        code in regionBlocked -> ClaimOutcome.RegionBlocked(code)
        code in packageInvalid -> ClaimOutcome.PackageUnavailable(code)
        code == ACCOUNT_LOCKED -> ClaimOutcome.Failed(code, "账号被限制（AccountLocked）")
        code == TIMEOUT -> ClaimOutcome.Failed(code, "Steam 侧超时，可稍后重试")
        code in overlapping -> ClaimOutcome.Failed(code, "该内容已在购物车或待处理交易中")
        else -> ClaimOutcome.Failed(code, "Steam 返回未识别的结果码 $code")
    }
}

/**
 * 一次领取的最终结论。
 *
 * 设计约束（规格 §11 第 5 条）：每个分支都要能说清"为什么失败、用户下一步做什么"，
 * 所以这里不是简单的 success/fail，而是把恢复动作也编码进去。
 */
sealed interface ClaimOutcome {

    /** 授权已添加。注意不能承诺"永久入库"（规格 §10 第 9/10 条）。 */
    data object Claimed : ClaimOutcome

    /** 已拥有，幂等，按成功处理。 */
    data object AlreadyOwned : ClaimOutcome

    data class RateLimited(val cooldownMinutes: Int) : ClaimOutcome

    data object NeedLogin : ClaimOutcome

    data object CaptchaNeeded : ClaimOutcome

    /** 包号无效 / 已下架 / 限区，不要重试。 */
    data class PackageUnavailable(val code: Int? = null) : ClaimOutcome

    data class RegionBlocked(val code: Int? = null) : ClaimOutcome

    data class Failed(val code: Int?, val message: String) : ClaimOutcome

    /** 交给用户：附一句人话说明该点什么。 */
    data class NeedManual(val reason: String) : ClaimOutcome

    /** 预算/前置条件未满足，什么都没发出去。 */
    data class Skipped(val reason: String, val retryAfterMillis: Long = 0L) : ClaimOutcome

    val isTerminalSuccess: Boolean
        get() = this is Claimed || this is AlreadyOwned
}
