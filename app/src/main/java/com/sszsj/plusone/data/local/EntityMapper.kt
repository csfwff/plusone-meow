package com.sszsj.plusone.data.local

import com.sszsj.plusone.core.TimeUtil
import com.sszsj.plusone.data.model.FreebieDto
import com.sszsj.plusone.domain.ClaimChannel
import com.sszsj.plusone.domain.ClaimStatus
import com.sszsj.plusone.domain.Confidence
import com.sszsj.plusone.domain.FreeType
import com.sszsj.plusone.domain.FreebieView
import com.sszsj.plusone.domain.ItemStatus
import com.sszsj.plusone.domain.Platform

fun FreebieDto.toEntity(now: Long): FreebieEntity {
    val extra = extra
    return FreebieEntity(
        id = id,
        platform = platform,
        title = title,
        url = url,
        freeType = FreeType.from(freeType).raw,
        status = ItemStatus.from(status).raw,
        startAt = TimeUtil.parseEpochOrNull(startAt),
        endAt = TimeUtil.parseEpochOrNull(endAt),
        source = source,
        confidence = Confidence.from(confidence).raw,
        fetchedAt = TimeUtil.parseEpochOrNull(fetchedAt) ?: now,
        appId = extra?.appId,
        subId = extra?.subId,
        originalPrice = extra?.originalPrice,
        isF2pConversion = extra?.isF2pConversion == true,
        claimChannel = ClaimChannel.from(extra?.claimChannel).raw,
        imageUrl = extra?.image?.takeIf { it.isNotBlank() },
        isMobile = extra?.isMobile == true,
        coupon = extra?.coupon?.takeIf { it.isNotBlank() },
        lastSeen = now,
    )
}

fun FreebieEntity.toView(): FreebieView = FreebieView(
    id = id,
    platform = Platform.from(platform),
    title = title,
    url = url,
    freeType = FreeType.from(freeType),
    status = ItemStatus.from(status),
    startAt = startAt,
    endAt = endAt,
    source = source,
    confidence = Confidence.from(confidence),
    fetchedAt = fetchedAt,
    appId = appId,
    subId = subId,
    originalPrice = originalPrice,
    isF2pConversion = isF2pConversion,
    claimChannel = ClaimChannel.from(claimChannel),
    claimStatus = ClaimStatus.from(claimStatus),
    lastSeen = lastSeen,
    rawPlatform = platform,
    imageUrl = imageUrl,
    isMobile = isMobile,
    coupon = coupon,
)
