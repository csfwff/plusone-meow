package com.sszsj.plusone.automation.steam

import com.sszsj.plusone.data.remote.HttpClients
import com.sszsj.plusone.data.remote.WebViewCookieJar
import com.sszsj.plusone.data.remote.parseCookieValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Steam 商店的原生端点封装。
 *
 * 全部请求都走 OkHttp（不走 WebView），因此**不受 CORS 限制**，
 * 并且能读到可判定的 JSON。这是规格 §0 第 1 条的核心改动。
 */
class SteamEndpoints(
    private val client: OkHttpClient = HttpClients.steam,
    private val cookieJar: WebViewCookieJar = HttpClients.webViewCookieJar,
) {

    fun cookieHeader(): String? = cookieJar.headerFor(STORE_ROOT)

    /**
     * 登录判据：`steamLoginSecure` 是否存在。
     * 不能靠 `dynamicstore/userdata` 返回空数组来判断——未登录也返回 200 + 空数组（规格 §4.2）。
     */
    fun isLoggedIn(): Boolean =
        !parseCookieValue(cookieHeader(), "steamLoginSecure").isNullOrBlank()

    fun sessionId(): String? = parseCookieValue(cookieHeader(), "sessionid")

    suspend fun appDetails(appId: String): SteamAppDetails? = withContext(Dispatchers.IO) {
        val url = "$STORE_ROOT/api/appdetails?appids=$appId&cc=cn&l=schinese"
        val request = Request.Builder().url(url).get().build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else PurchaseResponseParser.parseAppDetails(appId, response.body?.string())
            }
        }.getOrNull()
    }

    /** 带登录态拉商店页，供通道二解析包号。 */
    suspend fun storePage(appId: String): String? = withContext(Dispatchers.IO) {
        val url = "$STORE_ROOT/app/$appId/?cc=cn&l=schinese"
        val request = Request.Builder().url(url).get().build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }.getOrNull()
    }

    /**
     * 唯一的入库端点：[POST /freelicense/addfreelicense/{subID}]，body `sessionid=..&ajax=true`。
     *
     * 无论条目是 -100% 限免还是 F2P 转付费、也无论 sub_id 是采集端给的还是页面里读出来的，
     * 最终都收敛到这一个请求（规格 §11 第 2 条）。
     */
    suspend fun claimFreeLicense(subId: String): ClaimOutcome = withContext(Dispatchers.IO) {
        val loggedIn = isLoggedIn()
        if (!loggedIn) return@withContext ClaimOutcome.NeedLogin
        val session = sessionId()
            ?: return@withContext ClaimOutcome.NeedManual("Cookie 里没有 sessionid，请在 WebView 里重新登录 Steam")

        val form = FormBody.Builder()
            .add("sessionid", session)
            .add("ajax", "true")
            .build()

        val request = Request.Builder()
            .url("$STORE_ROOT/freelicense/addfreelicense/$subId")
            .post(form)
            .header("Origin", STORE_ROOT)
            .header("Referer", "$STORE_ROOT/")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                PurchaseResponseParser.parse(response.code, response.body?.string(), loggedIn)
            }
        }.getOrElse { error ->
            ClaimOutcome.Failed(null, "网络异常：${error.message ?: error::class.simpleName}")
        }
    }

    /** 已拥有的 app（用于"已在库"角标）。未登录返回 null，不返回空集合。 */
    suspend fun ownedApps(): Set<Long>? = withContext(Dispatchers.IO) {
        if (!isLoggedIn()) return@withContext null
        val request = Request.Builder().url("$STORE_ROOT/dynamicstore/userdata/").get().build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else PurchaseResponseParser.parseOwnedApps(response.body?.string())
            }
        }.getOrNull()
    }

    companion object {
        const val STORE_ROOT = "https://store.steampowered.com"
    }
}
