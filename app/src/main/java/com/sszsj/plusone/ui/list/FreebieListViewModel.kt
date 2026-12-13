package com.sszsj.plusone.ui.list

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.domain.ClaimStatus
import com.sszsj.plusone.domain.FreebieFilter
import com.sszsj.plusone.domain.FreebieView
import com.sszsj.plusone.domain.Platform
import com.sszsj.plusone.domain.SortMode
import com.sszsj.plusone.automation.steam.ClaimOutcome
import com.sszsj.plusone.automation.steam.SteamClaimEngine
import com.sszsj.plusone.automation.steam.describe
import com.sszsj.plusone.data.settings.SettingsStore
import kotlinx.coroutines.launch

class FreebieListViewModel(
    private val settings: SettingsStore = ServiceLocator.settings,
    private val steam: SteamClaimEngine = ServiceLocator.steamEngine,
) : ViewModel() {

    private val repository = ServiceLocator.repository

    val items = repository.items
    val sync = repository.sync
    val settingsState = settings.state

    var filter by mutableStateOf(FreebieFilter())
        private set

    /** 领取结果要给人看，所以放在 UI 状态里而不是日志里。 */
    var claimMessage by mutableStateOf<String?>(null)
        private set

    var claimingId by mutableStateOf<String?>(null)
        private set

    /** 下拉刷新/手动刷新共用：刷新期间显示转圈。 */
    var refreshing by mutableStateOf(false)
        private set

    /** Steam 已拥有（本地落盘缓存，断网也能标）。 */
    var ownedIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    init {
        // 注意：这里**不**先灌样例数据。
        // 先灌会让"本地库为空"这个判断永远为假，于是一旦收到 304，
        // 列表就守着样例不放（真机踩过）。样例只在"同步失败且本地为空"时兜底。
        ServiceLocator.runLog.line("启动", "数据源=${settings.state.value.repoInput}，本地 ${items.value.size} 条")
        refresh()
        viewModelScope.launch {
            ownedIds = runCatching { ServiceLocator.ownedProbe.owned() }.getOrNull() ?: emptySet()
        }
    }

    fun refresh(force: Boolean = false) = viewModelScope.launch {
        refreshing = true
        ServiceLocator.runLog.line("同步", "开始（force=$force）")
        try {
            repository.refresh(force)
            ServiceLocator.runLog.line(
                "同步",
                "完成：${items.value.size} 条，状态=${sync.value::class.simpleName}",
            )
        } catch (e: Exception) {
            ServiceLocator.runLog.line("同步", "失败：${e.message ?: e::class.simpleName}")
        } finally {
            refreshing = false
        }
    }

    /** 列表里的"已在库"判断，走本地缓存，不联网。 */
    fun isOwned(item: FreebieView): Boolean =
        item.platform == Platform.STEAM && ServiceLocator.ownedProbe.isOwned(item.appId)

    fun setQuery(query: String) {
        filter = filter.copy(query = query)
    }

    /** 整组设置平台筛选（对话框的"全选/清空"用）。 */
    fun setPlatforms(platforms: Set<Platform>) {
        filter = filter.copy(platforms = platforms)
    }

    fun togglePlatform(platform: Platform) {
        filter = filter.copy(
            platforms = if (platform in filter.platforms) filter.platforms - platform
            else filter.platforms + platform,
        )
    }

    fun setShowExpired(value: Boolean) {
        filter = filter.copy(showExpired = value)
    }

    fun setSort(sort: SortMode) {
        filter = filter.copy(sort = sort)
    }

    fun clearClaimMessage() {
        claimMessage = null
    }

    /** 单条自动入库：结果一律落成一句人话，成功才改本地状态。 */
    fun autoClaim(item: FreebieView) {
        if (claimingId != null) return

        // 防手滑：同条目冷却 / 同平台间隔 / 每小时上限 / 上次需人工则静默
        val limiter = ServiceLocator.attemptLimiter
        val verdict = limiter.check(item.id, item.platform.raw)
        if (!verdict.allowed) {
            ServiceLocator.runLog.line("限制", "${item.title}: ${verdict.reason}")
            claimMessage = verdict.reason
            return
        }

        claimingId = item.id
        viewModelScope.launch {
            ServiceLocator.runLog.line(
                "领取",
                "开始 ${item.platform.raw} / ${item.title} (app=${item.appId ?: "-"}, sub=${item.subId ?: "-"})",
            )
            val outcome = steam.claim(item, allowChannelTwo = true)
            val ok = outcome is ClaimOutcome.Claimed || outcome is ClaimOutcome.AlreadyOwned
            if (ok) repository.setClaimStatus(item.id, ClaimStatus.CLAIMED)

            val needsManual = !ok
            limiter.record(item.id, item.platform.raw, needsManual)
            ServiceLocator.runLog.line(
                "结果",
                "${item.title}: ${outcome.describe()}${if (needsManual) "（转为人工）" else ""}",
            )

            claimingId = null
            claimMessage = outcome.describe()
        }
    }

    /** 批量：串行、受配额约束，遇到限流立刻停。 */
    fun autoClaimAll(candidates: List<FreebieView>) {
        if (claimingId != null) return
        viewModelScope.launch {
            var claimed = 0
            var stopped: String? = null
            for (item in candidates.filter { it.canAutoClaim }) {
                claimingId = item.id
                val outcome = steam.claim(item, allowChannelTwo = true)
                when (outcome) {
                    is ClaimOutcome.Claimed, is ClaimOutcome.AlreadyOwned -> {
                        repository.setClaimStatus(item.id, ClaimStatus.CLAIMED)
                        claimed++
                        kotlinx.coroutines.delay(com.sszsj.plusone.di.ServiceLocator.quotaPolicy.jitterDelay())
                    }

                    is ClaimOutcome.RateLimited -> {
                        stopped = outcome.describe()
                        break
                    }

                    is ClaimOutcome.NeedLogin -> {
                        stopped = outcome.describe()
                        break
                    }

                    else -> Unit
                }
            }
            claimingId = null
            claimMessage = when {
                stopped != null -> "已领取 $claimed 个。$stopped"
                claimed == 0 -> "没有可自动领取的条目（需要 keep + 高可信 + 未过期）"
                else -> "已领取 $claimed 个。可以在「已领取」里查看。"
            }
        }
    }

    fun markClaimed(id: String) = viewModelScope.launch {
        repository.setClaimStatus(id, ClaimStatus.CLAIMED)
    }

    fun markIgnored(id: String) = viewModelScope.launch {
        repository.setClaimStatus(id, ClaimStatus.IGNORED)
    }

    fun markUnclaimed(id: String) = viewModelScope.launch {
        repository.setClaimStatus(id, ClaimStatus.UNCLAIMED)
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { FreebieListViewModel() }
        }
    }
}
