package com.sszsj.plusone.ui.web

import com.sszsj.plusone.automation.web.WebViewSession
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.domain.Platform

/** 按平台清理登录数据，避免"清 Steam 把 Epic 也清掉"。 */
object WebViewSessionCleaner {

    fun clear(platform: Platform) {
        val domains = when (platform) {
            Platform.STEAM -> listOf("steampowered.com", "steamcommunity.com", "steamstatic.com")
            Platform.EPIC -> listOf("epicgames.com", "epicgames.dev", "hcaptcha.com")
            Platform.GOG -> listOf("gog.com", "gog-statics.com")
            Platform.ITCH -> listOf("itch.io", "itch.zone")
            Platform.INDIEGALA -> listOf("indiegala.com")
            Platform.FANATICAL -> listOf("fanatical.com")
            Platform.FAB -> listOf("fab.com", "epicgames.com")
            Platform.STOVE -> listOf("onstove.com")
            Platform.UNITY -> listOf("unity.com", "unity3d.com")
            Platform.UBISOFT -> listOf("ubisoft.com", "ubisoftconnect.com")
            Platform.MICROSOFT -> listOf("microsoft.com", "live.com", "xbox.com")
            Platform.OTHER -> emptyList()
        }
        val context = ServiceLocator.context()
        WebViewSession(containerId = "default", context = context).clearForDomains(domains)
    }
}
