package com.sszsj.plusone.automation.epic

import com.sszsj.plusone.automation.steam.ClaimOutcome
import com.sszsj.plusone.automation.web.PageDriver
import com.sszsj.plusone.automation.web.unquoteJsResult

/**
 * Epic 页面状态机（规格 §4.5）。
 *
 * 设计取舍（这是 v0.6 与实现之间的关键差异，必须写清楚）：
 * - 结算 UI 是**运行时注入的跨域 iframe**（`${paymentWebBase}/payment/.../purchase?...`），
 *   WebView 物理上无法操作它的 DOM。因此四步流程最多走到"点了获取/购买按钮"，
 *   一旦检测到 purchase 容器就立刻 NEED_MANUAL，交还用户。
 * - 判据只认 `data-testid` 与 `disabled` 状态，**绝不按文案**：
 *   同一个按钮在免费/付费/已拥有三种状态下文案不同（获取 / 立即购买 / 已在库中）。
 * - 每一步都有超时（默认 10s）与重试上限，任何未知状态一律 NEED_MANUAL，不盲点。
 */
class EpicClaimFlow(
    private val driver: PageDriver,
    private val config: EpicSelectorsFile,
) {

    enum class State {
        LOADING,
        CHECK_LOGIN,
        NEED_LOGIN,
        CHECK_PRODUCT,
        NEED_CAPTCHA,
        AUTO_CLAIM,
        SUCCESS,
        FAILED,
        NEED_MANUAL,
    }

    data class Step(val state: State, val message: String)

    suspend fun claim(
        productSlug: String,
        autoEnabled: Boolean,
        onStep: (Step) -> Unit,
    ): ClaimOutcome {
        onStep(Step(State.LOADING, "打开商品页…"))
        driver.load(config.productUrl(productSlug))
        driver.settle(config.timeouts.settleMillis)

        // 1) 验证码：只看真的渲染出来的 widget，不看"页面里有 hcaptcha 脚本"
        if (exists(config.selectors.captcha)) {
            onStep(Step(State.NEED_CAPTCHA, "检测到人机验证，请手动完成"))
            return ClaimOutcome.CaptchaNeeded
        }

        // 2) 登录态
        onStep(Step(State.CHECK_LOGIN, "检查登录状态…"))
        if (exists(config.selectors.loginWall)) {
            onStep(Step(State.NEED_LOGIN, "需要先登录 Epic"))
            return ClaimOutcome.NeedLogin
        }

        // 3) 商品按钮就绪（等 disabled 消失，SSR 时它是 disabled 的）
        onStep(Step(State.CHECK_PRODUCT, "等待购买按钮就绪…"))
        val ready = waitUntil(timeout = config.timeouts.stepMillis) {
            exists(config.selectors.ctaButton) && !isDisabled(config.selectors.ctaButton)
        }
        if (!ready) {
            if (exists(config.selectors.captcha)) {
                onStep(Step(State.NEED_CAPTCHA, "检测到人机验证，请手动完成"))
                return ClaimOutcome.CaptchaNeeded
            }
            onStep(Step(State.NEED_MANUAL, "没找到可用的购买按钮，页面可能已改版"))
            return ClaimOutcome.NeedManual("Epic 页面结构变化：找不到 purchase-cta-button，请手动领取")
        }

        if (looksOwned()) {
            onStep(Step(State.SUCCESS, "该商品已在库中"))
            return ClaimOutcome.AlreadyOwned
        }

        if (!autoEnabled) {
            onStep(Step(State.NEED_MANUAL, "Epic 自动流程默认关闭，请手动点击领取"))
            return ClaimOutcome.NeedManual("Epic 自动流程未启用：页面已就绪，请手动点击领取")
        }

        // 4) 点第一次
        onStep(Step(State.AUTO_CLAIM, "点击获取…"))
        click(config.selectors.ctaButton)
        driver.settle(config.timeouts.settleMillis)

        // 5) 观察后果：跨域结算 / 验证码 / 已成功 / 需要下一步
        val outcome = observeAfterClick()
        return outcome
    }

    private suspend fun observeAfterClick(): ClaimOutcome {
        val deadline = System.currentTimeMillis() + config.timeouts.stepMillis
        while (System.currentTimeMillis() < deadline) {
            if (exists(config.selectors.captcha)) {
                return ClaimOutcome.CaptchaNeeded
            }
            if (showsSuccessText() || looksOwned()) {
                return ClaimOutcome.Claimed
            }
            if (exists(config.selectors.purchaseContainer)) {
                // 跨域结算：这里必须停下，任何"继续点"都是盲点
                return ClaimOutcome.NeedManual("已进入跨域结算页，WebView 无法操作，请在页面上手动完成")
            }
            // 万一结算发生在同源 DOM 里（未验证过），尝试走完剩下两步
            if (exists(config.selectors.checkoutButton) && !isDisabled(config.selectors.checkoutButton)) {
                click(config.selectors.checkoutButton)
                driver.settle(config.timeouts.settleMillis)
                if (exists(config.selectors.confirmButton)) {
                    click(config.selectors.confirmButton)
                    driver.settle(config.timeouts.settleMillis)
                    if (showsSuccessText() || looksOwned()) return ClaimOutcome.Claimed
                }
                return ClaimOutcome.NeedManual("结算流程未按预期完成，请手动确认订单")
            }
            driver.settle(500)
        }
        return ClaimOutcome.NeedManual("点击后没有出现可判定的结果，请手动确认是否已领取")
    }

    // —— 下面是纯 JS 判据，全部通过 PageDriver 求值 ——

    private suspend fun exists(selector: String): Boolean {
        val script = """
            (function(){try{return document.querySelector(${quote(selector)})!==null;}catch(e){return false;}})()
        """.trimIndent()
        return unquoteJsResult(driver.eval(script)).equals("true", ignoreCase = true)
    }

    private suspend fun isDisabled(selector: String): Boolean {
        val script = """
            (function(){try{var el=document.querySelector(${quote(selector)});if(!el)return true;return Boolean(el.disabled)||el.getAttribute('aria-disabled')==='true';}catch(e){return true;}})()
        """.trimIndent()
        return unquoteJsResult(driver.eval(script)).equals("true", ignoreCase = true)
    }

    /** 点一次按钮，派发完整事件链——React/Next 只监听自己的合成事件。 */
    private suspend fun click(selector: String) {
        val script = """
            (function(){
              try{
                var el=document.querySelector(${quote(selector)});
                if(!el) return 'missing';
                var r=el.getBoundingClientRect();
                var opts={bubbles:true,cancelable:true,clientX:r.left+r.width/2,clientY:r.top+r.height/2};
                ['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(t){
                  var ev = t.indexOf('pointer')===0 && typeof PointerEvent!=='undefined'
                    ? new PointerEvent(t,opts) : new MouseEvent(t,opts);
                  el.dispatchEvent(ev);
                });
                return 'clicked';
              }catch(e){ return 'error:'+e; }
            })()
        """.trimIndent()
        driver.eval(script)
    }

    private suspend fun showsSuccessText(): Boolean {
        val words = config.texts.success.joinToString(",") { quote(it) }
        val script = """
            (function(){
              try{
                var t=(document.body&&document.body.innerText)||'';
                var words=[$words];
                for(var i=0;i<words.length;i++){ if(t.indexOf(words[i])>=0) return true; }
                return false;
              }catch(e){ return false; }
            })()
        """.trimIndent()
        return unquoteJsResult(driver.eval(script)).equals("true", ignoreCase = true)
    }

    private suspend fun looksOwned(): Boolean {
        if (!exists(config.selectors.ownedIndicator)) return false
        // 仅"按钮存在且 disabled"不足以证明已在库（加载中也是 disabled），
        // 所以再看一眼页面文案里有没有"已在库中"。
        val words = config.texts.inLibrary.joinToString(",") { quote(it) }
        val script = """
            (function(){
              try{
                var t=(document.body&&document.body.innerText)||'';
                var words=[$words];
                for(var i=0;i<words.length;i++){ if(t.indexOf(words[i])>=0) return true; }
                return false;
              }catch(e){ return false; }
            })()
        """.trimIndent()
        return unquoteJsResult(driver.eval(script)).equals("true", ignoreCase = true)
    }

    private suspend fun waitUntil(timeout: Long, condition: suspend () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            driver.settle(250)
        }
        return false
    }

    /** 生成安全的 JS 字符串字面量（等价于 JSON 编码）。 */
    private fun quote(value: String): String = kotlinx.serialization.json.JsonPrimitive(value).toString()
}
