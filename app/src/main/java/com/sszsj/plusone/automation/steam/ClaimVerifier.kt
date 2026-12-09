package com.sszsj.plusone.automation.steam

/**
 * 领取后的"事后核验"。
 *
 * 背景：`/freelicense/addfreelicense/{subID}` 有时会返回 `[]`（空数组）。
 * ASF 把 `[]` 当成 NoDetail 记成功，但那等于"什么都没看到就宣布成功"。
 * 真机实测过（app 2073620）：返回 `[]` 之后，商店页从「添加到库」变成「在库中」，
 * 页面里那条 `AddFreeLicense( 1268275, ... )` 也消失了。
 *
 * 所以判定改成"看页面变化"：
 * - 之前页面里有该包号的 `AddFreeLicense(n)` / `data-packageid`，**现在没有了** → 已入库；
 * - 页面压根没渲染出购买区 → 不下结论（返回 false，交给用户）。
 *
 * 这比"相信 `[]`"可靠，也比"读库列表"可靠——F2P 授权不一定会出现在库列表里（规格 §10 第 9 条）。
 */
object ClaimVerifier {

    fun looksOwnedAfterClaim(shape: PurchasePageShape, subId: String): Boolean {
        // 页面必须真的渲染出了购买区，否则任何"没有"都可能是加载失败
        val rendered = shape.hasFreeCard || shape.hasAddToCartForm
        if (!rendered) return false
        return shape.addFreeLicenseArgs.none { it == subId } &&
            shape.dataPackageIds.none { it == subId }
    }
}
