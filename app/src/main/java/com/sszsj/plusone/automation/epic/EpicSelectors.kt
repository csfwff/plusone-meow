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
)

@Serializable
data class EpicTexts(
    @SerialName("inLibrary") val inLibrary: List<String> = listOf("已在库中", "在游戏库中查看"),
    @SerialName("success") val success: List<String> = listOf("感谢", "收据", "订单确认"),
    /**
     * CTA 的文案兜底。
     *
     * 2026-12-09 真机实测：`[data-testid="purchase-cta-button"]` 在 `petit-planet-5f821d`
     * 的页面上**已经不存在**了（页面照常渲染「获取」）。选择器外置就是为了这种事，
     * 但外置解决不了"线上已经变了"，所以保留文案兜底，并同时准备中英两套。
     * 文案只用来**兜底**，命中后仍要求元素可见且未 disabled。
     */
    @SerialName("get") val get: List<String> = listOf("获取", "立即获取", "Get"),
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
