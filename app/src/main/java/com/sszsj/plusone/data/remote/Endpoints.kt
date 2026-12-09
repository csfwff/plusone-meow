package com.sszsj.plusone.data.remote

/** 一个静态数据源端点（主源 / 备源）。 */
data class Endpoint(
    val name: String,
    val baseUrl: String,
) {
    fun versionUrl(): String = baseUrl.trimEnd('/') + "/data/version.json"
    fun freebiesUrl(): String = baseUrl.trimEnd('/') + "/data/freebies.json"
    fun selectorsUrl(): String = baseUrl.trimEnd('/') + "/data/epic-selectors.json"
}

/**
 * 数据仓库坐标。用户只需填一行 `owner/repo`（可带 `@branch`），
 * 也能直接贴一个完整 base URL（此时只启用自定义单端点）。
 *
 * 降级顺序固定为 raw → Pages → jsDelivr：jsDelivr 边缘缓存 12 小时、浏览器 7 天，
 * 撑不起"≤2 小时"的延迟承诺，所以只能做第三降级（规格 §0 第 5 条）。
 */
data class RepoSpec(
    val rawInput: String,
    val owner: String? = null,
    val repo: String? = null,
    val branch: String = "main",
    val customBaseUrl: String? = null,
) {

    fun endpoints(): List<Endpoint> {
        customBaseUrl?.let { return listOf(Endpoint("custom", it)) }
        val o = owner ?: return emptyList()
        val r = repo ?: return emptyList()
        return listOf(
            Endpoint("raw", "https://raw.githubusercontent.com/$o/$r/$branch/"),
            Endpoint("pages", "https://$o.github.io/$r/"),
            Endpoint("jsdelivr", "https://cdn.jsdelivr.net/gh/$o/$r@$branch/"),
        )
    }

    /** 还是占位仓库：不该真的发请求，直接展示内置样例并提示去配置。 */
    val isPlaceholder: Boolean
        get() = customBaseUrl == null && owner == PLACEHOLDER_OWNER

    companion object {
        /** 只有用户手填成这个占位符时才当作"没配置"；默认值已经是真实仓库。 */
        const val PLACEHOLDER_OWNER = "CHANGE_ME"

        const val DEFAULT = "csfwff/plusone-meow-data"

        /**
         * 支持四种写法：
         * - `owner/repo`
         * - `owner/repo@branch`
         * - `https://github.com/owner/repo`（自动取默认分支 main）
         * - 任意以 http 开头的 base URL（自定义单端点）
         */
        fun parse(input: String): RepoSpec {
            val trimmed = input.trim().removeSuffix("/")
            if (trimmed.isEmpty()) return parse(DEFAULT)

            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                val gh = Regex("""^https?://github\.com/([^/]+)/([^/]+)/?$""").find(trimmed)
                if (gh != null) {
                    return RepoSpec(
                        rawInput = input,
                        owner = gh.groupValues[1],
                        repo = gh.groupValues[2].removeSuffix(".git"),
                        branch = "main",
                    )
                }
                return RepoSpec(rawInput = input, customBaseUrl = trimmed)
            }

            val branchSep = trimmed.lastIndexOf('@')
            val path = if (branchSep > 0) trimmed.substring(0, branchSep) else trimmed
            val branch = if (branchSep > 0) trimmed.substring(branchSep + 1) else "main"
            val parts = path.split('/').filter { it.isNotBlank() }
            // 非法输入不静默回落到占位仓库：宁可让上层报"数据源地址无效"，
            // 也不要让用户以为自己填的地址在生效。
            if (parts.size < 2) return RepoSpec(rawInput = input)
            return RepoSpec(
                rawInput = input,
                owner = parts[0],
                repo = parts[1],
                branch = branch,
            )
        }
    }
}
