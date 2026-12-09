package com.sszsj.plusone.data.repo

import com.sszsj.plusone.core.Clock
import com.sszsj.plusone.data.local.FreebieDao
import com.sszsj.plusone.data.local.toEntity
import com.sszsj.plusone.data.local.toView
import com.sszsj.plusone.data.remote.Endpoint
import com.sszsj.plusone.data.remote.FetchOutcome
import com.sszsj.plusone.data.remote.FreebieRemote
import com.sszsj.plusone.data.remote.RepoSpec
import com.sszsj.plusone.data.remote.failureDetail
import com.sszsj.plusone.data.remote.okEndpoint
import com.sszsj.plusone.data.remote.okValue
import com.sszsj.plusone.data.settings.SettingsStore
import com.sszsj.plusone.domain.ClaimStatus
import com.sszsj.plusone.domain.FreebieView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SyncState(
    val inProgress: Boolean = false,
    val updatedAt: Long? = null,
    val endpoint: String? = null,
    val error: List<String> = emptyList(),
    val usingSeedData: Boolean = false,
    /** 还没配数据源：只展示内置样例，不发请求、也不报"同步失败"。 */
    val placeholder: Boolean = false,
)

/**
 * 条目仓库：本地缓存 + 远端同步的唯一入口。
 *
 * 同步语义（规格 §4.1）：
 * 1. 拉 version.json（带 ETag）；304 表示业务数据没变，只更新时间戳；
 * 2. hash 变了才拉 freebies.json，整体替换本地表，同时保留 `claim_status`；
 * 3. 全部端点都失败时，若本地还是空的就灌内置样例，保证不白屏；
 * 4. 每次同步后清理 7 天前结束的条目。
 */
class FreebieRepository(
    private val dao: FreebieDao,
    private val remote: FreebieRemote,
    private val settings: SettingsStore,
    private val seeder: AssetSeeder,
    private val scope: CoroutineScope,
) {

    val items: StateFlow<List<FreebieView>> = dao.observeAll()
        .map { rows -> rows.map { it.toView() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _sync = MutableStateFlow(
        SyncState(
            updatedAt = settings.state.value.lastSyncAt.takeIf { it > 0 },
            endpoint = settings.state.value.lastEndpoint,
        ),
    )
    val sync: StateFlow<SyncState> = _sync.asStateFlow()

    private val mutex = Mutex()

    suspend fun refresh(force: Boolean = false) = mutex.withLock {
        try {
            refreshInternal(force)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // 兜底：同步过程中的任何意外都不该让 App 崩掉，只降级成一条错误提示
            _sync.value = SyncState(
                inProgress = false,
                updatedAt = settings.state.value.lastSyncAt.takeIf { it > 0 },
                error = listOf("同步异常：${error.message ?: error::class.simpleName}"),
                usingSeedData = dao.count() > 0,
            )
        }
    }

    private suspend fun refreshInternal(force: Boolean) {
        if (_sync.value.inProgress) return
        _sync.value = _sync.value.copy(inProgress = true, error = emptyList())

        val current = settings.state.value
        val spec = RepoSpec.parse(current.repoInput)
        val endpoints: List<Endpoint> = spec.endpoints()

        if (spec.isPlaceholder) {
            // 占位仓库去请求只会换来一屏错误；直接说明"还没配置"更诚实。
            seedIfEmpty()
            _sync.value = SyncState(
                inProgress = false,
                usingSeedData = true,
                placeholder = true,
            )
            return
        }

        if (endpoints.isEmpty()) {
            val seeded = seedIfEmpty()
            _sync.value = SyncState(
                inProgress = false,
                updatedAt = current.lastSyncAt.takeIf { it > 0 },
                error = listOf("数据源地址无效：${current.repoInput}"),
                usingSeedData = seeded,
            )
            return
        }

        val versionOutcome = remote.fetchVersion(endpoints, settings.etags())

        if (versionOutcome is FetchOutcome.Failed) {
            val seeded = seedIfEmpty()
            _sync.value = SyncState(
                inProgress = false,
                updatedAt = settings.state.value.lastSyncAt.takeIf { it > 0 },
                error = versionOutcome.failureDetail().distinct().take(4),
                usingSeedData = seeded,
            )
            return
        }

        if (versionOutcome is FetchOutcome.NotModified) {
            // 304 只说明"服务端没变"，不代表"本地有数据"。
            // 数据库升级重建 / 用户清过数据之后本地是空的，此时若还认 304，
            // 列表会永远停在内置样例上（真机踩过）。本地空 → 强制拉一次全量。
            if (dao.count() == 0) {
                val fetched = remote.fetchFreebies(endpoints)
                val list = fetched.okValue()
                if (list != null) {
                    val now = Clock.now()
                    dao.replaceAll(list.map { dto -> dto.toEntity(now) })
                    settings.markSynced(settings.state.value.lastHash, fetched.okEndpoint(), now)
                    pruneOld()
                    _sync.value = SyncState(
                        inProgress = false,
                        updatedAt = now,
                        endpoint = fetched.okEndpoint(),
                    )
                } else {
                    val seeded = seedIfEmpty()
                    _sync.value = SyncState(
                        inProgress = false,
                        updatedAt = settings.state.value.lastSyncAt.takeIf { it > 0 },
                        error = fetched.failureDetail().distinct().take(4),
                        usingSeedData = seeded,
                    )
                }
                return
            }

            settings.markSyncTimestampOnly(Clock.now())
            pruneOld()
            _sync.value = SyncState(
                inProgress = false,
                updatedAt = Clock.now(),
                endpoint = versionOutcome.endpoint,
            )
            return
        }

        val snapshot = versionOutcome.okValue() ?: return
        val versionEndpoint = versionOutcome.okEndpoint() ?: "unknown"

        snapshot.etag?.let { tag -> settings.saveEtags(settings.etags() + (versionEndpoint to tag)) }

        val hashChanged = force || snapshot.version.hash != current.lastHash
        if (!hashChanged) {
            val now = Clock.now()
            settings.markSynced(snapshot.version.hash, versionEndpoint, now)
            pruneOld()
            _sync.value = SyncState(inProgress = false, updatedAt = now, endpoint = versionEndpoint)
            return
        }

        val freebiesOutcome = remote.fetchFreebies(endpoints)
        if (freebiesOutcome is FetchOutcome.Failed) {
            val seeded = seedIfEmpty()
            _sync.value = SyncState(
                inProgress = false,
                updatedAt = settings.state.value.lastSyncAt.takeIf { it > 0 },
                error = freebiesOutcome.failureDetail().distinct().take(4),
                usingSeedData = seeded,
            )
            return
        }

        val list = freebiesOutcome.okValue() ?: return
        val now = Clock.now()
        dao.replaceAll(list.map { dto -> dto.toEntity(now) })
        val dataEndpoint = freebiesOutcome.okEndpoint() ?: versionEndpoint
        settings.markSynced(snapshot.version.hash, dataEndpoint, now)
        pruneOld()
        _sync.value = SyncState(inProgress = false, updatedAt = now, endpoint = dataEndpoint)
    }

    suspend fun setClaimStatus(id: String, status: ClaimStatus) {
        dao.setClaimStatus(id, status.raw)
    }

    suspend fun ensureSeedData() {
        if (dao.count() == 0) seeder.seedIfEmpty()
    }

    suspend fun byId(id: String): FreebieView? = dao.byId(id)?.toView()

    private suspend fun seedIfEmpty(): Boolean {
        val seeded = seeder.seedIfEmpty()
        return seeded || dao.count() > 0
    }

    private suspend fun pruneOld() {
        dao.deleteEndedBefore(Clock.now() - RETENTION_MILLIS)
    }

    companion object {
        /** 过期条目保留 7 天（规格 §9）。 */
        const val RETENTION_MILLIS = 7L * 24 * 60 * 60 * 1000
    }
}
