package com.sszsj.plusone.automation.web

/**
 * "元素是否**真的显示在屏幕上**"的 JS 探测。
 *
 * 为什么必须这么判：现代站点的 DOM 里常年躺着大量隐藏容器。
 * 真机踩过两次——
 * 1. Epic 每个页面都全局加载 hCaptcha 脚本，`iframe[src*=hcaptcha]` 一直在；
 * 2. Epic 的 `#webPurchaseContainer`（付款 iframe 的容器）也一直在，只是空着/隐藏。
 *
 * 只判 `querySelector !== null` 会把这两种都当成"正在发生"，流程直接停摆。
 */
object VisibilityProbe {

    /** 生成一段 JS：selector 命中的元素里，只要有一个可见且够大就返回 true。 */
    fun visibleScript(selector: String): String {
        val quoted = kotlinx.serialization.json.JsonPrimitive(selector).toString()
        return """
            (function(sel){
              try{
                var els=[].slice.call(document.querySelectorAll(sel));
                for(var i=0;i<els.length;i++){
                  var el=els[i];
                  var r=el.getBoundingClientRect();
                  if(r.width<40||r.height<40) continue;
                  var st=window.getComputedStyle(el);
                  if(!st) continue;
                  if(st.display==='none'||st.visibility==='hidden') continue;
                  if(parseFloat(st.opacity||'1')<0.1) continue;
                  if(r.bottom<0||r.right<0) continue;
                  return true;
                }
                return false;
              }catch(e){ return false; }
            })($quoted)
        """.trimIndent()
    }
}
