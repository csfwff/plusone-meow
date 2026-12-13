package com.sszsj.plusone.domain

/** 领取类型。契约见规格 §5.2，只允许这五个值，未知一律 unknown（安全侧）。 */
enum class FreeType(val raw: String) {
    KEEP("keep"),
    LIMITED("limited"),
    KEY("key"),
    DLC("dlc"),
    UNKNOWN("unknown");

    companion object {
        fun from(raw: String?): FreeType =
            entries.firstOrNull { it.raw == raw?.lowercase() } ?: UNKNOWN
    }
}

/**
 * 证据强度。只有 `keep + high` 才可能出现自动入库按钮；
 * `high` 必须是一手 API 解析出可用 sub_id。
 */
enum class Confidence(val raw: String) {
    HIGH("high"),
    MEDIUM("medium"),
    LOW("low");

    companion object {
        fun from(raw: String?): Confidence =
            entries.firstOrNull { it.raw == raw?.lowercase() } ?: LOW
    }
}

enum class Platform(val raw: String) {
    STEAM("steam"),
    EPIC("epic"),
    GOG("gog"),
    ITCH("itch"),
    INDIEGALA("indiegala"),
    FANATICAL("fanatical"),
    STOVE("stove"),
    UNITY("unity"),
    UBISOFT("ubisoft"),
    MICROSOFT("microsoft"),
    FAB("fab"),
    OTHER("other");

    companion object {
        fun from(raw: String?): Platform = when (raw?.lowercase()?.trim()) {
            "steam" -> STEAM
            "epic" -> EPIC
            "gog" -> GOG
            "itch", "itch.io", "itchio" -> ITCH
            "indiegala", "indie gala" -> INDIEGALA
        "fanatical" -> FANATICAL
        "fab", "fab.com" -> FAB
        "stove", "onstove" -> STOVE
        "unity", "assetstore" -> UNITY
        "ubisoft", "uplay" -> UBISOFT
        "microsoft", "xbox", "msstore" -> MICROSOFT
            else -> OTHER
        }
    }
}

/** 本地状态，采集端刷新时必须保留。 */
enum class ClaimStatus(val raw: String) {
    UNCLAIMED("unclaimed"),
    CLAIMED("claimed"),
    IGNORED("ignored");

    companion object {
        fun from(raw: String?): ClaimStatus =
            entries.firstOrNull { it.raw == raw?.lowercase() } ?: UNCLAIMED
    }
}

/** 采集端 status 字段 + 客户端按 end_at 计算的过期判定。 */
enum class ItemStatus(val raw: String) {
    ACTIVE("active"),
    EXPIRED("expired");

    companion object {
        fun from(raw: String?): ItemStatus =
            entries.firstOrNull { it.raw == raw?.lowercase() } ?: ACTIVE
    }
}

/** 领取通道，来自采集端 `extra.claim_channel`。 */
enum class ClaimChannel(val raw: String) {
    /** 采集端已解析出可用 sub_id，客户端可直接发原生请求。 */
    API("api"),

    /** 采集端没拿到包号，客户端需在登录态页面里"发现"包号（通道二）。 */
    PAGE("page"),

    /** 只能人工。 */
    MANUAL("manual");

    companion object {
        fun from(raw: String?): ClaimChannel =
            entries.firstOrNull { it.raw == raw?.lowercase() } ?: MANUAL
    }
}
