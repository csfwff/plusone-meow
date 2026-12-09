package com.sszsj.plusone.automation.steam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PurchaseResponseParserTest {

    @Test
    fun `NoDetail 0 是唯一的成功值`() {
        val outcome = PurchaseResponseParser.parse(200, """{"purchaseresultdetail":0}""", loggedIn = true)
        assertEquals(ClaimOutcome.Claimed, outcome)
    }

    @Test
    fun `AlreadyPurchased 9 视为幂等成功`() {
        val outcome = PurchaseResponseParser.parse(200, """{"purchaseresultdetail":9}""", loggedIn = true)
        assertEquals(ClaimOutcome.AlreadyOwned, outcome)
    }

    @Test
    fun `限流既可能是数字 53 也可能是 error 文案`() {
        assertEquals(
            ClaimOutcome.RateLimited(91),
            PurchaseResponseParser.parse(200, """{"purchaseresultdetail":53}""", loggedIn = true),
        )
        assertEquals(
            ClaimOutcome.RateLimited(91),
            PurchaseResponseParser.parse(
                200,
                """{"error":"You got rate limited, try again in an hour."}""",
                loggedIn = true,
            ),
        )
    }

    @Test
    fun `未登录时 404 一定是 NEED_LOGIN`() {
        assertEquals(ClaimOutcome.NeedLogin, PurchaseResponseParser.parse(404, null, loggedIn = false))
    }

    @Test
    fun `已登录时 404 是包不可用，不能叫用户去重新登录`() {
        val outcome = PurchaseResponseParser.parse(404, null, loggedIn = true)
        assertTrue(outcome is ClaimOutcome.PackageUnavailable)
    }

    @Test
    fun `HTML 响应等于登录墙`() {
        val outcome = PurchaseResponseParser.parse(
            200,
            "<html><body>Sign in</body></html>",
            loggedIn = true,
        )
        assertEquals(ClaimOutcome.NeedLogin, outcome)
    }

    @Test
    fun `空数组不宣布成功，交给用户确认`() {
        val outcome = PurchaseResponseParser.parse(200, "[]", loggedIn = true)
        assertTrue(outcome is ClaimOutcome.NeedManual)
    }

    @Test
    fun `区域限制与无效包号要分开`() {
        val region = PurchaseResponseParser.parse(200, """{"purchaseresultdetail":13}""", loggedIn = true)
        assertTrue(region is ClaimOutcome.RegionBlocked)
        val invalid = PurchaseResponseParser.parse(200, """{"purchaseresultdetail":5}""", loggedIn = true)
        assertTrue(invalid is ClaimOutcome.PackageUnavailable)
    }

    @Test
    fun `429 与 5xx 分别映射到限流和服务端错误`() {
        assertTrue(PurchaseResponseParser.parse(429, null, true) is ClaimOutcome.RateLimited)
        val server = PurchaseResponseParser.parse(503, null, true)
        assertTrue(server is ClaimOutcome.Failed)
    }

    @Test
    fun `appdetails 的免费判据必须是 discount_percent 100 且 final 0`() {
        val body = """
            {"570":{"success":true,"data":{
              "name":"Dota 2","is_free":true,
              "price_overview":{"discount_percent":100,"final":0,"initial":0,"currency":"CNY"}
            }}}
        """.trimIndent()
        val details = PurchaseResponseParser.parseAppDetails("570", body)
        assertTrue(details != null)
        assertTrue(details!!.isFreeToKeepNow())
    }

    @Test
    fun `常驻 F2P 没有 price_overview，不算喜加一`() {
        val body = """{"570":{"success":true,"data":{"name":"Dota 2","is_free":true}}}"""
        val details = PurchaseResponseParser.parseAppDetails("570", body)
        assertTrue(details != null)
        assertTrue(!details!!.isFreeToKeepNow())
    }

    @Test
    fun `打折 80% 不算免费`() {
        val body = """
            {"730":{"success":true,"data":{
              "name":"CS2","is_free":false,
              "price_overview":{"discount_percent":80,"final":1980,"initial":9900}
            }}}
        """.trimIndent()
        val details = PurchaseResponseParser.parseAppDetails("730", body)
        assertTrue(!details!!.isFreeToKeepNow())
    }
}
