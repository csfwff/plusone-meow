package com.sszsj.plusone.automation.epic

import com.sszsj.plusone.automation.steam.ClaimOutcome
import com.sszsj.plusone.automation.web.PageDriver
import com.sszsj.plusone.automation.web.samePageUrl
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

    private val postClickTimeoutMs = 15_000L
    private val maxPostClicks = 4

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
        pageUrl: String = "",
        onStep: (Step) -> Unit,
    ): ClaimOutcome {
        // slug 解析不到时（GamerPower 的跳转链接）直接用页面 URL：跳转后同样是 Epic 商品页
        val target = if (pageUrl.isNotBlank()) pageUrl else config.productUrl(productSlug)
        // 已在目标页上就不重新加载——桌面版页面走代理要 25 秒+，重试时重载纯属浪费
        val current = driver.currentUrl()
        if (current.isBlank() || !samePageUrl(current, target)) {
            onStep(Step(State.LOADING, "打开商品页…"))
            driver.load(target)
        } else {
            onStep(Step(State.LOADING, "页面已打开，直接开始…"))
        }
        driver.settle(config.timeouts.settleMillis)

        // 1) 验证码：只看真的渲染出来的 widget
        if (captchaVisible()) {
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
            if (captchaVisible()) {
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

        // 5) 中间步骤：EULA 勾选 / 年龄门 / 重复购买确认 / 结算浮层的「添加到库」
        //    序列依据 vogler/free-games-claimer 与 Free-Games-Claimer-Remaster 的实测
        handlePostClickSteps(onStep)?.let { return it }

        return observeAfterClick(onStep, if (pageUrl.isNotBlank()) pageUrl else config.productUrl(productSlug))
    }

    /**
     * 点完「获取」之后的中间步骤。
     *
     * 参考实现的顺序（vogler）：Continue（年龄门）→ Yes, buy now（含已拥有内容）
     * → `input#agree` 勾选 + Accept（EULA，**首次领取必现**）→ 结算浮层里的 Add to library。
     *
     * 首次领取时如果没勾 EULA，后面所有按钮都是 disabled，表现就是"点了没反应"——
     * 这正是我们之前那次失败最可能的原因。
     */
    private suspend fun handlePostClickSteps(onStep: (Step) -> Unit): ClaimOutcome? {
        var waited = 0L
        var clicks = 0
        while (waited < postClickTimeoutMs) {
            if (captchaVisible()) {
                onStep(Step(State.NEED_CAPTCHA, "检测到人机验证，请手动完成"))
                return ClaimOutcome.CaptchaNeeded
            }

            // EULA：出现协议正文或勾选框时，先勾上再点接受
            if (eulaPresent()) {
                onStep(Step(State.AUTO_CLAIM, "勾选最终用户许可协议…"))
                checkEula()
                driver.settle(400)
                val accept = findInFramesByText(config.texts.acceptTexts)
                if (accept.isNotBlank()) {
                    onStep(Step(State.AUTO_CLAIM, "点击「$accept」…"))
                    clickInFramesByText(listOf(accept))
                    driver.settle(config.timeouts.settleMillis)
                }
                waited = 0
                continue
            }

            // 结算页是**同源** iframe（src="/checkout?purchaseToken=…"），可以直接进去点。
            // 只有外部支付域名（payment-*.epicgames.com）才是真的点不到。
            if (crossOriginCheckoutVisible()) {
                onStep(Step(State.NEED_MANUAL, "已到跨域结算页，最后一步需要你确认"))
                return ClaimOutcome.NeedManual(
                    "已进入 Epic 的跨域结算页，App 点不到里面的确认按钮，请手动完成最后一步。",
                )
            }

            val next = findInFramesByText(config.texts.afterGet)
            if (next.isNotBlank() && clicks < maxPostClicks) {
                onStep(Step(State.AUTO_CLAIM, "点击「$next」…"))
                clickInFramesByText(listOf(next))
                clicks++
                waited = 0
                driver.settle(config.timeouts.settleMillis)
                continue
            }

            // 成功标志已经出现就不用继续点了，交给 observe 收尾
            if (showsText(config.texts.success) || showsText(config.texts.inLibrary)) return null

            driver.settle(500)
            waited += 500
        }
        return null
    }

    /** 页面上是否出现了 EULA（协议正文或那只勾选框）。 */
    /**
     * 在**同源 iframe** 里按文案找按钮。
     *
     * Epic 的结账页是 `<iframe src="/checkout?purchaseToken=…">` —— 同源，`contentDocument` 可读，
     * 所以在里面点击是可行的。跨域 iframe 会抛异常，被 try/catch 跳过（那才是真点不到）。
     */
    private suspend fun findInFramesByText(words: List<String>): String {
        if (words.isEmpty()) return ""
        val script = """
            (function(words){
              try{
                var docs=[document];
                var frames=document.querySelectorAll('iframe');
                for(var f=0;f<frames.length;f++){
                  try{ var d=frames[f].contentDocument; if(d) docs.push(d); }catch(e){}
                }
                for(var k=0;k<docs.length;k++){
                  var nodes=[].slice.call(docs[k].querySelectorAll('button,[role="button"],a,input[type="submit"]'));
                  for(var i=0;i<nodes.length;i++){
                    var el=nodes[i];
                    if(el.disabled||el.getAttribute('aria-disabled')==='true') continue;
                    var t=(el.innerText||el.textContent||el.value||'').replace(/\s+/g,'').trim().toLowerCase();
                    if(!t) continue;
                    for(var j=0;j<words.length;j++){
                      if(t===words[j].replace(/\s+/g,'').toLowerCase()) return words[j];
                    }
                  }
                }
                return '';
              }catch(e){ return ''; }
            })(${wordsJson(words)})
        """.trimIndent()
        return unquoteJsResult(driver.eval(script))
    }

    /** 同上，但在同源 iframe 里真的点下去。 */
    private suspend fun clickInFramesByText(words: List<String>) {
        if (words.isEmpty()) return
        val script = """
            (function(words){
              try{
                var docs=[document];
                var frames=document.querySelectorAll('iframe');
                for(var f=0;f<frames.length;f++){
                  try{ var d=frames[f].contentDocument; if(d) docs.push(d); }catch(e){}
                }
                for(var k=0;k<docs.length;k++){
                  var nodes=[].slice.call(docs[k].querySelectorAll('button,[role="button"],a,input[type="submit"]'));
                  for(var i=0;i<nodes.length;i++){
                    var el=nodes[i];
                    if(el.disabled||el.getAttribute('aria-disabled')==='true') continue;
                    var t=(el.innerText||el.textContent||el.value||'').replace(/\s+/g,'').trim().toLowerCase();
                    if(!t) continue;
                    for(var j=0;j<words.length;j++){
                      if(t===words[j].replace(/\s+/g,'').toLowerCase()){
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
                }
                return 'missing';
              }catch(e){ return 'error'; }
            })(${wordsJson(words)})
        """.trimIndent()
        driver.eval(script)
    }

    /** 页面上是否存在**跨域**的结算 iframe（外部支付域名）。同源的 /checkout 不算。 */
    private suspend fun crossOriginCheckoutVisible(): Boolean {
        val script = """
            (function(){
              try{
                var frames=document.querySelectorAll('iframe');
                for(var i=0;i<frames.length;i++){
                  var f=frames[i];
                  var src=f.getAttribute('src')||'';
                  if(!/payment|purchase|checkout/i.test(src)) continue;
                  // 外部支付域名才算跨域
                  if(!/^https?:\/\//i.test(src)) continue;
                  if(/^https?:\/\/([a-z0-9-]+\.)*epicgames\.com/i.test(src)) continue;
                  var r=f.getBoundingClientRect();
                  if(r.width>50 && r.height>50) return true;
                }
                return false;
              }catch(e){ return false; }
            })()
        """.trimIndent()
        return evalBool(script)
    }

    private suspend fun eulaPresent(): Boolean {
        if (visible(config.selectors.eulaCheckbox)) return true
        return showsText(config.texts.eulaHints)
    }

    /** 勾上 EULA。勾完返回是否已勾选。 */
    private suspend fun checkEula(): Boolean {
        val script = """
            (function(sel){
              try{
                var cb=document.querySelector(sel);
                if(!cb) return false;
                if(!cb.checked){
                  cb.click();
                  if(!cb.checked){ cb.checked=true; cb.dispatchEvent(new Event('change',{bubbles:true})); }
                }
                return !!cb.checked;
              }catch(e){ return false; }
            })(${quote(config.selectors.eulaCheckbox)})
        """.trimIndent()
        return evalBool(script)
    }


    private suspend fun observeAfterClick(onStep: (Step) -> Unit, url: String): ClaimOutcome {
        val deadline = System.currentTimeMillis() + config.timeouts.stepMillis
        while (System.currentTimeMillis() < deadline) {
            if (captchaVisible()) return ClaimOutcome.CaptchaNeeded
            if (showsText(config.texts.success) || looksOwned()) return ClaimOutcome.Claimed
            if (crossOriginCheckoutVisible()) {
                // 跨域结算：必须停下，任何"继续点"都是盲点
                return ClaimOutcome.NeedManual("已进入跨域结算页，WebView 无法操作，请在页面上手动完成")
            }
            if (visible(config.selectors.checkoutButton) && !isDisabled(config.selectors.checkoutButton)) {
                click(config.selectors.checkoutButton)
                driver.settle(config.timeouts.settleMillis)
                if (visible(config.selectors.confirmButton)) {
                    click(config.selectors.confirmButton)
                    driver.settle(config.timeouts.settleMillis)
                    if (showsText(config.texts.success) || looksOwned()) return ClaimOutcome.Claimed
                }
                return ClaimOutcome.NeedManual("结算流程未按预期完成，请手动确认订单")
            }
            driver.settle(500)
        }

        // 观察窗口过了还没认出来：很可能是"其实已经领到了，只是页面没刷新到可判定的状态"。
        // 真机踩过：两次 0 元领取实际成功（邮箱两封收据），我们却报"没有可判定的结果"。
        // 所以最后再重新加载一次页面，以服务端状态为准——这也是参考项目的做法（claim 只以商店页/库为准）。
        onStep(Step(State.AUTO_CLAIM, "没看到结果，重新加载页面确认…"))
        driver.load(url)
        driver.settle(config.timeouts.settleMillis)
        // 复查窗口必须比常规步骤宽裕：桌面版页面（走代理）完整渲染要 25 秒以上，
        // 12 秒根本来不及看到「已在库中」——MV3 实测就是在这里漏判的（入库成功却报失败）。
        val verifyDeadline = System.currentTimeMillis() + 35_000L
        while (System.currentTimeMillis() < verifyDeadline) {
            if (captchaVisible()) return ClaimOutcome.CaptchaNeeded
            if (showsText(config.texts.success) || looksOwned()) return ClaimOutcome.Claimed
            driver.settle(500)
        }
        return ClaimOutcome.NeedManual("点击后没有出现可判定的结果，请手动确认是否已领取")
    }

    // —— JS 判据 ——

    /** 验证码必须"真的可见"才算——Epic 全局加载 hCaptcha 脚本，光看存在会误判。 */
    private suspend fun captchaVisible(): Boolean = visible(config.selectors.captcha)

    /** 元素必须真的显示在屏幕上才算数（隐藏容器遍地都是）。 */
    private suspend fun visible(selector: String): Boolean =
        evalBool(com.sszsj.plusone.automation.web.VisibilityProbe.visibleScript(selector))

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
