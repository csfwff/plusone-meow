package com.sszsj.plusone.automation.web

import com.sszsj.plusone.automation.steam.ClaimOutcome

/**
 * 通用网页领取流程（GOG / IndieGala / itch.io 这类"只有网页"的平台）。
 *
 * 与 Epic 那套的区别：这边**完全没有 testid 依赖**，全靠 [ClaimProfile] 里的文案匹配，
 * 因为这三家的 DOM 我们没有可信样本，硬猜选择器等于写死保质期。
 *
 * 安全边界与 Steam/Epic 一致：
 * - 只在用户显式点「开始领取」后执行；
 * - 任何认不出的状态 → NEED_MANUAL，不盲点；
 * - 出现密码框 → NEED_LOGIN；出现验证码 widget → NEED_CAPTCHA。
 */
class WebClaimFlow(
    private val driver: PageDriver,
    private val profile: ClaimProfile,
    private val stepTimeoutMillis: Long = 10_000,
    private val settleMillis: Long = 800,
) {

    suspend fun claim(
        url: String,
        autoEnabled: Boolean,
        onStep: (String) -> Unit,
    ): ClaimOutcome {
        onStep("打开页面…")
        driver.load(url)
        driver.settle(settleMillis)

        if (captchaVisible()) {
            onStep("检测到人机验证，请手动完成")
            return ClaimOutcome.CaptchaNeeded
        }

        onStep("检查登录状态…")
        if (hasPasswordField()) {
            onStep("需要先登录 ${profile.label}")
            return ClaimOutcome.NeedLogin
        }

        onStep("等待领取按钮…")
        val cta = waitForCta()
        if (cta == null) {
            if (showsText(profile.ownedTexts)) return ClaimOutcome.AlreadyOwned
            if (captchaVisible()) return ClaimOutcome.CaptchaNeeded
            return ClaimOutcome.NeedManual(
                "找不到「${profile.ctaTexts.joinToString("/")}」按钮，页面可能改版或需要先登录",
            )
        }

        if (showsText(profile.ownedTexts)) {
            onStep("该内容已在库中")
            return ClaimOutcome.AlreadyOwned
        }

        if (!autoEnabled) {
            onStep("按钮已就绪（「$cta」），但自动领取是关闭的")
            return ClaimOutcome.NeedManual("页面已就绪，请手动点击「$cta」")
        }

        onStep("点击「$cta」…")
        clickByText(profile.ctaTexts)
        driver.settle(settleMillis)

        handleDialogSteps(onStep)?.let { return it }

        return observe(onStep)
    }

    /**
     * 点击主按钮之后的"第二跳"。
     *
     * 不要求页面上有 modal：itch 点 Download 后跳到的是**整页**的支持/结算页，
     * 要点的 "No thanks, just take me to the downloads" 是个普通链接；
     * Epic 那种才是弹窗。所以这里只按文案找、找到就点，最多 3 轮。
     */
    private suspend fun handleDialogSteps(onStep: (String) -> Unit): ClaimOutcome? {
        repeat(3) {
            driver.settle(600)
            val confirm = findByText(profile.confirmTexts)
            if (confirm.isBlank()) return null
            onStep("点击「$confirm」…")
            clickByText(listOf(confirm))
        }
        return null
    }

    private suspend fun observe(onStep: (String) -> Unit): ClaimOutcome {
        var waited = 0L
        while (waited < stepTimeoutMillis) {
            if (captchaVisible()) {
                onStep("检测到人机验证，请手动完成")
                return ClaimOutcome.CaptchaNeeded
            }
            if (hasPasswordField()) {
                onStep("需要先登录 ${profile.label}")
                return ClaimOutcome.NeedLogin
            }
            if (showsText(profile.successTexts) || showsText(profile.ownedTexts)) {
                onStep("已完成")
                return ClaimOutcome.Claimed
            }
            driver.settle(500)
            waited += 500
        }
        onStep("点击后没有出现可判定的结果")
        return ClaimOutcome.NeedManual("点击后没有出现可判定的结果，请手动确认是否已领取")
    }

    // —— JS 判据 ——

    private suspend fun waitForCta(): String? {
        var waited = 0L
        while (waited < stepTimeoutMillis) {
            val hit = findByText(profile.ctaTexts)
            if (hit.isNotBlank()) return hit
            driver.settle(300)
            waited += 300
        }
        return null
    }

    private suspend fun captchaVisible(): Boolean =
        unquoteJsResult(driver.eval(VisibilityProbe.visibleScript(profile.captchaSelector)))
            .equals("true", ignoreCase = true)

    private suspend fun exists(selector: String): Boolean {
        val script = """
            (function(){try{return document.querySelector(${quote(selector)})!==null;}catch(e){return false;}})()
        """.trimIndent()
        return unquoteJsResult(driver.eval(script)).equals("true", ignoreCase = true)
    }

    private suspend fun hasPasswordField(): Boolean {
        val script = """
            (function(){try{return document.querySelector('input[type="password"]')!==null;}catch(e){return false;}})()
        """.trimIndent()
        return unquoteJsResult(driver.eval(script)).equals("true", ignoreCase = true)
    }

    /** 按文案找可点击元素，返回命中的文案。 */
    private suspend fun findByText(words: List<String>): String {
        if (words.isEmpty()) return ""
        val script = """
            (function(words){
              try{
                var nodes=[].slice.call(document.querySelectorAll('button,[role="button"],a,input[type="submit"],input[type="button"]'));
                for(var i=0;i<nodes.length;i++){
                  var el=nodes[i];
                  if(el.disabled||el.getAttribute('aria-disabled')==='true') continue;
                  var raw=(el.innerText||el.textContent||el.value||'');
                  var t=raw.replace(/\s+/g,'').trim();
                  if(!t) continue;
                  for(var j=0;j<words.length;j++){
                    if(t.toLowerCase()===words[j].replace(/\s+/g,'').toLowerCase()) return words[j];
                  }
                }
                return '';
              }catch(e){ return ''; }
            })(${wordsJson(words)})
        """.trimIndent()
        return unquoteJsResult(driver.eval(script))
    }

    private suspend fun clickByText(words: List<String>) {
        if (words.isEmpty()) return
        val script = """
            (function(words){
              try{
                var nodes=[].slice.call(document.querySelectorAll('button,[role="button"],a,input[type="submit"],input[type="button"]'));
                for(var i=0;i<nodes.length;i++){
                  var el=nodes[i];
                  if(el.disabled||el.getAttribute('aria-disabled')==='true') continue;
                  var raw=(el.innerText||el.textContent||el.value||'');
                  var t=raw.replace(/\s+/g,'').trim();
                  if(!t) continue;
                  for(var j=0;j<words.length;j++){
                    if(t.toLowerCase()===words[j].replace(/\s+/g,'').toLowerCase()){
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

    private suspend fun showsText(words: List<String>): Boolean {
        if (words.isEmpty()) return false
        val script = """
            (function(words){
              try{
                var t=(document.body&&document.body.innerText)||'';
                for(var i=0;i<words.length;i++){ if(t.indexOf(words[i])>=0) return true; }
                return false;
              }catch(e){ return false; }
            })(${wordsJson(words)})
        """.trimIndent()
        return unquoteJsResult(driver.eval(script)).equals("true", ignoreCase = true)
    }

    private fun quote(value: String): String = kotlinx.serialization.json.JsonPrimitive(value).toString()

    private fun wordsJson(words: List<String>): String =
        words.joinToString(prefix = "[", postfix = "]") { quote(it) }
}
