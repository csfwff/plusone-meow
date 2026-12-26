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
        // 已经在目标页上就不重新加载——重载一次要十几秒（走代理的重站点），
        // 而且第二次点「开始领取」多半就是为了重试上一步，页面状态还热着。
        val current = driver.currentUrl()
        if (current.isBlank() || !samePage(current, url)) {
            onStep("打开页面…")
            driver.load(url)
        } else {
            onStep("页面已打开，直接开始…")
        }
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
            // 按钮没了（已领取）时，页面往往留着成功文案（GOG 实测：
            // "Success! Memoria was added to your library."），两个表都查才不误报。
            if (showsText(profile.ownedTexts) || showsText(profile.successTexts)) {
                return ClaimOutcome.AlreadyOwned
            }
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

    private val chainTimeoutMillis = 15_000L
    private val observeTimeoutMillis = 25_000L
    private val maxChainClicks = 4

    /**
     * 两个地址是否指向同一页面。规范化后再比：
     * 去尾部斜杠、忽略协议差异——`https://www.gog.com/` 和 `https://www.gog.com`
     * 是同一个页面。路径不同就算不同页（宁可贵一次加载，也别在错误页面上跑流程）。
     */
    private fun samePage(a: String, b: String): Boolean {
        fun norm(u: String): String {
            var value = u.trim().lowercase()
            value = value.removePrefix("https://").removePrefix("http://")
            while (value.endsWith("/")) value = value.dropLast(1)
            return value
        }
        return norm(a) == norm(b)
    }

    /**
     * 主按钮之后的**链式**步骤。
     *
     * itch 实测（2026-12-10）是三步，每步都会整页跳转，中间必须等：
     * 1. 游戏页「Download or claim」
     * 2. 支持页「No thanks, just take me to the downloads」
     * 3. 下载页「Claim game」← 真正的入账动作
     *
     * 所以按**时间轮询**，不要求有 modal、也不固定点几次；成功后立刻停手。
     */
    private suspend fun handleDialogSteps(onStep: (String) -> Unit): ClaimOutcome? {
        val deadline = System.currentTimeMillis() + chainTimeoutMillis
        var clicks = 0
        while (System.currentTimeMillis() < deadline) {
            if (captchaVisible()) {
                onStep("检测到人机验证，请手动完成")
                return ClaimOutcome.CaptchaNeeded
            }
            if (showsText(profile.successTexts) || showsText(profile.ownedTexts)) return null

            val confirm = findByText(profile.confirmTexts)
            if (confirm.isNotBlank() && clicks < maxChainClicks) {
                onStep("点击「$confirm」…")
                clickByText(listOf(confirm))
                clicks++
                driver.settle(800)
                continue
            }
            driver.settle(400)
        }
        return null
    }

    private suspend fun observe(onStep: (String) -> Unit): ClaimOutcome {
        var waited = 0L
        while (waited < observeTimeoutMillis) {
            if (captchaVisible()) {
                onStep("检测到人机验证，请手动完成")
                return ClaimOutcome.CaptchaNeeded
            }
            if (hasPasswordField()) {
                onStep("需要先登录 ${profile.label}")
                return ClaimOutcome.NeedLogin
            }
            // itch 的"入库"最终落在下载页（/download/…）：已经拥有或只能下载的条目都住在那儿，
            // 不认这一条就会把成功报成"没有可判定的结果"（真机踩过）。
            if (onDownloadPage()) {
                onStep("已到下载页，领取完成")
                return ClaimOutcome.Claimed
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
        while (waited < observeTimeoutMillis) {
            val hit = findByText(profile.ctaTexts)
            if (hit.isNotBlank()) return hit
            driver.settle(300)
            waited += 300
        }
        return null
    }

    /** 当前是否在 itch 的下载页（`/download/…`）。 */
    private suspend fun onDownloadPage(): Boolean {
        val script = "(function(){try{return location.href.indexOf('/download')>=0;}catch(e){return false;}})()"
        return unquoteJsResult(driver.eval(script)).equals("true", ignoreCase = true)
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
