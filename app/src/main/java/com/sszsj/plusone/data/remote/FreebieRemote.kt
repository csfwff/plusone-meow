package com.sszsj.plusone.data.remote

import com.sszsj.plusone.data.model.FreebieDto
import com.sszsj.plusone.data.model.JsonHolder
import com.sszsj.plusone.data.model.VersionDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/** 原始响应，独立于业务类型，让降级/重试层不必泛型化。 */
data class RawResponse(
    val code: Int,
    val body: String?,
    val etag: String?,
)

/** version.json + 它的 ETag（用于下一轮条件请求）。 */
data class VersionSnapshot(
    val version: VersionDto,
    val etag: String?,
)

/**
 * 静态数据拉取。
 *
 * 行为按规格 §4.1：
 * - 先拉轻量 `version.json`，带 `If-None-Match`；304 直接结束本轮；
 * - `hash` 变化才拉全量 `freebies.json`；
 * - 端点顺序 raw → Pages → jsDelivr；
 * - 每个端点 4 轮尝试、轮间退避 2s/8s/30s，总预算 45s 封顶。
 */
class FreebieRemote(
    private val client: OkHttpClient = HttpClients.plain,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val budgetMillis: Long = 45_000,
) {

    suspend fun fetchVersion(
        endpoints: List<Endpoint>,
        etags: Map<String, String>,
    ): FetchOutcome<VersionSnapshot> {
        val raw = attempt("version.json", endpoints) { ep ->
            val response = get(ep.versionUrl(), ifNoneMatch = etags[ep.name])
            when (response.code) {
                304 -> FetchOutcome.NotModified(ep.name, response.etag)
                200 -> FetchOutcome.Ok(response, ep.name)
                else -> FetchOutcome.Failed(listOf("${ep.name}: HTTP ${response.code}"))
            }
        }
        return when (raw) {
            is FetchOutcome.NotModified -> raw
            is FetchOutcome.Failed -> raw
            is FetchOutcome.Ok -> {
                val dto = runCatching {
                    JsonHolder.json.decodeFromString<VersionDto>(raw.value.body.orEmpty())
                }.getOrNull()
                if (dto == null) {
                    FetchOutcome.Failed(listOf("${raw.endpoint}: version.json 解析失败"))
                } else {
                    FetchOutcome.Ok(VersionSnapshot(dto, raw.value.etag), raw.endpoint)
                }
            }
        }
    }

    suspend fun fetchFreebies(endpoints: List<Endpoint>): FetchOutcome<List<FreebieDto>> {
        val raw = attempt("freebies.json", endpoints) { ep ->
            val response = get(ep.freebiesUrl(), ifNoneMatch = null)
            if (response.code == 200) {
                FetchOutcome.Ok(response, ep.name)
            } else {
                FetchOutcome.Failed(listOf("${ep.name}: HTTP ${response.code}"))
            }
        }
        return when (raw) {
            is FetchOutcome.NotModified -> FetchOutcome.Failed(listOf("freebies.json: 意外的 304"))
            is FetchOutcome.Failed -> raw
            is FetchOutcome.Ok -> runCatching { parseFreebies(raw.value.body.orEmpty()) }
                .map { FetchOutcome.Ok(it, raw.endpoint) }
                .getOrElse { FetchOutcome.Failed(listOf("${raw.endpoint}: freebies.json 解析失败：${it.message}")) }
        }
    }

    /** 容错：契约是数组；也接受 `{"items":[...]}` 这种包装，避免采集端小改动直接白屏。 */
    private fun parseFreebies(text: String): List<FreebieDto> {
        val trimmed = text.trim()
        val serializer = ListSerializer(FreebieDto.serializer())
        if (trimmed.startsWith("[")) {
            return JsonHolder.json.decodeFromString(serializer, trimmed)
        }
        val root: JsonElement = JsonHolder.json.parseToJsonElement(trimmed)
        val items = (root as? JsonObject)?.get("items")?.toString()
            ?: error("既不是数组也没有 items 字段")
        return JsonHolder.json.decodeFromString(serializer, items)
    }

    private suspend fun get(url: String, ifNoneMatch: String?): RawResponse =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(url).get()
            if (!ifNoneMatch.isNullOrBlank()) builder.header("If-None-Match", ifNoneMatch)
            client.newCall(builder.build()).execute().use { response ->
                // 只记 URL 与状态码，不记 Cookie / 响应体（真机排查 304 用）
                android.util.Log.d(
                    "PlusOneHttp",
                    "GET ${url.substringAfterLast("data/")} -> ${response.code}" +
                        if (ifNoneMatch != null) " (conditional)" else " (unconditional)",
                )
                RawResponse(
                    code = response.code,
                    body = if (response.code == 304) null else response.body?.string(),
                    etag = response.header("ETag"),
                )
            }
        }

    private suspend fun attempt(
        label: String,
        endpoints: List<Endpoint>,
        block: suspend (Endpoint) -> FetchOutcome<RawResponse>,
    ): FetchOutcome<RawResponse> {
        if (endpoints.isEmpty()) return FetchOutcome.Failed(listOf("$label: 没有可用的数据源地址"))
        val failures = mutableListOf<String>()
        val delays = longArrayOf(2_000, 8_000, 30_000)

        suspend fun runPasses(): FetchOutcome<RawResponse> {
            for (round in delays.indices) {
                for (ep in endpoints) {
                    // 关键：任何网络异常（超时、连接失败、TLS）都必须在这里变成 Failed，
                    // 绝不能让异常抛回主协程。真机上出现过 SocketTimeoutException 导致
                    // FATAL EXCEPTION: main 崩溃——一个"拉数据失败"不该能杀掉 App。
                    val outcome = runCatching { block(ep) }.getOrElse { error ->
                        FetchOutcome.Failed(
                            listOf("${ep.name}: ${error.message ?: error::class.simpleName}"),
                        )
                    }
                    when (outcome) {
                        is FetchOutcome.Ok -> return outcome
                        is FetchOutcome.NotModified -> return outcome
                        is FetchOutcome.Failed -> failures += outcome.detail
                    }
                }
                if (round < delays.lastIndex) delayFn(delays[round])
            }
            return FetchOutcome.Failed(failures.toList())
        }

        return withTimeoutOrNull(budgetMillis) { runPasses() }
            ?: FetchOutcome.Failed(failures.toList() + "$label: 超过 ${budgetMillis / 1000}s 预算")
    }
}
