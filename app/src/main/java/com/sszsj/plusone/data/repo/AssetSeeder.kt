package com.sszsj.plusone.data.repo

import android.content.Context
import com.sszsj.plusone.data.local.FreebieDao
import com.sszsj.plusone.data.local.toEntity
import com.sszsj.plusone.data.model.FreebieDto
import com.sszsj.plusone.data.model.JsonHolder
import com.sszsj.plusone.data.model.VersionDto
import com.sszsj.plusone.core.Clock
import kotlinx.serialization.builtins.ListSerializer

/**
 * 内置样例数据。
 *
 * 存在的意义不是"凑数"，而是让 App 在**第一次打开且没有网**时也能看到真实形状的列表，
 * 以及在有网但数据仓库还没建好时（`CHANGE_ME` 占位）不至于白屏。
 * 一旦从网络成功拉到数据，样例会被整体替换掉。
 */
class AssetSeeder(private val context: Context, private val dao: FreebieDao) {

    suspend fun seedIfEmpty(): Boolean {
        if (dao.count() > 0) return false
        val freebies = readAsset("fixtures/freebies.json") ?: return false
        val parsed = runCatching {
            JsonHolder.json.decodeFromString(ListSerializer(FreebieDto.serializer()), freebies)
        }.getOrNull() ?: return false
        val now = Clock.now()
        dao.replaceAll(parsed.map { it.toEntity(now) })
        return true
    }

    suspend fun version(): VersionDto? {
        val text = readAsset("fixtures/version.json") ?: return null
        return runCatching { JsonHolder.json.decodeFromString<VersionDto>(text) }.getOrNull()
    }

    private fun readAsset(name: String): String? = runCatching {
        context.assets.open(name).bufferedReader().use { it.readText() }
    }.getOrNull()
}
