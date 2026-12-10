package com.sszsj.plusone.di

import android.content.Context
import com.sszsj.plusone.automation.epic.EpicSelectorsLoader
import com.sszsj.plusone.automation.search.StoreSearch
import com.sszsj.plusone.automation.steam.OwnedAppsProbe
import com.sszsj.plusone.automation.steam.QuotaPolicy
import com.sszsj.plusone.automation.steam.QuotaStore
import com.sszsj.plusone.automation.steam.SteamClaimEngine
import com.sszsj.plusone.automation.steam.SteamEndpoints
import com.sszsj.plusone.data.local.PlusOneDatabase
import com.sszsj.plusone.data.remote.FreebieRemote
import com.sszsj.plusone.data.repo.AssetSeeder
import com.sszsj.plusone.data.repo.FreebieRepository
import com.sszsj.plusone.data.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 手工依赖注入。单 module、依赖关系简单，用 Hilt 是纯开销。
 */
object ServiceLocator {

    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** 少数需要 Context 的地方（WebStorage 清理、资源读取）。 */
    fun context(): Context = appContext

    val appScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    val settings: SettingsStore by lazy { SettingsStore(appContext) }

    private val database by lazy { PlusOneDatabase.get(appContext) }

    val repository: FreebieRepository by lazy {
        FreebieRepository(
            dao = database.freebieDao(),
            remote = FreebieRemote(),
            settings = settings,
            seeder = AssetSeeder(appContext, database.freebieDao()),
            scope = appScope,
        )
    }

    val quotaStore: QuotaStore by lazy { QuotaStore(appContext) }

    val quotaPolicy: QuotaPolicy by lazy { QuotaPolicy() }

    val steamEndpoint: SteamEndpoints by lazy { SteamEndpoints() }

    val steamEngine: SteamClaimEngine by lazy {
        SteamClaimEngine(
            endpoints = steamEndpoint,
            quotaStore = quotaStore,
            quotaPolicy = quotaPolicy,
            settings = settings,
        )
    }

    val storeSearch: StoreSearch by lazy { StoreSearch() }

    val ownedProbe: OwnedAppsProbe by lazy { OwnedAppsProbe(appContext, steamEndpoint) }

    /** 防手滑：同条目冷却、同平台间隔、每小时上限、需人工后 24 小时静默。 */
    val attemptLimiter: com.sszsj.plusone.automation.AttemptLimiter by lazy {
        com.sszsj.plusone.automation.AttemptLimiter(appContext)
    }

    /** 运行日志：每一步做了什么、依据是什么、为什么停下。 */
    val runLog: com.sszsj.plusone.data.log.RunLog by lazy {
        com.sszsj.plusone.data.log.RunLog(appContext)
    }

    fun epicConfig() = EpicSelectorsLoader.load(appContext)
}
