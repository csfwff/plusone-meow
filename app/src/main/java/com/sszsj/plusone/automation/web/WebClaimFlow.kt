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
    // 每一步都是整页跳转；实测慢的时候一次要 7~10 秒（2026-12-26 真机）。
    // 以前给 15 秒，走到下载页就超时了，于是「Claim game」还没点就被后面的观察逻辑判成成功。
    private val chainTimeoutMillis: Long = 60_000L,
    private val observeTimeoutMillis: Long = 25_000L,
    private val maxChainClicks: Int = 8,
    // 点了按钮后页面不会立刻跳走，同一文案会在几轮轮询里反复命中。
    // 不留冷却的话会把点击次数耗在同一个按钮上（实测「No thanks」被连点过两次）。
    private val sameClickCooldownMillis: Long = 3_000L,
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
        var lastClickText = ""
        var lastClickAt = 0L
        while (System.currentTimeMillis() < deadline) {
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

            val confirm = findConfirm()
            val now = System.currentTimeMillis()
            if (confirm.isNotBlank()) {
                val cooledDown = confirm != lastClickText || now - lastClickAt >= sameClickCooldownMillis
                if (clicks < maxChainClicks && cooledDown) {
                    onStep("点击「$confirm」…")
                    clickByText(listOf(confirm))
                    clicks++
                    lastClickText = confirm
                    lastClickAt = now
                    driver.settle(800)
                } else {
                    // 按钮还在（比如下载页的「Claim game」）就不能算成功，等页面变化
                    driver.settle(400)
                }
                continue
            }

            // 下载页：只有页面已经解析完、且没有待点的领取按钮，才算「只能下载、不进入库」的条目。
            // 只看 URL 会误报：从 No thanks 跳过去时 URL 先变成 /download/…，
            // 正文里的「Claim game」还没出现就被判了成功（2026-12-26 真机踩过）。
            if (downloadPageReadyWithoutClaim()) {
                onStep("已到下载页，领取完成")
                return ClaimOutcome.Claimed
            }
            driver.settle(400)
        }
        return null
    }

    private suspend fun observe(onStep: (String) -> Unit): ClaimOutcome {
        val deadline = System.currentTimeMillis() + observeTimeoutMillis
        while (System.currentTimeMillis() < deadline) {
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
            // itch 的"入库"最终落在下载页（/download/…）：已经拥有或只能下载的条目都住在那儿。
            // 但必须先确认页面加载完、且没有「Claim game」这类待点按钮，否则会把"还没点"当成"已完成"。
            if (downloadPageReadyWithoutClaim()) {
                onStep("已到下载页，领取完成")
                return ClaimOutcome.Claimed
            }
            driver.settle(500)
        }
        onStep("点击后没有出现可判定的结果")
        return ClaimOutcome.NeedManual("点击后没有出现可判定的结果，请手动确认是否已领取")
    }

    // —— JS 判据 ——

    /**
     * 找下一步要点的确认按钮。
     * 先按文案精确匹配（「No thanks…」这类链接）；匹配不到再按结构找（itch 的「Claim …」提交按钮，
     * 文案会随项目类型变，只认「Claim game」会漏掉「Claim Horror Game」）。
     */
    private suspend fun findConfirm(): String {
        val byText = findByText(profile.confirmTexts)
        if (byText.isNotBlank()) return byText
        val selector = profile.confirmSelector ?: return ""
        if (selector.isBlank()) return ""
        val script = """
            (function(sel){
              try{
                var nodes=[].slice.call(document.querySelectorAll(sel));
                for(var i=0;i<nodes.length;i++){
                  var el=nodes[i];
                  if(el.disabled||el.getAttribute('aria-disabled')==='true') continue;
                  var r=el.getBoundingClientRect();
                  if(r.width<=0||r.height<=0) continue;
                  var st=window.getComputedStyle(el);
                  if(st && (st.display==='none'||st.visibility==='hidden'||parseFloat(st.opacity||'1')<0.1)) continue;
                  return ((el.innerText||el.textContent||el.value||'')).replace(/\s+/g,' ').trim();
                }
                return '';
              }catch(e){ return ''; }
            })(${quote(selector)})
        """.trimIndent()
        return unquoteJsResult(driver.eval(script))
    }

    private suspend fun waitForCta(): String? {
        val deadline = System.currentTimeMillis() + observeTimeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val hit = findByText(profile.ctaTexts)
            if (hit.isNotBlank()) return hit
            driver.settle(300)
        }
        return null
    }

    /**
     * 当前是不是「已经加载完、且没有待点领取按钮」的下载页。
     *
     * 三件事必须在**同一次** JS 求值里判断：URL 是 /download/…、文档不再是 loading、
     * 页面上没有 confirmTexts 里的按钮（例如「Claim game」）。
     * 分开查会有竞态：确认按钮还没出现时查完「没有」，页面恰好加载完，下一步就误判成功。
     */
    private suspend fun downloadPageReadyWithoutClaim(): Boolean {
        val selector = profile.confirmSelector?.takeIf { it.isNotBlank() }?.let(::quote) ?: "\"\""
        val script = """
            (function(words, sel){
              try{
                if(location.href.indexOf('/download')<0) return false;
                if(document.readyState==='loading') return false;
                var nodes=[].slice.call(document.querySelectorAll('button,[role="button"],a,input[type="submit"],input[type="button"]'));
                for(var i=0;i<nodes.length;i++){
                  var el=nodes[i];
                  if(el.disabled||el.getAttribute('aria-disabled')==='true') continue;
                  if(sel && el.matches(sel)) return false;
                  var t=((el.innerText||el.textContent||el.value||'')).replace(/\s+/g,'').trim().toLowerCase();
                  if(!t) continue;
                  for(var j=0;j<words.length;j++){
                    if(t===words[j].replace(/\s+/g,'').toLowerCase()) return false;
                  }
                }
                return true;
              }catch(e){ return false; }
            })(${wordsJson(profile.confirmTexts)}, $selector)
        """.trimIndent()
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
