package com.sszsj.plusone.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.ui.accounts.AccountsScreen
import com.sszsj.plusone.ui.detail.DetailScreen
import com.sszsj.plusone.ui.diagnostics.DiagnosticsScreen
import com.sszsj.plusone.ui.epic.EpicClaimScreen
import com.sszsj.plusone.ui.list.FreebieListScreen
import com.sszsj.plusone.ui.list.FreebieListViewModel
import com.sszsj.plusone.ui.manual.ManualEntryScreen
import com.sszsj.plusone.ui.settings.SettingsScreen
import com.sszsj.plusone.ui.web.GenericClaimScreen
import com.sszsj.plusone.ui.web.WebScreen

object Routes {
    const val LIST = "list"
    const val DETAIL = "detail/{id}"
    const val MANUAL = "manual"
    const val SETTINGS = "settings"

    /**
     * 诊断页支持带上 app id，既可以站内跳转，也可以从外部深链直达：
     * `adb shell am start -a android.intent.action.VIEW -d "plusone://diag?app=2073620"`
     */
    const val DIAGNOSTICS = "diagnostics?app={app}"
    const val DIAGNOSTICS_DEEPLINK = "plusone://diag?app={app}"

    /** 统一的账号与登录管理。 */
    const val ACCOUNTS = "accounts"
    const val ACCOUNTS_DEEPLINK = "plusone://accounts"

    const val WEB = "web?url={url}&title={title}&capture={capture}"
    const val EPIC_CLAIM = "epic?slug={slug}&url={url}"

    /** 通用领取页（GOG / IndieGala / itch.io 共用），也支持深链直达。 */
    const val WEB_CLAIM = "claim?platform={platform}&url={url}"
    const val WEB_CLAIM_DEEPLINK = "plusone://claim?platform={platform}&url={url}"

    fun webClaim(platform: String, url: String) =
        "claim?platform=${Uri.encode(platform)}&url=${Uri.encode(url)}"

    /**
     * Epic 领取页深链，方便外部直接拉起状态机：
     * `adb shell am start -a android.intent.action.VIEW -d "plusone://epic?slug=xxx&url=<encoded>"`
     */
    const val EPIC_CLAIM_DEEPLINK = "plusone://epic?slug={slug}&url={url}"

    /**
     * 通用"打开一个页面"入口，方便从外部直达（例如去授权页核对）：
     * `adb shell am start -a android.intent.action.VIEW -d "plusone://open?url=<encoded>"`
     */
    const val OPEN_URL = "openurl?url={url}"
    const val OPEN_URL_DEEPLINK = "plusone://open?url={url}"

    fun detail(id: String) = "detail/${Uri.encode(id)}"

    fun diagnostics(appId: String = "") =
        "diagnostics?app=${Uri.encode(appId)}"

    fun web(url: String, title: String, capture: Boolean = false) =
        "web?url=${Uri.encode(url)}&title=${Uri.encode(title)}&capture=$capture"

    fun epicClaim(slug: String, url: String) =
        "epic?slug=${Uri.encode(slug)}&url=${Uri.encode(url)}"
}

@Composable
fun AppNav() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.LIST) {

        composable(Routes.LIST) {
            val vm: FreebieListViewModel = viewModel(factory = FreebieListViewModel.Factory)
            FreebieListScreen(
                vm = vm,
                onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                onOpenManual = { navController.navigate(Routes.MANUAL) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenUrl = { url, platform -> openSmart(navController, url, platform) },
                onOpenLogin = { url ->
                    navController.navigate(Routes.web(url, "Steam 登录 / 领取", capture = false))
                },
            )
        }

        composable(
            route = Routes.DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val vm: FreebieListViewModel = viewModel(factory = FreebieListViewModel.Factory)
            DetailScreen(
                id = id,
                onBack = { navController.popBackStack() },
                onOpenUrl = { url, platform -> openSmart(navController, url, platform) },
                vm = vm,
            )
        }

        composable(Routes.MANUAL) {
            ManualEntryScreen(
                onBack = { navController.popBackStack() },
                onOpenUrl = { url -> openSmart(navController, url, null) },
            )
        }

        composable(Routes.SETTINGS) {
            val vm: FreebieListViewModel = viewModel(factory = FreebieListViewModel.Factory)
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                onOpenAccounts = { navController.navigate(Routes.ACCOUNTS) },
                vm = vm,
            )
        }

        composable(
            route = Routes.ACCOUNTS,
            deepLinks = listOf(navDeepLink { uriPattern = Routes.ACCOUNTS_DEEPLINK }),
        ) {
            AccountsScreen(
                onBack = { navController.popBackStack() },
                onOpenLogin = { url, title ->
                    navController.navigate(Routes.web(url, title, capture = false))
                },
            )
        }

        composable(
            route = Routes.DIAGNOSTICS,
            arguments = listOf(navArgument("app") { type = NavType.StringType; defaultValue = "" }),
            deepLinks = listOf(navDeepLink { uriPattern = Routes.DIAGNOSTICS_DEEPLINK }),
        ) { entry ->
            DiagnosticsScreen(
                initialAppId = entry.arguments?.getString("app").orEmpty(),
                onBack = { navController.popBackStack() },
                onOpenUrl = { url -> openSmart(navController, url, null) },
                onOpenCapture = { url ->
                    navController.navigate(Routes.web(url, "抓取（诊断）", capture = true))
                },
            )
        }

        composable(
            route = Routes.WEB,
            arguments = listOf(
                navArgument("url") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType },
                navArgument("capture") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            val url = entry.arguments?.getString("url").orEmpty()
            val title = entry.arguments?.getString("title").orEmpty()
            val capture = entry.arguments?.getBoolean("capture") ?: false
            WebScreen(
                url = url,
                title = title,
                allowCapture = capture,
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.OPEN_URL,
            arguments = listOf(navArgument("url") { type = NavType.StringType }),
            deepLinks = listOf(navDeepLink { uriPattern = Routes.OPEN_URL_DEEPLINK }),
        ) { entry ->
            val url = entry.arguments?.getString("url").orEmpty()
            WebScreen(
                url = url,
                title = "页面",
                // 调试入口，允许抓取：用来核对授权页这类"只能眼看"的页面
                allowCapture = true,
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.WEB_CLAIM,
            arguments = listOf(
                navArgument("platform") { type = NavType.StringType },
                navArgument("url") { type = NavType.StringType },
            ),
            deepLinks = listOf(navDeepLink { uriPattern = Routes.WEB_CLAIM_DEEPLINK }),
        ) { entry ->
            GenericClaimScreen(
                profileId = entry.arguments?.getString("platform").orEmpty(),
                url = entry.arguments?.getString("url").orEmpty(),
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.EPIC_CLAIM,
            arguments = listOf(
                navArgument("slug") { type = NavType.StringType },
                navArgument("url") { type = NavType.StringType },
            ),
            deepLinks = listOf(navDeepLink { uriPattern = Routes.EPIC_CLAIM_DEEPLINK }),
        ) { entry ->
            val slug = entry.arguments?.getString("slug").orEmpty()
            val url = entry.arguments?.getString("url").orEmpty()
            EpicClaimScreen(slug = slug, url = url, onBack = { navController.popBackStack() })
        }
    }
}

/**
 * 打开链接的策略：
 * 1. Epic 商品页 → 专用领取页（slug 从 URL 里能稳定解析出来）；
 * 2. GOG / IndieGala / itch.io → 通用领取页（**按条目平台判断，不看 URL 域名**——
 *    GamerPower 给的链接指向它自己的跳转页，域名判断会把 itch 条目开成普通网页）；
 * 3. 其余 → 普通 WebView（诊断模式打开时允许抓取）。
 */
private fun openSmart(
    navController: androidx.navigation.NavController,
    url: String,
    platform: com.sszsj.plusone.domain.Platform?,
) {
    val capture = ServiceLocator.settings.state.value.debugDiagnostics

    // 跳转链接（GamerPower 那种）如果以前打开过，直接用记录下来的真实商店页。
    // 这样 Epic 的 slug 就能解析出来，领取页里的"自动领取"按钮不会消失。
    val realUrl = com.sszsj.plusone.automation.web.UrlResolver.resolve(ServiceLocator.context(), url)

    // Epic 一律进领取页：slug 解析不出来（GamerPower 跳转链接）时把它置空，
    // 由领取页直接用 URL 加载——否则会退化成普通网页、没有"自动领取"按钮（用户反馈过）。
    if (platform == com.sszsj.plusone.domain.Platform.EPIC) {
        navController.navigate(Routes.epicClaim(extractEpicSlug(realUrl).orEmpty(), realUrl))
        return
    }

    val profileId = when (platform) {
        com.sszsj.plusone.domain.Platform.INDIEGALA -> "indiegala"
        com.sszsj.plusone.domain.Platform.ITCH -> "itch"
        com.sszsj.plusone.domain.Platform.GOG -> "gog"
        com.sszsj.plusone.domain.Platform.FANATICAL -> "fanatical"
        com.sszsj.plusone.domain.Platform.FAB -> "fab"
        com.sszsj.plusone.domain.Platform.STOVE -> "stove"
        else -> claimProfileForUrl(realUrl)
    }
    if (profileId != null) {
        navController.navigate(Routes.webClaim(profileId, realUrl))
        return
    }

    navController.navigate(
        Routes.web(
            realUrl,
            when {
                url.contains("steampowered") -> "Steam"
                url.contains("epicgames") -> "Epic"
                else -> "打开页面"
            },
            capture = capture,
        ),
    )
}

/** 手动入口只有 URL、没有平台信息时的兜底判断。 */
private fun claimProfileForUrl(url: String): String? = when {
    url.contains("indiegala.com", ignoreCase = true) -> "indiegala"
    url.contains("itch.io", ignoreCase = true) -> "itch"
    url.contains("gog.com", ignoreCase = true) -> "gog"
    url.contains("fanatical.com", ignoreCase = true) -> "fanatical"
    url.contains("fab.com", ignoreCase = true) -> "fab"
    url.contains("onstove.com", ignoreCase = true) -> "stove"
    else -> null
}

private fun extractEpicSlug(url: String): String? {
    if (!url.contains("store.epicgames.com")) return null
    val match = Regex("""/p/([A-Za-z0-9\-_.]+)""").find(url) ?: return null
    return match.groupValues[1].takeIf { it.isNotBlank() }
}
