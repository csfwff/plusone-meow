package com.sszsj.plusone.automation.web

import android.content.Context
import com.sszsj.plusone.data.model.JsonHolder
import kotlinx.serialization.Serializable

/**
 * 通用网页领取的"配置档"。
 *
 * Steam 用原生端点、Epic 有自己的一套，剩下的 GOG / IndieGala / itch.io 形态各异，
 * 共同点是**都只有网页**。与其给每家写一个状态机，不如把差异抽成配置：
 * 登录怎么认、按钮叫什么、成功后页面长什么样。
 *
 * 全部按文案匹配（不猜 DOM），命中后仍要求元素可见且未 disabled；
 * 认不出就交还用户，绝不盲点。
 */
@Serializable
data class ClaimProfile(
    val id: String,
    val label: String,
    /**
     * 领取入口页。为空时用条目自己的 URL。
     *
     * GOG 的赠品不是商品页上的按钮，而是**首页横幅**：登录后首页会出现一个领取横幅，
     * 点一下就自动入库（用户实测描述）。所以 GOG 这条必须固定打开首页。
     */
    val entryUrl: String? = null,
    /** 领取按钮文案（中英都列上，匹配是精确相等）。 */
    val ctaTexts: List<String>,
    /** 点击后可能出现的弹窗里，确认按钮的文案。 */
    val confirmTexts: List<String> = emptyList(),
    /**
     * 确认按钮的结构定位，文案匹配不到时再用。
     *
     * itch 下载页的提交按钮文案会随项目类型变：普通游戏是「Claim game」，
     *  Horror Game 条目是「Claim Horror Game」（2026-12-26 真机踩到，只认文案会把它当成功）。
     * 但它始终是 form[action*="claim-key"] 里的提交按钮，用结构定位最稳。
     */
    val confirmSelector: String? = null,
    /** 领取成功后页面出现的文案。 */
    val successTexts: List<String> = emptyList(),
    /** 已拥有时页面出现的文案。 */
    val ownedTexts: List<String> = emptyList(),
    /** 弹窗容器特征。 */
    val dialogSelector: String = "[role=\"dialog\"], [aria-modal=\"true\"]",
    /** 桌面 UA 模式：Fab 与 Epic 同一套结算体系，桌面页更稳。 */
    val desktop: Boolean = false,
    /** 人机验证特征（只认真正渲染出来的 widget）。 */
    val captchaSelector: String =
        "iframe[src*=\"hcaptcha\"], iframe[src*=\"recaptcha\"], .g-recaptcha, .h-captcha",
)

@Serializable
data class ClaimProfilesFile(val profiles: List<ClaimProfile> = emptyList())

object ClaimProfiles {

    private const val ASSET = "claim-profiles.json"

    /** 兜底默认值：万一 assets 读不到也不能停摆。 */
    private val fallback = listOf(
        ClaimProfile(
            id = "indiegala",
            label = "IndieGala",
            ctaTexts = listOf("领取", "免费领取", "Get", "Get it free", "Claim", "Add to library"),
            confirmTexts = listOf("确认", "领取", "Claim", "Confirm", "Add to library", "OK"),
            successTexts = listOf("已在库", "已添加", "成功", "Success", "Added"),
            ownedTexts = listOf("已在库", "已拥有", "In library", "Already"),
        ),
        ClaimProfile(
            id = "itch",
            label = "itch.io",
            ctaTexts = listOf("Download or claim", "Download Now", "Download now", "Download", "下载", "Claim", "Claim game"),
            confirmTexts = listOf("No thanks, just take me to the downloads", "No thanks", "Claim game", "Claim"),
            confirmSelector = "form[action*=\"claim-key\"] button, form[action*=\"claim-key\"] input[type=\"submit\"]",
            successTexts = listOf("You claimed this", "This page is linked to the account", "now linked to your account", "You own this", "已拥有"),
            ownedTexts = listOf("You claimed this", "This page is linked to the account", "now linked to your account", "You own this", "已拥有"),
        ),
        ClaimProfile(
            id = "fanatical",
            label = "Fanatical",
            // 流程未实测：Fanatical 的免费 key 通常要 加购 → 0 元结算 → 邮箱收 key，
            // 比 itch 重一个量级。这里只保证"认得出按钮就点"，认不出立刻交还用户。
            ctaTexts = listOf("Add to cart", "Add to basket", "Get free game", "Claim", "Buy now"),
            confirmTexts = listOf("Continue", "Checkout", "Place order", "Complete order", "Confirm", "Proceed"),
            successTexts = listOf("Order complete", "Your keys"),
            ownedTexts = listOf("Order complete", "Your keys"),
        ),
        ClaimProfile(
            id = "stove",
            label = "Stove",
            // 真机抓取（2026-12-11）：Stove 商品页的入库按钮文案是 "Add to Library"，
            // 已入库的页面显示 "In Library"。只认这两句，认不出就交还用户。
            ctaTexts = listOf("Add to Library", "Add to library", "무료"),
            confirmTexts = listOf("Add to Library", "Add to library", "Confirm", "OK", "확인"),
            successTexts = listOf("In Library", "In library", "已拥有"),
            ownedTexts = listOf("In Library", "In library", "已拥有"),
        ),        ClaimProfile(
            id = "fab",
            label = "Fab",
            // Fab 是 Epic 的素材市场，同一套 Epic 账号；免费素材同样是"加入库"。
            ctaTexts = listOf("Add to library", "Add to cart", "Claim", "Get"),
            confirmTexts = listOf("Continue", "Confirm", "Add to library", "Place order"),
            successTexts = listOf("In library", "Added to library", "已在库"),
            ownedTexts = listOf("In library", "Added to library", "已在库"),
        ),
        ClaimProfile(
            id = "gog",
            label = "GOG",
            // 真机实测（2026-12-26，Memoria）：领取入口是**首页横幅**上的「添加到游戏库」，
            // 商品详情页上没有这个按钮（在详情页找按钮会报"找不到"）。
            // 所以不管条目 URL 是什么都从首页进，横幅点击后直接入库。
            entryUrl = "https://www.gog.com/",
            ctaTexts = listOf(
                "添加到游戏库", "免费领取", "立即领取", "领取",
                "Claim", "Add to library", "Get it free",
            ),
            confirmTexts = listOf("确认", "Continue", "Confirm", "Add to library", "OK", "接受"),
            // 真机实测（2026-12-26）：GOG 点击后横幅区域更新为
            // "Success! Memoria was added to your library."
            successTexts = listOf(
                "was added to your library", "已在库", "已添加到游戏库", "在我的游戏库",
                "Go to my library", "In library", "Owned",
            ),
            ownedTexts = listOf("已在库", "在我的游戏库", "Go to my library", "In library", "Owned"),
        ),
    )

    fun load(context: Context): List<ClaimProfile> {
        val text = runCatching {
            context.assets.open(ASSET).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return fallback
        val parsed = runCatching {
            JsonHolder.json.decodeFromString(ClaimProfilesFile.serializer(), text).profiles
        }.getOrNull()
        return parsed?.takeIf { it.isNotEmpty() } ?: fallback
    }

    fun find(context: Context, platformRaw: String): ClaimProfile? =
        load(context).firstOrNull { it.id.equals(platformRaw, ignoreCase = true) }
}
