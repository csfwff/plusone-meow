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
import com.sszsj.plusone.ui.detail.DetailScreen
import com.sszsj.plusone.ui.diagnostics.DiagnosticsScreen
import com.sszsj.plusone.ui.epic.EpicClaimScreen
import com.sszsj.plusone.ui.list.FreebieListScreen
import com.sszsj.plusone.ui.list.FreebieListViewModel
import com.sszsj.plusone.ui.manual.ManualEntryScreen
import com.sszsj.plusone.ui.settings.SettingsScreen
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

    const val WEB = "web?url={url}&title={title}&capture={capture}"
    const val EPIC_CLAIM = "epic?slug={slug}&url={url}"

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
                onOpenUrl = { url -> openSmart(navController, url) },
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
                onOpenUrl = { url -> openSmart(navController, url) },
                vm = vm,
            )
        }

        composable(Routes.MANUAL) {
            ManualEntryScreen(
                onBack = { navController.popBackStack() },
                onOpenUrl = { url -> openSmart(navController, url) },
            )
        }

        composable(Routes.SETTINGS) {
            val vm: FreebieListViewModel = viewModel(factory = FreebieListViewModel.Factory)
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                vm = vm,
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
                onOpenUrl = { url -> openSmart(navController, url) },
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
 * 打开链接的策略：Epic 商品页走专用页（可选自动流程），其它走普通 WebView。
 * 诊断模式打开时，普通 WebView 也允许抓取整页。
 */
private fun openSmart(navController: androidx.navigation.NavController, url: String) {
    val capture = ServiceLocator.settings.state.value.debugDiagnostics
    val slug = extractEpicSlug(url)
    if (slug != null) {
        navController.navigate(Routes.epicClaim(slug, url))
    } else {
        navController.navigate(
            Routes.web(
                url,
                if (url.contains("steampowered")) "Steam" else "打开页面",
                capture = capture,
            ),
        )
    }
}

private fun extractEpicSlug(url: String): String? {
    if (!url.contains("store.epicgames.com")) return null
    val match = Regex("""/p/([A-Za-z0-9\-_.]+)""").find(url) ?: return null
    return match.groupValues[1].takeIf { it.isNotBlank() }
}
