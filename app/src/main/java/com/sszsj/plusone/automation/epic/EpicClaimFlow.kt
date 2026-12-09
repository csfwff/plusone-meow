package com.sszsj.plusone.automation.epic

import com.sszsj.plusone.automation.steam.ClaimOutcome
import com.sszsj.plusone.automation.web.PageDriver
import com.sszsj.plusone.automation.web.unquoteJsResult

/**
 * Epic 页面状态机（规格 §4.5）。
 *
 * 三条设计约束，都是被真机教育出来的：
 *
 * 1. **结算 UI 是运行时注入的跨域 iframe**（`${paymentWebBase}/payment/.../purchase?...`），
 *    WebView 物理上点不动。所以最多自动到"点一次并观察"，一看到 purchase 容器就交还用户。
 * 2. **判据优先 `data-testid`，文案只做兜底**。
 *    2026-12-09 实测：`[data-testid="purchase-cta-button"]` 在 `petit-planet-5f821d` 上已经没了，
 *    但「获取」按钮正常渲染 —— 只认 testid 等于线上改一次就全瞎。
 * 3. **任何未知状态一律 NEED_MANUAL**，不盲点、不猜。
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

    /** 按钮是怎么被找到的：`testid` 说明页面对得上，`text:获取` 说明走了兜底。 */
    private sealed interface CtaHit {
        data object ByTestId : CtaHit
        data class ByText(val text: String) : CtaHit

        val label: String
            get() = when (this) {
                is ByTestId -> "data-testid"
                is ByText -> "文案兜底「$text」"
            }
    }

    suspend fun claim(
        productSlug: String,
        autoEnabled: Boolean,
        onStep: (Step) -> Unit,
    ): ClaimOutcome {
        onStep(Step(State.LOADING, "打开商品页…"))
        driver.load(config.productUrl(productSlug))
        driver.settle(config.timeouts.settleMillis)

        // 1) 验证码：只看真的渲染出来的 widget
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

        // 3) 等按钮就绪：先 testid，再文案兜底
        onStep(Step(State.CHECK_PRODUCT, "等待领取按钮就绪…"))
        val hit = waitForCta()
        if (hit == null) {
            if (exists(config.selectors.captcha)) {
                onStep(Step(State.NEED_CAPTCHA, "检测到人机验证，请手动完成"))
                return ClaimOutcome.CaptchaNeeded
            }
            // 没有按钮，先判断是不是"已经领过了"：已拥有的页面只会显示灰的「已在库中」
            if (showsText(config.texts.inLibrary)) {
                onStep(Step(State.SUCCESS, "该商品已在库中"))
                return ClaimOutcome.AlreadyOwned
            }
            onStep(Step(State.NEED_MANUAL, "找不到可点击的领取按钮，页面可能已改版"))
            return ClaimOutcome.NeedManual(
                "Epic 页面结构变化：既没有 ${config.selectors.ctaButton}，也没有文案为" +
                    "${config.texts.get.joinToString("/")}的可点击元素",
            )
        }

        if (looksOwned()) {
            onStep(Step(State.SUCCESS, "该商品已在库中"))
            return ClaimOutcome.AlreadyOwned
        }

        if (!autoEnabled) {
            onStep(
                Step(
                    State.NEED_MANUAL,
                    "按钮已就绪（${hit.label}），但 Epic 自动流程是关闭的",
                ),
            )
            return ClaimOutcome.NeedManual("Epic 自动流程未启用：页面已就绪，请手动点击领取")
        }

        // 4) 点一次
        onStep(Step(State.AUTO_CLAIM, "点击领取按钮（${hit.label}）…"))
        clickCta(hit)
        driver.settle(config.timeouts.settleMillis)

        // 5) 限时 0 元会先弹窗（用户实测），按文案再点一次，最多 3 轮
        handleDialogSteps(onStep)?.let { return it }

        return observeAfterClick()
    }

    /**
     * 处理「限时 0 元」那条路的中间弹窗。
     *
     * 弹窗结构未知，所以不猜 DOM，只按文案找可点击元素；认不出就把控制权交回用户，
     * 绝不盲点一个可能是"支付方式"的按钮。
     */
    private suspend fun handleDialogSteps(onStep: (Step) -> Unit): ClaimOutcome? {
        repeat(3) {
            driver.settle(600)
            if (!exists(config.selectors.dialog)) return null
            val text = findByText(config.texts.confirm)
            if (text.isBlank()) {
                onStep(Step(State.NEED_MANUAL, "弹窗出现，但找不到确认按钮"))
                return ClaimOutcome.NeedManual(
                    "订单弹窗出现了，但里面没有「${config.texts.confirm.joinToString("/")}」这样的按钮，" +
                        "请手动完成这一步",
                )
            }
            onStep(Step(State.AUTO_CLAIM, "弹窗出现，点击「$text」…"))
            clickByText(listOf(text))
        }
        return null
    }

    private suspend fun observeAfterClick(): ClaimOutcome {
        val deadline = System.currentTimeMillis() + config.timeouts.stepMillis
        while (System.currentTimeMillis() < deadline) {
            if (exists(config.selectors.captcha)) return ClaimOutcome.CaptchaNeeded
            if (showsText(config.texts.success) || looksOwned()) return ClaimOutcome.Claimed
            if (exists(config.selectors.purchaseContainer)) {
                // 跨域结算：必须停下，任何"继续点"都是盲点
                return ClaimOutcome.NeedManual("已进入跨域结算页，WebView 无法操作，请在页面上手动完成")
            }
            if (exists(config.selectors.checkoutButton) && !isDisabled(config.selectors.checkoutButton)) {
                click(config.selectors.checkoutButton)
                driver.settle(config.timeouts.settleMillis)
                if (exists(config.selectors.confirmButton)) {
                    click(config.selectors.confirmButton)
                    driver.settle(config.timeouts.settleMillis)
                    if (showsText(config.texts.success) || looksOwned()) return ClaimOutcome.Claimed
                }
                return ClaimOutcome.NeedManual("结算流程未按预期完成，请手动确认订单")
            }
            driver.settle(500)
        }
        return ClaimOutcome.NeedManual("点击后没有出现可判定的结果，请手动确认是否已领取")
    }

    // —— JS 判据 ——

    private suspend fun exists(selector: String): Boolean {
        val script = """
            (function(){try{return document.querySelector(${quote(selector)})!==null;}catch(e){return false;}})()
        """.trimIndent()
        return evalBool(script)
    }

    private suspend fun isDisabled(selector: String): Boolean {
        val script = """
            (function(){try{var el=document.querySelector(${quote(selector)});if(!el)return true;
            return Boolean(el.disabled)||el.getAttribute('aria-disabled')==='true';}catch(e){return true;}})()
        """.trimIndent()
        return evalBool(script)
    }

    /** 按文案找可点击元素，返回命中的文案；找不到返回空串。 */
    private suspend fun findByText(words: List<String>): String {
        val script = """
            (function(words){
              try{
                var nodes=[].slice.call(document.querySelectorAll('button,[role="button"],a'));
                for(var i=0;i<nodes.length;i++){
                  var el=nodes[i];
                  if(el.disabled||el.getAttribute('aria-disabled')==='true') continue;
                  var t=(el.innerText||el.textContent||'').replace(/\s+/g,'').trim();
                  if(!t) continue;
                  for(var j=0;j<words.length;j++){ if(t===words[j]) return words[j]; }
                }
                return '';
              }catch(e){ return ''; }
            })(${wordsJson(words)})
        """.trimIndent()
        return unquoteJsResult(driver.eval(script))
    }

    /** 等按钮就绪：testid 优先，文案兜底。 */
    private suspend fun waitForCta(): CtaHit? {
        val deadline = System.currentTimeMillis() + config.timeouts.stepMillis
        while (System.currentTimeMillis() < deadline) {
            if (exists(config.selectors.ctaButton) && !isDisabled(config.selectors.ctaButton)) {
                return CtaHit.ByTestId
            }
            val text = findByText(config.texts.get)
            if (text.isNotBlank()) return CtaHit.ByText(text)
            driver.settle(250)
        }
        return null
    }

    private suspend fun clickCta(hit: CtaHit) {
        when (hit) {
            is CtaHit.ByTestId -> click(config.selectors.ctaButton)
            is CtaHit.ByText -> clickByText(listOf(hit.text))
        }
    }

    /** 按文案点第一个匹配的可点击元素（CTA 兜底和弹窗确认都走这里）。 */
    private suspend fun clickByText(words: List<String>) {
        val script = """
            (function(words){
              try{
                var nodes=[].slice.call(document.querySelectorAll('button,[role="button"],a'));
                for(var i=0;i<nodes.length;i++){
                  var el=nodes[i];
                  if(el.disabled||el.getAttribute('aria-disabled')==='true') continue;
                  var t=(el.innerText||el.textContent||'').replace(/\s+/g,'').trim();
                  for(var j=0;j<words.length;j++){
                    if(t===words[j]){
                      var r=el.getBoundingClientRect();
                      var opts={bubbles:true,cancelable:true,clientX:r.left+r.width/2,clientY:r.top+r.height/2};
                      ['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(tp){
                        var ev = tp.indexOf('pointer')===0 && typeof PointerEvent!=='undefined'
                          ? new PointerEvent(tp,opts) : new MouseEvent(tp,opts);
                        el.dispatchEvent(ev);
                      });
                      return 'clicked';
                    }
                  }
                }
                return 'missing';
              }catch(e){ return 'error'; }
            })(${wordsJson(words)})
        """.trimIndent()
        driver.eval(script)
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

    private suspend fun showsText(words: List<String>): Boolean {
        val script = """
            (function(words){
              try{
                var t=(document.body&&document.body.innerText)||'';
                for(var i=0;i<words.length;i++){ if(t.indexOf(words[i])>=0) return true; }
                return false;
              }catch(e){ return false; }
            })(${wordsJson(words)})
        """.trimIndent()
        return evalBool(script)
    }

    /**
     * 是否已拥有。
     *
     * 只认文案：「已在库中」是购买区最终态，靠得住；
     * `ownedIndicator` 那种 testid 已经被线上改掉了（实测 2026-12-09），不能当主要判据。
     */
    private suspend fun looksOwned(): Boolean = showsText(config.texts.inLibrary)

    private suspend fun evalBool(script: String): Boolean =
        unquoteJsResult(driver.eval(script)).equals("true", ignoreCase = true)

    private fun quote(value: String): String = kotlinx.serialization.json.JsonPrimitive(value).toString()

    private fun wordsJson(words: List<String>): String =
        words.joinToString(prefix = "[", postfix = "]") { quote(it) }
}
