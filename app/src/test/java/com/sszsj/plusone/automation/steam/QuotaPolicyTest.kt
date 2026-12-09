package com.sszsj.plusone.automation.steam

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaPolicyTest {

    private val policy = QuotaPolicy(
        QuotaConfig(
            maxPerWindow = 3,
            windowMinutes = 90,
            minIntervalMillis = 5_000,
            jitterMillis = 0,
            cooldownMinutes = 91,
        ),
    )

    private val now = 1_700_000_000_000L

    @Test
    fun `窗口内用满配额要拒绝，并给出最早可继续的时间`() {
        val history = listOf(now - 1_000, now - 2_000, now - 3_000)
        val decision = policy.evaluate(history, pausedUntil = 0, now = now)

        assertFalse(decision.allowed)
        assertTrue(decision.retryAfterMillis > 0)
        assertTrue(decision.reason.contains("配额"))
    }

    @Test
    fun `包间隔不足 5 秒要拒绝`() {
        val decision = policy.evaluate(listOf(now - 1_000), pausedUntil = 0, now = now)
        assertFalse(decision.allowed)
        assertTrue(decision.retryAfterMillis in 1..5_000)
    }

    @Test
    fun `冷却期内一律拒绝`() {
        val decision = policy.evaluate(emptyList(), pausedUntil = now + 60_000, now = now)
        assertFalse(decision.allowed)
        assertTrue(decision.retryAfterMillis >= 60_000)
    }

    @Test
    fun `窗口滑过后恢复`() {
        val stale = now - 91L * 60 * 1000
        val decision = policy.evaluate(listOf(stale, stale - 1), pausedUntil = 0, now = now)
        assertTrue(decision.allowed)
    }

    @Test
    fun `窗口边界：刚好 90 分钟前的记录不再计入`() {
        val history = listOf(now - 90L * 60 * 1000)
        val decision = policy.evaluate(history, pausedUntil = 0, now = now)
        assertTrue(decision.allowed)
    }

    @Test
    fun `抖动后的包间隔不低于 5 秒下限的一半`() {
        val jittered = QuotaPolicy(QuotaConfig(minIntervalMillis = 5_000, jitterMillis = 1_000)).jitterDelay()
        assertTrue(jittered in 4_000..6_000)
    }
}
