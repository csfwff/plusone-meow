package com.sszsj.plusone.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoSpecTest {

    @Test
    fun `owner-repo 展开成三级降级，顺序是 raw 在前 jsdelivr 在后`() {
        val endpoints = RepoSpec.parse("someuser/plusone-data").endpoints()
        assertEquals(listOf("raw", "pages", "jsdelivr"), endpoints.map { it.name })
        assertEquals(
            "https://raw.githubusercontent.com/someuser/plusone-data/main/",
            endpoints[0].baseUrl,
        )
        assertEquals("https://someuser.github.io/plusone-data/", endpoints[1].baseUrl)
        assertEquals("https://cdn.jsdelivr.net/gh/someuser/plusone-data@main/", endpoints[2].baseUrl)
    }

    @Test
    fun `可以指定分支`() {
        val endpoints = RepoSpec.parse("user/repo@gh-pages").endpoints()
        assertTrue(endpoints[0].baseUrl.endsWith("/user/repo/gh-pages/"))
        assertTrue(endpoints[2].baseUrl.contains("@gh-pages/"))
    }

    @Test
    fun `github 链接会被拆成 owner 与 repo`() {
        val spec = RepoSpec.parse("https://github.com/user/repo")
        assertEquals("user", spec.owner)
        assertEquals("repo", spec.repo)
    }

    @Test
    fun `任意 base URL 走自定义单端点`() {
        val endpoints = RepoSpec.parse("https://example.com/data/").endpoints()
        assertEquals(1, endpoints.size)
        assertEquals("custom", endpoints[0].name)
        assertEquals("https://example.com/data", endpoints[0].baseUrl)
    }

    @Test
    fun `空输入回落到默认占位仓库`() {
        val spec = RepoSpec.parse("   ")
        assertEquals("CHANGE_ME", spec.owner)
        assertEquals("plusone-data", spec.repo)
    }

    @Test
    fun `残缺输入不会产生半截端点`() {
        assertNull(RepoSpec.parse("onlyone").owner)
        assertTrue(RepoSpec.parse("onlyone").endpoints().isEmpty())
    }

    @Test
    fun `占位仓库要被识别出来，避免无意义的网络请求`() {
        assertTrue(RepoSpec.parse("CHANGE_ME/plusone-data").isPlaceholder)
        assertTrue(RepoSpec.parse("  ").isPlaceholder)
        assertFalse(RepoSpec.parse("realuser/plusone-data").isPlaceholder)
        // 自定义 base URL 即使字面上像占位，也不是占位仓库
        assertFalse(RepoSpec.parse("https://example.com/CHANGE_ME/").isPlaceholder)
    }

    @Test
    fun `端点拼接出正确的文件地址`() {
        val endpoint = Endpoint("raw", "https://example.com/base/")
        assertEquals("https://example.com/base/data/version.json", endpoint.versionUrl())
        assertEquals("https://example.com/base/data/freebies.json", endpoint.freebiesUrl())
    }
}
