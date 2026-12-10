package com.sszsj.plusone.automation.search

import com.sszsj.plusone.data.model.JsonHolder
import com.sszsj.plusone.data.remote.HttpClients
import com.sszsj.plusone.domain.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class SearchResult(
    val platform: Platform,
    val title: String,
    val url: String,
    val priceText: String? = null,
    val imageUrl: String? = null,
    val appId: String? = null,
    val owned: Boolean? = null,
)

sealed interface SearchOutcome {
    data class Found(val results: List<SearchResult>) : SearchOutcome

    /** 关键词搜不到时，降级成"打开商店自己的搜索页"，思路与主备降级一致。 */
    data class Fallback(val url: String, val reason: String) : SearchOutcome
    data class Failed(val message: String) : SearchOutcome
}

/**
 * 手动逃生舱的原生搜索（规格 §4.2）。
 *
 * 两个平台各用自己的公开搜索接口：
 * - Steam `storesearch`：免登录，返回 id/name/price.final(分)/tiny_image；
 * - Epic `Catalog.searchStore`：免登录，但 `keywords` 是**严格子串**匹配，
 *   中文和长词组经常返回空 —— 所以先按空格取首词，仍为空就降级到商店搜索页。
 *
 * 两个客户端刻意分开：Steam 从国内移动网络常常 6~10 秒才连上（实测），
 * 用短超时只会把它自己判死；慢的是 Epic 的 GraphQL，所以只有它用短超时。
 */
class StoreSearch(
    private val steamClient: OkHttpClient = HttpClients.plain,
    private val epicClient: OkHttpClient = HttpClients.search,
) {

    suspend fun searchSteam(term: String): SearchOutcome = withContext(Dispatchers.IO) {
        if (term.isBlank()) return@withContext SearchOutcome.Failed("关键词为空")
        val encoded = java.net.URLEncoder.encode(term, "UTF-8")
        val url = "https://store.steampowered.com/api/storesearch/?term=$encoded&cc=cn&l=schinese"
        runCatching {
            steamClient.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) return@withContext SearchOutcome.Failed("HTTP ${response.code}")
                val text = response.body?.string().orEmpty()
                val root = JsonHolder.json.parseToJsonElement(text).jsonObject
                val items = root["items"] as? JsonArray ?: JsonArray(emptyList())
                val results = items.mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val id = item["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                    val name = item["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val price = item["price"]?.jsonObject
                    val finalCents = price?.get("final")?.jsonPrimitive?.intOrNull
                    SearchResult(
                        platform = Platform.STEAM,
                        title = name,
                        url = "https://store.steampowered.com/app/$id/",
                        // 拿不到价格就不显示，别用"未知价格"占地方（F2P 游戏本来就没有 price 段）
                        priceText = when {
                            finalCents == null -> null
                            finalCents == 0 -> "免费"
                            else -> "¥ %.2f".format(finalCents / 100.0)
                        },
                        imageUrl = item["tiny_image"]?.jsonPrimitive?.contentOrNull,
                        appId = id.toString(),
                    )
                }
                SearchOutcome.Found(results)
            }
        }.getOrElse { SearchOutcome.Failed(friendlyNetworkError(it, "Steam")) }
    }

    suspend fun searchEpic(term: String): SearchOutcome = withContext(Dispatchers.IO) {
        if (term.isBlank()) return@withContext SearchOutcome.Failed("关键词为空")
        // 严格子串匹配：长词组先退一步，只取首个词
        val firstWord = term.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        val attempts = listOf(term.trim(), firstWord).distinct()
        for (keyword in attempts) {
            val outcome = runEpicQuery(keyword)
            if (outcome is SearchOutcome.Found && outcome.results.isNotEmpty()) return@withContext outcome
        }
        SearchOutcome.Fallback(
            url = "https://store.epicgames.com/zh-CN/browse?q=${java.net.URLEncoder.encode(term, "UTF-8")}",
            reason = "Epic 关键词搜索没有结果，已切到商店搜索页",
        )
    }

    private fun runEpicQuery(keyword: String): SearchOutcome {
        val query = """
            query searchStoreQuery(${'$'}keywords:String!,${'$'}country:String!,${'$'}locale:String!){
              Catalog{
                searchStore(keywords:${'$'}keywords,country:${'$'}country,locale:${'$'}locale,count:20){
                  elements{
                    title
                    id
                    productSlug
                    urlSlug
                    offerMappings{pageSlug}
                    keyImages{type,url}
                    price{totalPrice{discountPrice,originalPrice,fmtPrice{discountPrice}}}
                  }
                }
              }
            }
        """.trimIndent()

        val body = buildJsonObject {
            put("query", query)
            putJsonObject("variables") {
                put("keywords", keyword)
                put("country", "CN")
                put("locale", "zh-CN")
            }
        }.toString()

        val request = Request.Builder()
            .url("https://store.epicgames.com/graphql")
            .post(body.toRequestBody("application/json".toMediaType()))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()

        return runCatching {
            epicClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return SearchOutcome.Failed("HTTP ${response.code}")
                val text = response.body?.string().orEmpty()
                val root = JsonHolder.json.parseToJsonElement(text).jsonObject
                val elements = root["data"]?.jsonObject
                    ?.get("Catalog")?.jsonObject
                    ?.get("searchStore")?.jsonObject
                    ?.get("elements") as? JsonArray
                    ?: return SearchOutcome.Found(emptyList())

                val results = elements.mapNotNull { element ->
                    val item = element as? JsonObject ?: return@mapNotNull null
                    val title = item["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val slug = item["offerMappings"]?.let { mappings ->
                        (mappings as? JsonArray)?.firstOrNull()?.jsonObject
                            ?.get("pageSlug")?.jsonPrimitive?.contentOrNull
                    } ?: item["productSlug"]?.jsonPrimitive?.contentOrNull
                    if (slug.isNullOrBlank()) return@mapNotNull null
                    val price = item["price"]?.jsonObject
                        ?.get("totalPrice")?.jsonObject
                    val discount = price?.get("discountPrice")?.jsonPrimitive?.intOrNull
                    SearchResult(
                        platform = Platform.EPIC,
                        title = title,
                        url = "https://store.epicgames.com/zh-CN/p/$slug",
                        priceText = if (discount == 0) "免费" else null,
                        imageUrl = epicImage(item["keyImages"] as? JsonArray),
                    )
                }
                SearchOutcome.Found(results)
            }
        }.getOrElse { SearchOutcome.Failed(friendlyNetworkError(it, "Epic")) }
    }

    /**
     * 把 OkHttp 的裸错误翻译成人话。
     * 真机上直接甩 "failed to connect to store.steampowered.com/2.22.114.151 ..." 没人看得懂。
     */
    private fun friendlyNetworkError(error: Throwable, platform: String): String {
        val raw = error.message.orEmpty()
        return when {
            raw.contains("failed to connect", ignoreCase = true) ->
                "连不上$platform（网络超时，可能是运营商限制或需要代理）"

            raw.contains("timeout", ignoreCase = true) -> "$platform 响应超时（网络较慢）"
            raw.contains("Unable to resolve host", ignoreCase = true) -> "域名解析失败，检查网络或代理"
            raw.isBlank() -> "$platform 网络异常"
            else -> "$platform 请求失败：${raw.take(80)}"
        }
    }

    /** Epic 搜索结果的图在 keyImages 里，优先横图。 */
    private fun epicImage(images: JsonArray?): String? {
        if (images == null) return null
        val preferred = listOf("OfferImageWide", "DieselStoreFrontWide", "Thumbnail", "OfferImageTall")
        for (wanted in preferred) {
            for (element in images) {
                val obj = element as? JsonObject ?: continue
                if (obj["type"]?.jsonPrimitive?.contentOrNull == wanted) {
                    obj["url"]?.jsonPrimitive?.contentOrNull?.let { return it }
                }
            }
        }
        return images.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.add(key: String, value: String) {
        put(key, value)
    }
}
