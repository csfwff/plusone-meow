package com.sszsj.plusone.automation.steam

/**
 * 商店页购买区的形态。规格 §4.4 要求"先看页面长什么样，再决定发不发请求"。
 *
 * 但**页面形态只是线索，不是许可**：CS2 这类常驻免费游戏页面上同样存在
 * `id="game_area_purchase_section_add_to_cart_54029"` + `input[name="subid"][value="54029"]`，
 * 而那是 $14.99 的 Prime 升级包（证据：`_research/page_730.html:1212-1233`）。
 * 所以这里只负责"读出页面上有哪些包号"，最终能不能发请求由 [SteamClaimEngine] 用
 * `appdetails` 的 -100% 硬校验来兜。
 */
enum class PageShape {
    /** 存在加购表单：可能是 -100% 限免，也可能是普通付费包，需要外部校验。 */
    ADD_TO_CART_FORM,

    /** 只有免费卡（常驻 F2P），只有 `#freeGameBtn` → `steam://run`。 */
    FREE_SECTION_ONLY,

    /** 页面异常 / 区域不可见。 */
    UNKNOWN,
}

data class PurchasePageShape(
    /** 来自 `id="game_area_purchase_section_add_to_cart_<subid>"` */
    val addToCartSectionIds: List<String> = emptyList(),
    /** 来自 `<form name="add_to_cart_<subid>">` */
    val formSubIds: List<String> = emptyList(),
    /** 加购表单内部真正的 `input[name="subid"]`（严格限定在 form 块内） */
    val formInputSubIds: List<String> = emptyList(),
    /** `AddFreeLicense(<n>)` 形式的内联调用（-100% 页面可能出现） */
    val addFreeLicenseArgs: List<String> = emptyList(),
    /** `[data-packageid]` / `[data-subid]` */
    val dataPackageIds: List<String> = emptyList(),
    /** `id="game_area_purchase_section_free_<appid>"` */
    val freeSectionAppIds: List<String> = emptyList(),
    /** `steam://run/<appid>` */
    val freeRunAppIds: List<String> = emptyList(),
) {
    val hasAddToCartForm: Boolean get() = addToCartSectionIds.isNotEmpty() || formSubIds.isNotEmpty()

    val hasFreeCard: Boolean get() = freeSectionAppIds.isNotEmpty() || freeRunAppIds.isNotEmpty()

    val shape: PageShape
        get() = when {
            hasAddToCartForm -> PageShape.ADD_TO_CART_FORM
            hasFreeCard -> PageShape.FREE_SECTION_ONLY
            else -> PageShape.UNKNOWN
        }

    /**
     * 候选包号，按可信度排序：
     * 1. 内联 `AddFreeLicense(n)`（只在限免页面出现，最直接）；
     * 2. 加购表单里的 `input[name=subid]`；
     * 3. 表单名 `add_to_cart_<n>`；
     * 4. `data-packageid`。
     */
    val candidateSubIds: List<String>
        get() = (addFreeLicenseArgs + formInputSubIds + formSubIds + dataPackageIds).distinct()

    /**
     * 通道二专用：需要"登录后才渲染出来的添加到库按钮"的页面，
     * 包号可能只在 data-packageid / AddFreeLicense 内联里。
     */
    val channelTwoSubIds: List<String>
        get() = (dataPackageIds + addFreeLicenseArgs).distinct()
}

object SubIdParser {

    private val sectionAddToCart = Regex("""id=["']game_area_purchase_section_add_to_cart_(\d+)["']""")
    private val formWithSubId = Regex("""<form[^>]*name=["']add_to_cart_(\d+)["'][^>]*>(.*?)</form>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val inputSubId = Regex("""name=["']subid["'][^>]*value=["'](\d+)["']""", RegexOption.IGNORE_CASE)
    private val inputSubIdReversed = Regex("""value=["'](\d+)["'][^>]*name=["']subid["']""", RegexOption.IGNORE_CASE)
    private val addFreeLicense = Regex("""AddFreeLicense\(\s*["']?(\d+)["']?""")
    private val dataPackageId = Regex("""data-(?:packageid|subid)=["'](\d+)["']""", RegexOption.IGNORE_CASE)
    private val freeSection = Regex("""id=["']game_area_purchase_section_free_(\d+)["']""")
    private val steamRun = Regex("""steam://run/(\d+)""")

    fun parse(html: String): PurchasePageShape {
        val forms = formWithSubId.findAll(html).toList()
        val formSubIds = forms.map { it.groupValues[1] }.distinct()
        // 关键：只在 form 块内部找 subid，绝不在整页裸抓（否则会抓到 DLC / 原声带的包号）
        val formInputs = forms.flatMap { form ->
            val inner = form.groupValues[2]
            (inputSubId.findAll(inner).map { it.groupValues[1] } +
                inputSubIdReversed.findAll(inner).map { it.groupValues[1] }).toList()
        }.distinct()

        return PurchasePageShape(
            addToCartSectionIds = sectionAddToCart.findAll(html).map { it.groupValues[1] }.distinct().toList(),
            formSubIds = formSubIds,
            formInputSubIds = formInputs,
            addFreeLicenseArgs = addFreeLicense.findAll(html).map { it.groupValues[1] }.distinct().toList(),
            dataPackageIds = dataPackageId.findAll(html).map { it.groupValues[1] }.distinct().toList(),
            freeSectionAppIds = freeSection.findAll(html).map { it.groupValues[1] }.distinct().toList(),
            freeRunAppIds = steamRun.findAll(html).map { it.groupValues[1] }.distinct().toList(),
        )
    }
}
