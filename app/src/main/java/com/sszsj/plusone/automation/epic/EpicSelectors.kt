package com.sszsj.plusone.automation.epic

import android.content.Context
import com.sszsj.plusone.data.model.JsonHolder
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Epic 页面选择器配置。
 *
 * 全部外置（规格 §11 第 3 条）：代码只负责读取与匹配，不放任何 `[data-testid=...]` 字面量。
 * 默认值来自 `assets/epic-selectors.json`，可被数据仓库里的同名文件热更新覆盖。
 */
@Serializable
data class EpicSelectorsFile(
    val version: Int = 1,
    val note: String? = null,
    val productUrlTemplate: String = "https://store.epicgames.com/zh-CN/p/{slug}",
    val selectors: EpicSelectors = EpicSelectors(),
    val texts: EpicTexts = EpicTexts(),
    val timeouts: EpicTimeouts = EpicTimeouts(),
) {
    fun productUrl(slug: String): String = productUrlTemplate.replace("{slug}", slug)
}

@Serializable
data class EpicSelectors(
    /** PDP 主按钮。SSR 时带 disabled，hydrate 后才启用——必须等 disabled 消失。 */
    val ctaButton: String = "[data-testid=\"purchase-cta-button\"]",
    val addToCartButton: String = "[data-testid=\"add-to-cart-cta-button-pdp-sidebar\"]",
    val checkoutButton: String = "[data-testid=\"checkout-button\"]",
    val confirmButton: String = "[data-testid=\"confirm-order-button\"]",
    /** 结算容器是运行时注入的跨域 iframe，WebView 点不进去。 */
    val purchaseContainer: String = "#webPurchaseContainer, iframe[src*=\"purchase\"]",
    val captcha: String = "iframe[src*=\"hcaptcha\"], #hcaptcha-box, .h-captcha",
    val loginWall: String = "[data-testid=\"sign-in-button\"], a[href*=\"id.epicgames.com\"]",
    val ownedIndicator: String = "[data-testid=\"purchase-cta-button\"][disabled]",
    /**
     * 限时 0 元那条路会先弹一个弹窗。
     * 这里用通用特征（role/aria）而不是某个具体 testid——弹窗结构比主按钮更容易变。
     */
    val dialog: String = "[role=\"dialog\"], [aria-modal=\"true\"], [data-testid=\"purchase-modal\"]",

    /**
     * 首次领取时必须勾选的 EULA 勾选框。
     *
     * 来自 vogler/free-games-claimer 的实测：不勾这个，后面的「添加到库 / 下单」永远是 disabled，
     * 表现就是"点了没反应"。两个参考实现都点了这个 id。
     */
    val eulaCheckbox: String = "input#agree",
)

@Serializable
data class EpicTexts(
    @SerialName("inLibrary") val inLibrary: List<String> = listOf("已在库中", "在游戏库中查看"),
    @SerialName("success") val success: List<String> = listOf(
        "感谢", "感谢你的订单", "感谢您的订单", "收据", "订单确认",
        "Thanks for your order", "Thank you", "Receipt",
    ),
    /**
     * CTA 的文案兜底。
     *
     * 2026-12-09 真机实测：`[data-testid="purchase-cta-button"]` 在 `petit-planet-5f821d`
     * 的页面上**已经不存在**了（页面照常渲染「获取」）。选择器外置就是为了这种事，
     * 但外置解决不了"线上已经变了"，所以保留文案兜底，并同时准备中英两套。
     * 文案只用来**兜底**，命中后仍要求元素可见且未 disabled。
     */
    @SerialName("get") val get: List<String> = listOf("获取", "立即获取", "Get"),

    /**
     * 限时 0 元的弹窗里那颗按钮的文案。
     *
     * 用户实测描述："限时免费的会先弹窗，然后添加到库"。弹窗结构未知，
     * 所以这里给足候选文案，代码只按文案找可点击元素，不猜 DOM 层级。
     */
    @SerialName("confirm") val confirm: List<String> = listOf(
        "添加到库", "添加至库", "确认", "确认订单", "下单", "继续",
        "Add to Library", "Confirm", "Place Order", "Continue",
    ),

    /**
     * 点完「获取」之后可能依次出现的中间按钮。
     *
     * 顺序依据 vogler/free-games-claimer 的真实序列：
     * Continue（年龄门/设备不支持）→ Yes, buy now（含已拥有内容）→ Accept（EULA）→ Add to library（浮层）
     */
    @SerialName("afterGet") val afterGet: List<String> = listOf(
        "添加到库", "添加至库", "Add to library",
        "继续", "Continue",
        "是，立即购买", "仍要购买", "Yes, buy now",
        "接受", "同意", "Accept", "I Accept",
        "确认", "下单", "Place Order", "确认订单",
    ),

    /** EULA 正文特征：出现这些词才去找勾选框。 */
    @SerialName("eulaHints") val eulaHints: List<String> = listOf(
        "end user license agreement", "最终用户许可协议", "终端用户许可协议", "用户许可协议",
    ),

    /** EULA 弹窗里的"接受"按钮文案。 */
    @SerialName("acceptTexts") val acceptTexts: List<String> = listOf(
        "接受", "同意", "Accept", "I Accept", "确认", "Agree",
    ),
)

@Serializable
data class EpicTimeouts(
    val stepMillis: Long = 10_000,
    val settleMillis: Long = 800,
)

object EpicSelectorsLoader {

    private const val ASSET_NAME = "epic-selectors.json"

    fun load(context: Context, overrideJson: String? = null): EpicSelectorsFile {
        overrideJson?.let { json ->
            runCatching { parse(json) }.getOrNull()?.let { return it }
        }
        val text = runCatching {
            context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return EpicSelectorsFile()
        return runCatching { parse(text) }.getOrElse { EpicSelectorsFile() }
    }

    fun parse(json: String): EpicSelectorsFile =
        JsonHolder.json.decodeFromString(EpicSelectorsFile.serializer(), json)
}
