package com.sszsj.plusone.automation.steam

/**
 * "已在库"角标的数据源（仅 Steam）。
 *
 * 两个坑都在这：
 * 1. `dynamicstore/userdata` 未登录也返回 200 + 空数组，与"库是空的"同构，
 *    所以**必须先判登录态**（`steamLoginSecure`），否则会给所有游戏打错角标；
 * 2. 结果缓存 30 分钟，避免每次进手动入口都打一次接口。
 *
 * Epic 侧不给角标：判定需要 launcher Bearer，成本高且不准（规格 §4.2）。
 */
class OwnedAppsProbe(
    private val endpoints: SteamEndpoints = SteamEndpoints(),
    private val ttlMillis: Long = 30 * 60 * 1000L,
) {

    @Volatile
    private var cached: Pair<Long, Set<Long>>? = null

    suspend fun owned(): Set<Long>? {
        val now = System.currentTimeMillis()
        cached?.let { (at, set) -> if (now - at < ttlMillis) return set }
        if (!endpoints.isLoggedIn()) return null
        val fresh = endpoints.ownedApps() ?: return cached?.second
        cached = now to fresh
        return fresh
    }

    fun invalidate() {
        cached = null
    }
}
