package com.sszsj.plusone.ui.web

import android.content.Context
import android.webkit.WebView
import com.sszsj.plusone.automation.web.CaptureStore
import com.sszsj.plusone.automation.web.unquoteJsResult
import java.io.File

/**
 * 抓取当前页面，存两份：
 * - `purchase_*.html`：`#game_area_purchase` 的外部 HTML（Steam 专用，有才存）
 * - `page_*.html`：整页 HTML
 * 外加 `meta_*.txt` 记录 url / 标题 / 大小。
 *
 * 用途不是"功能"，是**取证**：当线上页面和我们猜的不一样时，先把真实 DOM 拿下来再改代码。
 */
fun capturePage(webView: WebView, context: Context, onDone: (String) -> Unit) {
    val dir = CaptureStore.dir(context)
    val stamp = System.currentTimeMillis()

    val purchaseScript = """
        (function(){try{var el=document.querySelector('#game_area_purchase');return el?el.outerHTML:'';}catch(e){return '';}})()
    """.trimIndent()

    webView.evaluateJavascript(purchaseScript) { rawPurchase ->
        val purchase = unquoteJsResult(rawPurchase ?: "")
        if (purchase.isNotBlank()) {
            runCatching { File(dir, "purchase_$stamp.html").writeText(purchase) }
        }

        val pageScript = """(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})()"""
        webView.evaluateJavascript(pageScript) { rawPage ->
            val page = unquoteJsResult(rawPage ?: "")
            if (page.isNotBlank()) {
                runCatching { File(dir, "page_$stamp.html").writeText(page) }
            }
            val envScript = """
                (function(){
                  var out={};
                  try{
                    out.ua=navigator.userAgent;
                    out.cores=navigator.hardwareConcurrency||0;
                    var c=document.createElement('canvas');
                    var gl=c.getContext('webgl')||c.getContext('experimental-webgl');
                    out.webgl=!!gl;
                    if(gl){ var ext=gl.getExtension('WEBGL_debug_renderer_info');
                      out.renderer=ext?gl.getParameter(ext.UNMASKED_RENDERER_WEBGL):''; }
                    var frames=document.querySelectorAll('iframe');
                    var caps=[];
                    for(var i=0;i<frames.length;i++){
                      var s=frames[i].getAttribute('src')||'';
                      if(s.indexOf('hcaptcha')<0) continue;
                      var r=frames[i].getBoundingClientRect();
                      caps.push(Math.round(r.width)+'x'+Math.round(r.height)+' '+s.slice(0,60));
                    }
                    out.hcaptcha=caps;
                  }catch(e){ out.error=String(e); }
                  return JSON.stringify(out);
                })()
            """.trimIndent()
            webView.evaluateJavascript(envScript) { rawEnv ->
            val env = unquoteJsResult(rawEnv ?: "")
            val meta = buildString {
                appendLine("url=" + webView.url.orEmpty())
                appendLine("title=" + webView.title.orEmpty())
                appendLine("purchase_bytes=" + purchase.length)
                appendLine("page_bytes=" + page.length)
                appendLine("captured_at=$stamp")
                appendLine("env=$env")
            }
            runCatching { File(dir, "meta_$stamp.txt").writeText(meta) }
            onDone(
                "已保存：整页 ${page.length / 1024}KB + 购买区 ${purchase.length / 1024}KB\n" +
                    "路径：${dir.absolutePath}",
            )
            }
        }
    }
}
