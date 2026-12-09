package com.sszsj.plusone.data.remote

import com.sszsj.plusone.automation.web.UserAgents
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 两类客户端：
 * - [plain]：只拉静态数据（GitHub raw / Pages / jsDelivr），不需要任何 Cookie；
 * - [steam]：带 [WebViewCookieJar]，复用 WebView 登录态，用于商店 API 与入库请求。
 */
object HttpClients {

    /** WebView 与原生请求共享的 Cookie 桥。单例，保证登录态和会话 id 只有一份。 */
    val webViewCookieJar: WebViewCookieJar by lazy { WebViewCookieJar() }

    val plain: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    /**
     * 搜索专用：超时必须短。
     * 用户点了「搜索」就该 1 秒内看到 Steam 结果，不能因为 Epic 的 GraphQL 慢半分钟，
     * 把两个平台一起卡住（真机实测过这个体验问题）。
     */
    val search: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(true)
            .build()
    }

    val steam: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(webViewCookieJar)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .addInterceptor { chain ->
                // Steam 的老接口对 UA 敏感：统一用标准移动端 Chrome UA，绝不带 "; wv"
                val req = chain.request().newBuilder()
                    .header("User-Agent", UserAgents.STANDARD_CHROME_MOBILE)
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                    .build()
                chain.proceed(req)
            }
            .build()
    }
}
