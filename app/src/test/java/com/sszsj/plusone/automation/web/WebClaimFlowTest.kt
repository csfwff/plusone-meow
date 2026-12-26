package com.sszsj.plusone.automation.web

import com.sszsj.plusone.automation.steam.ClaimOutcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-26 真机回归：itch 三步链走完后，页面已经变成「You claimed this game」，
 * 但当天第一次复测时只因为 URL 到了 /download/… 就提前报成功，页面上的「Claim game」根本没点。
 *
 * 这里用假 driver 重放当时的页面序列，锁住两件事：
 * 1. URL 到了下载页但「Claim game」还没出现 → 不能算成功；
 * 2. 慢加载后「Claim game」终于出现 → 仍要把它点掉，出现成功文案才算成功。
 */
class WebClaimFlowTest {

    private val gameUrl = "https://zv-games.itch.io/madness-inside"
    private val downloadUrl = "$gameUrl/download/eyJpZCI6MzE5NzU5Nn0"

    private val itch = ClaimProfile(
        id = "itch",
        label = "itch.io",
        ctaTexts = listOf("Download or claim", "Download Now", "Download now", "Download", "Claim", "Claim game"),
        confirmTexts = listOf("No thanks, just take me to the downloads", "No thanks", "Claim game", "Claim"),
        confirmSelector = "form[action*=\"claim-key\"] button",
        successTexts = listOf("You claimed this", "This page is linked to the account", "now linked to your account", "You own this"),
        ownedTexts = listOf("You claimed this", "This page is linked to the account", "now linked to your account", "You own this"),
    )

    @Test
    fun `URL 到了下载页但 Claim game 还没出现时不能判成功`() = runBlocking {
        val driver = FakePageDriver(gameUrl, listOf("Download or claim"))
        driver.onClick = { text ->
            when (text) {
                "Download or claim" ->
                    driver.show("$gameUrl/purchase", listOf("No thanks, just take me to the downloads"))
                "No thanks, just take me to the downloads" ->
                    // 实测：这一步之后 URL 已变成 /download/…，页面正文却要等 30 秒才加载出来。
                    driver.show(downloadUrl, emptyList(), readyState = "loading")
            }
        }
        val flow = WebClaimFlow(
            driver = driver,
            profile = itch,
            chainTimeoutMillis = 300,
            observeTimeoutMillis = 200,
            sameClickCooldownMillis = 50,
        )

        val outcome = flow.claim(gameUrl, autoEnabled = true) {}

        assertTrue("应超时交还用户，而不是报成功；实际：$outcome", outcome is ClaimOutcome.NeedManual)
        assertEquals(
            listOf("Download or claim", "No thanks, just take me to the downloads"),
            driver.clicked,
        )
    }

    @Test
    fun `Claim game 晚出现时仍会点它，成功文案出现后才判成功`() = runBlocking {
        val driver = FakePageDriver(gameUrl, listOf("Download or claim"))
        driver.onClick = { text ->
            when (text) {
                "Download or claim" ->
                    driver.show("$gameUrl/purchase", listOf("No thanks, just take me to the downloads"))
                "No thanks, just take me to the downloads" -> {
                    driver.show(downloadUrl, emptyList(), readyState = "loading")
                    driver.claimButtonAfterLoad = "Claim game"
                    driver.claimButtonIsClaimForm = true
                    driver.claimButtonAppearAt = System.currentTimeMillis() + 180
                    driver.loadedBody = "Claim this game to your itch.io account to download later"
                }
                "Claim game" ->
                    driver.show(
                        downloadUrl,
                        listOf("Download"),
                        body = "You claimed this game 0 seconds ago. This page is linked to the account 954679574.",
                    )
            }
        }
        val flow = WebClaimFlow(
            driver = driver,
            profile = itch,
            chainTimeoutMillis = 2_000,
            observeTimeoutMillis = 500,
            sameClickCooldownMillis = 50,
        )

        val outcome = flow.claim(gameUrl, autoEnabled = true) {}

        assertEquals(ClaimOutcome.Claimed, outcome)
        assertEquals(
            listOf("Download or claim", "No thanks, just take me to the downloads", "Claim game"),
            driver.clicked,
        )
    }

    @Test
    fun `Claim 按钮文案随项目类型变时，仍能靠表单结构认出来`() = runBlocking {
        val driver = FakePageDriver(gameUrl, listOf("Download or claim"))
        driver.onClick = { text ->
            when (text) {
                "Download or claim" ->
                    driver.show("$gameUrl/purchase", listOf("No thanks, just take me to the downloads"))
                "No thanks, just take me to the downloads" -> {
                    driver.show(downloadUrl, emptyList(), readyState = "loading")
                    driver.claimButtonAfterLoad = "Claim Horror Game"
                    driver.claimButtonIsClaimForm = true
                    driver.claimButtonAppearAt = System.currentTimeMillis() + 120
                    driver.loadedBody = "Claim this Horror Game to your itch.io account to download later"
                }
                "Claim Horror Game" ->
                    driver.show(
                        downloadUrl,
                        listOf("Download"),
                        body = "You claimed this game 0 seconds ago. This page is linked to the account 954679574.",
                    )
            }
        }
        val flow = WebClaimFlow(
            driver = driver,
            profile = itch,
            chainTimeoutMillis = 2_000,
            observeTimeoutMillis = 500,
            sameClickCooldownMillis = 50,
        )

        // 只认「Claim game」文案（Hotdog Killer 真机就是「Claim Horror Game」）时这里会提前报成功。
        val outcome = flow.claim(gameUrl, autoEnabled = true) {}

        assertEquals(ClaimOutcome.Claimed, outcome)
        assertEquals(
            listOf("Download or claim", "No thanks, just take me to the downloads", "Claim Horror Game"),
            driver.clicked,
        )
    }

    @Test
    fun `只能下载的条目：下载页就绪且没有领取按钮时判成功`() = runBlocking {
        val driver = FakePageDriver(gameUrl, listOf("Download Now"))
        driver.onClick = { text ->
            when (text) {
                "Download Now" ->
                    driver.show("$gameUrl/purchase", listOf("No thanks, just take me to the downloads"))
                "No thanks, just take me to the downloads" ->
                    driver.show(downloadUrl, listOf("Download"), body = "Download Madness Inside")
            }
        }
        val flow = WebClaimFlow(
            driver = driver,
            profile = itch,
            chainTimeoutMillis = 1_000,
            observeTimeoutMillis = 500,
            sameClickCooldownMillis = 50,
        )

        val outcome = flow.claim(gameUrl, autoEnabled = true) {}

        assertEquals(ClaimOutcome.Claimed, outcome)
        assertEquals(
            listOf("Download Now", "No thanks, just take me to the downloads"),
            driver.clicked,
        )
    }

    @Test
    fun `已领取过的条目重试时直接判已拥有，不会去点 Download`() = runBlocking {
        val driver = FakePageDriver(gameUrl, listOf("Download"))
        driver.setBody("You claimed this Horror Game 0 seconds ago. This page is linked to the account 954679574.")
        val flow = WebClaimFlow(driver, itch, chainTimeoutMillis = 500, observeTimeoutMillis = 300)

        val outcome = flow.claim(gameUrl, autoEnabled = true) {}

        assertEquals(ClaimOutcome.AlreadyOwned, outcome)
        assertTrue("不能去点 Download 把文件下载下来；实际点了 ${driver.clicked}", driver.clicked.isEmpty())
    }
}

/**
 * 只模拟 WebClaimFlow 用到的那几段 JS 判据。
 * settle 故意不等真实毫秒数，测试靠 [claimButtonAppearAt] 控制「慢加载」何时结束。
 */
private class FakePageDriver(initialUrl: String, initialButtons: List<String>) : PageDriver {

    var url: String = initialUrl
        private set
    var buttons: List<String> = initialButtons
        private set
    var readyState: String = "complete"
        private set
    private var body: String = ""

    fun setBody(text: String) {
        body = text
    }

    var onClick: ((String) -> Unit)? = null
    val clicked = mutableListOf<String>()
    /** 模拟 form[action*=claim-key] 里的提交按钮（文案不固定，靠结构定位）。 */
    private var claimFormButtons: List<String> = emptyList()

    /** 不为空时：到了 [claimButtonAppearAt] 才让按钮出现在加载中的下载页上。 */
    var claimButtonAfterLoad: String? = null
    var claimButtonIsClaimForm: Boolean = false
    var claimButtonAppearAt: Long = 0L
    var loadedBody: String = ""

    fun show(
        url: String,
        buttons: List<String>,
        readyState: String = "complete",
        body: String = "",
    ) {
        this.url = url
        this.buttons = buttons
        this.readyState = readyState
        this.body = body
        this.claimButtonAfterLoad = null
        this.claimFormButtons = emptyList()
    }

    override suspend fun load(url: String) {
        show(url, emptyList())
    }

    override suspend fun currentUrl(): String = url

    override suspend fun settle(millis: Long) {
        delay(2)
    }

    override suspend fun eval(script: String): String {
        maybeFinishLoading()
        return when {
            script.contains("document.querySelectorAll(sel)") -> {
                val hit = claimFormButtons.firstOrNull { it in buttons }
                if (hit == null) "\"\"" else JsonPrimitive(hit).toString()
            }
            script.contains("getComputedStyle") -> "false"
            script.contains("input[type=\"password\"]") -> "false"
            script.contains("location.href.indexOf('/download')<0") -> {
                val words = wordsOf(script)
                if (!url.contains("/download")) "false"
                else if (readyState == "loading") "false"
                else if (pickButton(words) != null) "false"
                else if (claimFormButtons.any { it in buttons }) "false"
                else "true"
            }
            script.contains("document.body&&document.body.innerText") -> {
                val words = wordsOf(script)
                words.any { body.contains(it) }.let { if (it) "true" else "false" }
            }
            script.contains("return 'clicked';") -> {
                val hit = pickButton(wordsOf(script))
                if (hit != null) {
                    clicked += hit
                    onClick?.invoke(hit)
                }
                if (hit != null) "\"clicked\"" else "\"missing\""
            }
            script.contains("return words[j];") -> {
                val hit = pickButton(wordsOf(script))
                if (hit == null) "\"\"" else JsonPrimitive(hit).toString()
            }
            else -> "null"
        }
    }

    private fun maybeFinishLoading() {
        val pending = claimButtonAfterLoad ?: return
        if (readyState == "loading" && System.currentTimeMillis() >= claimButtonAppearAt) {
            readyState = "complete"
            buttons = listOf(pending)
            claimFormButtons = if (claimButtonIsClaimForm) listOf(pending) else emptyList()
            body = loadedBody
        }
    }

    private fun pickButton(words: List<String>): String? {
        for (button in buttons) {
            val normalized = normalize(button)
            for (word in words) {
                if (normalized == normalize(word)) return word
            }
        }
        return null
    }

    private fun normalize(text: String): String = text.replace(Regex("\\s+"), "").lowercase()

    /** WebClaimFlow 把词表以 JSON 数组拼在脚本最后：`})(["a","b"])`。 */
    private fun wordsOf(script: String): List<String> {
        val start = script.lastIndexOf("})(") + 3
        val tail = script.substring(start)
        // 取脚本里那一个 JSON 数组：[...]；后面可能还跟着 , "selector")
        var depth = 0
        var inString = false
        var escaped = false
        var end = -1
        for (i in tail.indices) {
            val c = tail[i]
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
            } else {
                when (c) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) {
                            end = i
                            break
                        }
                    }
                }
            }
        }
        val json = tail.substring(0, end + 1)
        return Json.parseToJsonElement(json).jsonArray.map { it.jsonPrimitive.content }
    }
}
