package com.sszsj.plusone.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `data/version.json`（规格 §5.4）。 */
@Serializable
data class VersionDto(
    val hash: String = "",
    val count: Int = 0,
    @SerialName("updated_at") val updatedAt: String? = null,
)

/** `data/freebies.json`（规格 §5.1）。整个文件是一个数组。 */
@Serializable
data class FreebieDto(
    val id: String,
    val platform: String = "",
    val title: String = "",
    val url: String = "",
    @SerialName("free_type") val freeType: String? = null,
    val status: String? = null,
    @SerialName("start_at") val startAt: String? = null,
    @SerialName("end_at") val endAt: String? = null,
    val source: String = "",
    val confidence: String? = null,
    @SerialName("fetched_at") val fetchedAt: String? = null,
    val extra: ExtraDto? = null,
)

@Serializable
data class ExtraDto(
    @SerialName("app_id") val appId: String? = null,
    @SerialName("sub_id") val subId: String? = null,
    @SerialName("original_price") val originalPrice: String? = null,
    @SerialName("is_f2p_conversion") val isF2pConversion: Boolean = false,
    @SerialName("claim_channel") val claimChannel: String? = null,
    /** 手游赠品：GamerPower 的 platforms 里写 Android/iOS。 */
    @SerialName("is_mobile") val isMobile: Boolean = false,
    /** Unity 这类每周轮换的优惠码，必须带出来给用户下单时输入。 */
    val coupon: String? = null,
    /** 封面图 URL。采集端给不到就是这个字段缺失，UI 有占位。 */
    val image: String? = null,
)

object JsonHolder {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }
}
