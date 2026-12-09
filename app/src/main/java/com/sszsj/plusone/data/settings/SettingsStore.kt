package com.sszsj.plusone.data.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * 设置。刻意用 SharedPreferences 而不是 DataStore：
 * 这里只有十几个标量，不需要事务、也不需要 Flow 管道，
 * 少一个依赖就少一处版本风险。
 */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("plusone.settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    private fun load(): AppSettings = AppSettings(
        repoInput = prefs.getString(KEY_REPO, null) ?: DEFAULT_REPO,
        riskAccepted = prefs.getBoolean(KEY_RISK, false),
        steamAutoClaimEnabled = prefs.getBoolean(KEY_STEAM_AUTO, false),
        steamChannelTwoEnabled = prefs.getBoolean(KEY_STEAM_CH2, false),
        epicAutoClaimEnabled = prefs.getBoolean(KEY_EPIC_AUTO, false),
        webAutoClaimEnabled = prefs.getBoolean(KEY_WEB_AUTO, false),
        lastHash = prefs.getString(KEY_LAST_HASH, null),
        lastSyncAt = prefs.getLong(KEY_LAST_SYNC, 0L),
        lastEndpoint = prefs.getString(KEY_LAST_ENDPOINT, null),
        expiryBannerHours = prefs.getInt(KEY_EXPIRY_BANNER, 6),
        expiryUrgentHours = prefs.getInt(KEY_EXPIRY_URGENT, 1),
        debugDiagnostics = prefs.getBoolean(KEY_DIAG, false),
    )

    private fun update(block: (SharedPreferences.Editor) -> Unit) {
        val editor = prefs.edit()
        block(editor)
        editor.apply()
        _state.value = load()
    }

    fun setRepoInput(value: String) = update { it.putString(KEY_REPO, value.trim()) }
    fun setRiskAccepted(value: Boolean) = update { it.putBoolean(KEY_RISK, value) }
    fun setSteamAutoClaim(value: Boolean) = update { it.putBoolean(KEY_STEAM_AUTO, value) }
    fun setSteamChannelTwo(value: Boolean) = update { it.putBoolean(KEY_STEAM_CH2, value) }
    fun setEpicAutoClaim(value: Boolean) = update { it.putBoolean(KEY_EPIC_AUTO, value) }
    fun setWebAutoClaim(value: Boolean) = update { it.putBoolean(KEY_WEB_AUTO, value) }
    fun setDebugDiagnostics(value: Boolean) = update { it.putBoolean(KEY_DIAG, value) }

    fun markSynced(hash: String?, endpoint: String?, epochMillis: Long) = update {
        it.putString(KEY_LAST_HASH, hash)
        it.putString(KEY_LAST_ENDPOINT, endpoint)
        it.putLong(KEY_LAST_SYNC, epochMillis)
    }

    fun markSyncTimestampOnly(epochMillis: Long) = update { it.putLong(KEY_LAST_SYNC, epochMillis) }

    fun etags(): Map<String, String> {
        val raw = prefs.getString(KEY_ETAGS, null) ?: return emptyMap()
        return runCatching {
            com.sszsj.plusone.data.model.JsonHolder.json.decodeFromString(
                MapSerializer(String.serializer(), String.serializer()),
                raw,
            )
        }.getOrDefault(emptyMap())
    }

    fun saveEtags(value: Map<String, String>) = update { editor ->
        val encoded = com.sszsj.plusone.data.model.JsonHolder.json.encodeToString(
            MapSerializer(String.serializer(), String.serializer()),
            value,
        )
        editor.putString(KEY_ETAGS, encoded)
    }

    /** 用户改数据源后，旧的 ETag 与 hash 必须作废，否则会把"没变化"错判成最新。 */
    fun resetSyncMetadata() = update {
        it.remove(KEY_ETAGS)
        it.remove(KEY_LAST_HASH)
        it.remove(KEY_LAST_SYNC)
        it.remove(KEY_LAST_ENDPOINT)
    }

    companion object {
        const val DEFAULT_REPO = "csfwff/plusone-meow-data"
        private const val KEY_REPO = "repo_input"
        private const val KEY_RISK = "risk_accepted"
        private const val KEY_STEAM_AUTO = "steam_auto_claim"
        private const val KEY_STEAM_CH2 = "steam_channel_two"
        private const val KEY_EPIC_AUTO = "epic_auto_claim"
        private const val KEY_WEB_AUTO = "web_auto_claim"
        private const val KEY_LAST_HASH = "last_hash"
        private const val KEY_LAST_SYNC = "last_sync_at"
        private const val KEY_LAST_ENDPOINT = "last_endpoint"
        private const val KEY_ETAGS = "etags"
        private const val KEY_EXPIRY_BANNER = "expiry_banner_hours"
        private const val KEY_EXPIRY_URGENT = "expiry_urgent_hours"
        private const val KEY_DIAG = "debug_diagnostics"
    }
}

data class AppSettings(
    val repoInput: String,
    val riskAccepted: Boolean,
    val steamAutoClaimEnabled: Boolean,
    val steamChannelTwoEnabled: Boolean,
    val epicAutoClaimEnabled: Boolean,
    val webAutoClaimEnabled: Boolean,
    val lastHash: String?,
    val lastSyncAt: Long,
    val lastEndpoint: String?,
    val expiryBannerHours: Int,
    val expiryUrgentHours: Int,
    val debugDiagnostics: Boolean,
) {
    /** 自动化总开关：必须先过风险确认，默认关闭（规格 §7）。 */
    val automationUnlocked: Boolean get() = riskAccepted
}
