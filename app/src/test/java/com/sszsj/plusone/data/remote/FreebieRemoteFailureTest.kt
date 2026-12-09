package com.sszsj.plusone.data.remote

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 回归测试：网络异常**不能**抛出去。
 *
 * 真机事故（2026-12-09）：网络超时时 `SocketTimeoutException` 从 IO 协程一路抛回主协程，
 * 直接 `FATAL EXCEPTION: main` 把 App 杀掉。拉数据失败只该是"列表顶部一条提示"。
 */
class FreebieRemoteFailureTest {

    private fun deadClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(200, TimeUnit.MILLISECONDS)
        .readTimeout(200, TimeUnit.MILLISECONDS)
        .callTimeout(400, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    @Test
    fun `连接失败只会返回 Failed，不会抛异常`() = runTest {
        val remote = FreebieRemote(
            client = deadClient(),
            delayFn = { },
            budgetMillis = 2_000,
        )
        val endpoint = Endpoint("dead", "http://127.0.0.1:1/")

        val version = remote.fetchVersion(listOf(endpoint), emptyMap())
        assertTrue("version 拉取失败应降级为 Failed，实际是 $version", version is FetchOutcome.Failed)

        val freebies = remote.fetchFreebies(listOf(endpoint))
        assertTrue("freebies 拉取失败应降级为 Failed，实际是 $freebies", freebies is FetchOutcome.Failed)
    }

    @Test
    fun `没有可用端点时也只是 Failed`() = runTest {
        val remote = FreebieRemote(client = deadClient(), delayFn = { }, budgetMillis = 1_000)
        assertTrue(remote.fetchVersion(emptyList(), emptyMap()) is FetchOutcome.Failed)
        assertTrue(remote.fetchFreebies(emptyList()) is FetchOutcome.Failed)
    }
}
