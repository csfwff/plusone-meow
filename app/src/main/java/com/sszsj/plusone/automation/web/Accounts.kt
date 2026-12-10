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
)

object Accounts {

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
            cookieNames = listOf("EPIC_BEARER_TOKEN", "EPIC_SSO", "EPIC_SESSION_ID"),
        ),
        AccountTarget(
            id = "gog",
            label = "GOG",
            platformName = "gog",
            homeUrl = "https://www.gog.com/",
            loginUrl = "https://login.gog.com/login",
            cookieNames = listOf("gog-al", "gog-al-2", "gog_session"),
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
            id = "indiegala",
            label = "IndieGala",
            platformName = "indiegala",
            homeUrl = "https://www.indiegala.com/",
            loginUrl = "https://www.indiegala.com/login",
            cookieNames = listOf("PHPSESSID", "indiegala_session"),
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

        // 同时看首页和登录页两个域：有些平台把会话 Cookie 只写在 login 子域（host-only），
        // 只查首页会漏（GOG 就是这种嫌疑）。
        val cookie = runCatching {
            val manager = CookieManager.getInstance()
            listOf(manager.getCookie(target.homeUrl), manager.getCookie(target.loginUrl))
                .filterNotNull()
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
        return AccountInfo(
            id = target.id,
            label = target.label,
            homeUrl = target.homeUrl,
            loginUrl = target.loginUrl,
            accuracy = target.accuracy,
            state = if (hit != null) AccountState.LOGGED_IN else AccountState.UNKNOWN,
            evidence = if (hit != null) {
                "发现 $hit（启发式判断）"
            } else {
                "有 Cookie 但没有已知的会话名，需点开页面确认"
            },
            cookieNames = names,
        )
    }

    /** 只取 Cookie 名，不取值——用于校准探测规则，不泄露任何凭证。 */
    private fun cookieNames(cookieHeader: String): List<String> =
        cookieHeader.split(';')
            .mapNotNull { it.substringBefore('=').trim().takeIf(String::isNotBlank) }
            .distinct()
            .take(24)

    fun inspectAll(): List<AccountInfo> = targets.map { inspect(it) }
}
