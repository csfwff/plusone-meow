package com.sszsj.plusone.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 本地条目缓存。字段是契约字段的类型化副本；
 * [claimStatus] 是**本地状态**，采集端刷新时必须原样保留（规格 §4.6）。
 */
@Entity(tableName = "freebies")
data class FreebieEntity(
    @PrimaryKey val id: String,
    val platform: String,
    val title: String,
    val url: String,
    val freeType: String,
    val status: String,
    val startAt: Long?,
    val endAt: Long?,
    val source: String,
    val confidence: String,
    val fetchedAt: Long?,
    val appId: String?,
    val subId: String?,
    val originalPrice: String?,
    val isF2pConversion: Boolean,
    val claimChannel: String,
    /** 封面图 URL，可能为空。 */
    val imageUrl: String? = null,
    /** 手游赠品（Epic 移动端），WebView 里点不出结果。 */
    val isMobile: Boolean = false,
    /** 需要输入才能 0 元的优惠码（Unity 每周轮换）。 */
    val coupon: String? = null,
    val lastSeen: Long,
    val claimStatus: String = "unclaimed",
)

/** 只读投影，用于在刷新时保留本地状态。 */
data class ClaimStateRow(
    val id: String,
    val claimStatus: String,
)
