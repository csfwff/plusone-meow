package com.sszsj.plusone.automation.steam

import android.content.Context

/**
 * "已在库"角标的数据源（仅 Steam）。
 *
 * 四个坑都在这：
 * 1. `dynamicstore/userdata` 未登录也返回 200 + 空数组，与"库是空的"同构，
 *    所以**必须先判登录态**（`steamLoginSecure`），否则会给所有游戏打错角标；
 * 2. 内存缓存 30 分钟，避免每次进手动入口都打一次接口；
 * 3. **落盘缓存 12 小时**：用户要求"是否已拥有做本地缓存"——App 重启、断网、
 *    没登录的情况下也要能标出"已在库"，只要上次成功拉过；
 * 4. Epic 侧不给角标：判定需要 launcher Bearer，成本高且不准（规格 §4.2）。
 */
class OwnedAppsProbe(
    context: Context,
    private val endpoints: SteamEndpoints = SteamEndpoints(),
    private val ttlMillis: Long = 30 * 60 * 1000L,
) {

    private val prefs = context.getSharedPreferences("plusone_owned", Context.MODE_PRIVATE)

    @Volatile
    private var cached: Pair<Long, Set<Long>>? = loadFromDisk()

    /** 同步查缓存：不联网、不阻塞界面，用于列表/详情打角标。 */
    fun isOwned(appId: String?): Boolean {
        val id = appId?.trim()?.toLongOrNull() ?: return false
        return cached?.second?.contains(id) == true
    }

    /** 缓存里有多少条（调试/展示用）。 */
    fun cachedCount(): Int = cached?.second?.size ?: 0

    suspend fun owned(): Set<Long>? {
        val now = System.currentTimeMillis()
        cached?.let { (at, set) -> if (now - at < ttlMillis) return set }
        if (!endpoints.isLoggedIn()) return cached?.second
        val fresh = endpoints.ownedApps() ?: return cached?.second
        cached = now to fresh
        saveToDisk(fresh)
        return fresh
    }

    fun invalidate() {
        cached = null
        prefs.edit().clear().apply()
    }

    private fun loadFromDisk(): Pair<Long, Set<Long>>? {
        val at = prefs.getLong(KEY_AT, 0L)
        if (at == 0L) return null
        if (System.currentTimeMillis() - at > DISK_TTL_MS) return null
        val raw = prefs.getString(KEY_IDS, "").orEmpty()
        if (raw.isBlank()) return null
        val ids = raw.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
        return at to ids
    }

    private fun saveToDisk(ids: Set<Long>) {
        prefs.edit()
            .putLong(KEY_AT, System.currentTimeMillis())
            .putString(KEY_IDS, ids.joinToString(","))
            .apply()
    }

    private companion object {
        const val KEY_AT = "owned_at"
        const val KEY_IDS = "owned_ids"
        const val DISK_TTL_MS = 12 * 60 * 60 * 1000L
    }
}
