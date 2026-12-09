package com.sszsj.plusone.automation.steam

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 把 `POST /freelicense/addfreelicense/{subID}` 的响应翻译成结论。
 *
 * 响应形态极不稳定（ASF 原话：有时是 `[]`，有时是 `{"purchaseresultdetail":N}`，
 * 有时是 `{"error":"..."}`，有时是 null）。判定顺序必须是：
 * HTTP 状态码 → 是否 HTML（登录墙）→ JSON 结构。
 */
object PurchaseResponseParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(httpCode: Int, body: String?, loggedIn: Boolean): ClaimOutcome {
        when (httpCode) {
            // 未登录时对任何 subID 都 404（用户实测 sub/1、sub/999999 亦然）。
            // 已登录还 404，说明是包本身不可用，不能拿去提示"去登录"。
            404 -> return if (loggedIn) {
                ClaimOutcome.PackageUnavailable()
            } else {
                ClaimOutcome.NeedLogin
            }

            401 -> return ClaimOutcome.NeedLogin
            403 -> return ClaimOutcome.NeedManual("Steam 返回 403，可能是年龄门或地区限制")
            429 -> return ClaimOutcome.RateLimited(91)
            in 500..599 -> return ClaimOutcome.Failed(httpCode, "Steam 服务端错误（HTTP $httpCode）")
        }

        if (httpCode !in 200..299) {
            return ClaimOutcome.Failed(httpCode, "意外的 HTTP 状态码 $httpCode")
        }

        val text = body?.trim().orEmpty()
        if (text.isEmpty()) return ClaimOutcome.NeedManual("Steam 返回空响应，请在授权页确认结果")
        if (text.startsWith("<")) return ClaimOutcome.NeedLogin

        val element = runCatching { json.parseToJsonElement(text) }.getOrNull()
            ?: return ClaimOutcome.NeedManual("Steam 返回了无法解析的内容")

        if (element !is JsonObject) {
            // `[]`：ASF 把它当 NoDetail 记成功，但那等于"没看到任何结果就宣布成功"。
            // 这里更保守：交给用户去授权页确认。
            return ClaimOutcome.NeedManual("Steam 返回了空结果（[]），请到 account/licenses 确认是否已添加")
        }

        val detail = element["purchaseresultdetail"]?.jsonPrimitive?.intOrNull
        if (detail != null) return PurchaseResultDetail.classify(detail)

        val error = element["error"]?.jsonPrimitive?.contentOrNullSafe()
        if (error != null) {
            return when {
                error.contains("rate limited", ignoreCase = true) -> ClaimOutcome.RateLimited(91)
                error.isBlank() -> ClaimOutcome.NeedManual("Steam 返回了空错误，无法判定")
                else -> ClaimOutcome.Failed(null, "Steam 拒绝：$error")
            }
        }

        return ClaimOutcome.NeedManual("无法识别的响应：${text.take(160)}")
    }

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
        runCatching { content }.getOrNull()

    /** 解析 `appdetails` 响应里的关键字段。 */
    fun parseAppDetails(appId: String, body: String?): SteamAppDetails? {
        val text = body?.trim().orEmpty()
        if (text.isEmpty()) return null
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val node = root[appId]?.jsonObject ?: return null
        val success = node["success"]?.jsonPrimitive?.booleanOrNull ?: false
        if (!success) return null
        val data = node["data"]?.jsonObject ?: return null
        val price = data["price_overview"]?.jsonObject
        return SteamAppDetails(
            appId = appId,
            name = data["name"]?.jsonPrimitive?.contentOrNullSafe(),
            isFree = data["is_free"]?.jsonPrimitive?.booleanOrNull ?: false,
            discountPercent = price?.get("discount_percent")?.jsonPrimitive?.intOrNull ?: 0,
            finalPriceCents = price?.get("final")?.jsonPrimitive?.longOrNull,
            originalPriceCents = price?.get("initial")?.jsonPrimitive?.longOrNull,
        )
    }

    /** 解析 `dynamicstore/userdata/`，只关心已拥有的 app id。 */
    fun parseOwnedApps(body: String?): Set<Long>? {
        val text = body?.trim().orEmpty()
        if (text.isEmpty()) return null
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val owned = root["rgOwnedApps"] ?: return null
        val array = owned as? kotlinx.serialization.json.JsonArray ?: return null
        return array.mapNotNull { it.jsonPrimitive.longOrNull }.toSet()
    }
}

/** `appdetails` 里我们实际用得上的字段。 */
data class SteamAppDetails(
    val appId: String,
    val name: String?,
    val isFree: Boolean,
    val discountPercent: Int,
    val finalPriceCents: Long?,
    val originalPriceCents: Long?,
) {
    /**
     * "当前正在 -100% 限免"的硬判据（与采集端同一套，规格 §6.1）。
     *
     * 注意不能用 `is_free`：常驻 F2P 游戏 `is_free == true` 且没有 `price_overview`，
     * 那不是"喜加一"。
     */
    fun isFreeToKeepNow(): Boolean =
        discountPercent >= 100 && finalPriceCents != null && finalPriceCents == 0L
}
