package com.sszsj.plusone.automation.web

import android.webkit.CookieManager
import com.sszsj.plusone.automation.steam.SteamEndpoints
import com.sszsj.plusone.data.remote.parseCookieValue

/**
 * 一个平台的登录态信息。
 *
 * 判定能力是有差别的，代码里不装懂：
 * - [accuracy] = PRECISE 的只有 Steam：它有明确的 `steamLoginSecure` 且能用原生接口复核；
 * - 其余平台只能看 Cookie 里有没有已知的会话名，属于启发式（可能误判），
 *   判不出来就返回 UNKNOWN，让用户点进页面自己确认。
 */
enum class AccountAccuracy { PRECISE, HEURISTIC }

enum class AccountState { LOGGED_IN, LOGGED_OUT, UNKNOWN }

data class AccountInfo(
    val id: String,
    val label: String,
    val homeUrl: String,
    val loginUrl: String,
    val accuracy: AccountAccuracy,
    val state: AccountState,
    /** 展示给人看的判定依据，例如「发现 steamLoginSecure」。 */
    val evidence: String,
    /** 该域名下**实际存在的 Cookie 名**（只列名字，不含值），用于校准探测规则。 */
    val cookieNames: List<String> = emptyList(),
)

/** 各平台的登录入口与 Cookie 探测规则。 */
data class AccountTarget(
    val id: String,
    val label: String,
    val platformName: String,
    val homeUrl: String,
    val loginUrl: String,
    val accuracy: AccountAccuracy = AccountAccuracy.HEURISTIC,
    /** 出现任意一个即认为"可能已登录"（启发式，故 accuracy 不会因此变成 PRECISE）。 */
    val cookieNames: List<String> = emptyList(),
    /**
     * 额外要探测 Cookie 的地址。
     *
     * 登录入口和"Cookie 落在哪"经常不是一个域：GOG 的会话 Cookie 挂在
     * `login.gog.com`（host-only），而可用的登录页是 `www.gog.com/en/login`。
     * 只探测登录入口会漏，所以这里显式列出。
     */
    val probeUrls: List<String> = emptyList(),
)

object Accounts {

    /** 与登录态无关的 Cookie 前缀（埋点 / CSRF / 字体 / 风控）。 */
    private val ANON_PREFIXES = listOf(
        "_ga", "_gid", "_gcl", "_rdt", "_tt", "ttcsid", "ph_phc", "posthog",
        "csrf", "_csrf", "cf_clearance", "__cf", "_hj", "amp_", "_fbp",
        "gcl_", "optanon", "cookie", "consent",
    )

    val targets: List<AccountTarget> = listOf(
        AccountTarget(
            id = "steam",
            label = "Steam",
            platformName = "steam",
            homeUrl = "https://store.steampowered.com/",
            loginUrl = "https://store.steampowered.com/login/",
            accuracy = AccountAccuracy.PRECISE,
            cookieNames = listOf("steamLoginSecure"),
        ),
        AccountTarget(
            id = "epic",
            label = "Epic",
            platformName = "epic",
            homeUrl = "https://store.epicgames.com/zh-CN/",
            loginUrl = "https://www.epicgames.com/id/login",
            // 真机实测（2026-12-14）：Epic 把会话 Cookie 换了一批，
            // EPIC_BEARER_TOKEN 会消失，改由 EPIC_SESSION_AP / EPIC_SSO_RM 表示登录态。
            cookieNames = listOf(
                "EPIC_SESSION_AP", "EPIC_SSO_RM", "EPIC_BEARER_TOKEN", "EPIC_SSO",
            ),
        ),
        AccountTarget(
            id = "gog",
            label = "GOG",
            platformName = "gog",
            homeUrl = "https://www.gog.com/",
            // GOG 没有独立的、能正常渲染的登录页：
            // - login.gog.com/login 在我们的 WebView 里只画出 Cookiebot 同意弹窗的一个小框，
            //   登录表单被盖住；
            // - www.gog.com/en/login 是 404。
            // 它的真实登录入口是首页右上角的「登录」，点开后是站内弹窗。
            loginUrl = "https://www.gog.com/",
            // 真机实测：登录后出现的是 galaxy-login-* 系列，不是常见的 gog-al
            cookieNames = listOf("galaxy-login-s", "galaxy-login-al", "galaxy-login-tsa"),
            // 会话 Cookie 挂在 login.gog.com 上，必须一起探测
            probeUrls = listOf("https://login.gog.com/", "https://www.gog.com/"),
        ),
        AccountTarget(
            id = "itch",
            label = "itch.io",
            platformName = "itch",
            homeUrl = "https://itch.io/",
            loginUrl = "https://itch.io/login",
            cookieNames = listOf("itchio_token", "itchio_csrf_token"),
        ),
        AccountTarget(
            id = "fanatical",
            label = "Fanatical",
            platformName = "fanatical",
            homeUrl = "https://www.fanatical.com/",
            loginUrl = "https://www.fanatical.com/en/login",
            // 真机实测（2026-12-11）：登录后的会话 Cookie 叫 lantern（不是 session/token）。
            cookieNames = listOf("lantern"),
        ),
        AccountTarget(
            id = "fab",
            label = "Fab",
            platformName = "fab",
            homeUrl = "https://www.fab.com/",
            // Fab 是 Epic 的素材市场，登录走 Epic SSO；首页上的 Sign in 会自己跳转。
            loginUrl = "https://www.fab.com/",
            // 真机实测（2026-12-11）：Fab 自己是 Django 站，会话 Cookie 是 fab_sessionid；
            // 另有 fab_csrftoken（CSRF，匿名也有，不能当判据）。
            cookieNames = listOf("fab_sessionid"),
        ),        AccountTarget(
            id = "unity",
            label = "Unity",
            platformName = "unity",
            homeUrl = "https://assetstore.unity.com/",
            loginUrl = "https://id.unity.com/en/login",
            // Cookie 名暂无样本，判不出来会显示"未知"并列出实际存在的名字（便于校准）。
            cookieNames = listOf("unity_session", "UNITY_SESSION", "unityid", "UOS"),
        ),        AccountTarget(
            id = "stove",
            label = "Stove",
            platformName = "stove",
            homeUrl = "https://store.onstove.com/",
            loginUrl = "https://accounts.onstove.com/auth/login",
            // Cookie 名还没有真机样本，先只做"有/无该域名 Cookie"的判断，
            // 判不出来会显示"未知"而不是瞎猜已登录。
            // 真机实测（2026-12-11）：登录后出现 SUAT / SURT（access + refresh token），
            // 之前猜的 STOVE_/sid/session 一个都没出现。
            cookieNames = listOf("SUAT", "SURT", "RFT"),
        ),        AccountTarget(
            id = "indiegala",
            label = "IndieGala",
            platformName = "indiegala",
            homeUrl = "https://www.indiegala.com/",
            loginUrl = "https://www.indiegala.com/login",
            // 真机实测（2026-12-10）：登录后出现的是 XenForo 的 xf_user，
            // 之前猜的 PHPSESSID 从来没出现过。
            cookieNames = listOf("xf_user", "sessionid"),
        ),
    )

    fun find(id: String): AccountTarget? = targets.firstOrNull { it.id == id }

    /** 读本机 Cookie 判断，不发网络请求。 */
    fun inspect(target: AccountTarget): AccountInfo {
        if (target.id == "steam") {
            val logged = runCatching { SteamEndpoints().isLoggedIn() }.getOrDefault(false)
            return AccountInfo(
                id = target.id,
                label = target.label,
                homeUrl = target.homeUrl,
                loginUrl = target.loginUrl,
                accuracy = AccountAccuracy.PRECISE,
                state = if (logged) AccountState.LOGGED_IN else AccountState.LOGGED_OUT,
                evidence = if (logged) "发现 steamLoginSecure" else "没有 steamLoginSecure",
            )
        }

        // 同时看首页、登录页和显式指定的探测地址：
        // 有些平台把会话 Cookie 只写在子域（host-only），只查首页会漏。
        val cookie = runCatching {
            val manager = CookieManager.getInstance()
            listOf(target.homeUrl, target.loginUrl)
                .plus(target.probeUrls)
                .distinct()
                .mapNotNull { url -> manager.getCookie(url) }
                .filter { it.isNotBlank() }
                .joinToString("; ")
        }.getOrNull().orEmpty()

        val names = cookieNames(cookie)

        if (cookie.isBlank()) {
            return AccountInfo(
                id = target.id,
                label = target.label,
                homeUrl = target.homeUrl,
                loginUrl = target.loginUrl,
                accuracy = target.accuracy,
                state = AccountState.LOGGED_OUT,
                evidence = "没有任何该域名的 Cookie",
            )
        }

        val hit = target.cookieNames.firstOrNull { name ->
            !parseCookieValue(cookie, name).isNullOrBlank()
        }

        // 只有匿名 Cookie（csrf、埋点、字体许可…）时，其实是"没登录"，不该报"未知"
        val onlyAnonymous = names.isNotEmpty() && names.all { name -> isAnonymousCookie(name) }

        return AccountInfo(
            id = target.id,
            label = target.label,
            homeUrl = target.homeUrl,
            loginUrl = target.loginUrl,
            accuracy = target.accuracy,
            state = when {
                hit != null -> AccountState.LOGGED_IN
                onlyAnonymous -> AccountState.LOGGED_OUT
                else -> AccountState.UNKNOWN
            },
            evidence = when {
                hit != null -> "发现 $hit（启发式判断）"
                onlyAnonymous -> "只有匿名 Cookie（${names.take(3).joinToString(", ")}），说明还没登录"
                else -> "有 Cookie 但没有已知的会话名，需点开页面确认"
            },
            cookieNames = names,
        )
    }

    /** 这些 Cookie 与登录无关：埋点、CSRF、字体许可、Cloudflare 等。 */
    private fun isAnonymousCookie(name: String): Boolean {
        val lower = name.lowercase()
        return ANON_PREFIXES.any { lower.startsWith(it) }
    }

    /** 只取 Cookie 名，不取值——用于校准探测规则，不泄露任何凭证。 */
    private fun cookieNames(cookieHeader: String): List<String> =
        cookieHeader.split(';')
            .mapNotNull { it.substringBefore('=').trim().takeIf(String::isNotBlank) }
            .distinct()
            .take(24)

    fun inspectAll(): List<AccountInfo> = targets.map { inspect(it) }
}
