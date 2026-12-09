package com.sszsj.plusone.automation.steam

/**
 * 把结论翻译成"一句人话"。
 *
 * 放在这里而不是 UI 层：它同时被 ViewModel、通知文案和日志复用，
 * 而且规格明确要求每个失败分支都能说清"为什么"和"下一步做什么"。
 * 文案禁止出现"全自动免验证"，成功也只能说"授权已添加"而不是"已永久入库"
 * （F2P 包产生的 Complimentary license 不一定出现在库列表里，规格 §10 第 9/10 条）。
 */
fun ClaimOutcome.describe(): String = when (this) {
    is ClaimOutcome.Claimed ->
        "授权已添加。请到 Steam「账户授权」页确认；库列表/游戏数不一定立刻变化，这是正常的。"

    is ClaimOutcome.AlreadyOwned -> "你已经拥有该内容，无需重复领取。"
    is ClaimOutcome.NeedLogin -> "需要登录 Steam：请在本页完成登录（含 2FA），登录态只保存在本机。"
    is ClaimOutcome.CaptchaNeeded -> "检测到人机验证，请手动完成后再继续——App 不会尝试绕过。"
    is ClaimOutcome.RateLimited -> "已触发 Steam 限流，队列暂停 $cooldownMinutes 分钟。剩余条目会顺延。"
    is ClaimOutcome.PackageUnavailable -> "该包当前不可领取（可能已下架或限区）${code?.let { "，code=$it" } ?: ""}。不要重试。"
    is ClaimOutcome.RegionBlocked -> "该内容在你所在区域不可领取${code?.let { "，code=$it" } ?: ""}。"
    is ClaimOutcome.Skipped -> buildString {
        append("本次未发送请求：").append(reason)
        if (retryAfterMillis > 0) append("（约 ${retryAfterMillis / 60_000 + 1} 分钟后可继续）")
    }

    is ClaimOutcome.Failed -> "失败：$message${code?.let { "（code=$it）" } ?: ""}"
    is ClaimOutcome.NeedManual -> "需要你操作：$reason"
}

/** 方便 UI 决定提示的颜色。 */
enum class OutcomeTone { SUCCESS, WARNING, ERROR, INFO }

fun ClaimOutcome.tone(): OutcomeTone = when (this) {
    is ClaimOutcome.Claimed, is ClaimOutcome.AlreadyOwned -> OutcomeTone.SUCCESS
    is ClaimOutcome.RateLimited, is ClaimOutcome.Skipped, is ClaimOutcome.NeedManual -> OutcomeTone.WARNING
    is ClaimOutcome.NeedLogin, is ClaimOutcome.CaptchaNeeded -> OutcomeTone.INFO
    is ClaimOutcome.Failed, is ClaimOutcome.PackageUnavailable, is ClaimOutcome.RegionBlocked -> OutcomeTone.ERROR
}
