package com.sszsj.plusone.automation.steam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用真实页面片段做回归——样本取自 `_research/page_730.html` 与 `page_4790710.html`。
 *
 * 这两个样本正好覆盖了 v0.6 判据的坑：
 * - CS2 页面**有** `add_to_cart_54029` 表单，但那是 $14.99 的 Prime 包；
 * - 4790710 是纯 F2P 页，**一个 subid 表单都没有**，只有 `steam://run`。
 */
class SubIdParserTest {

    private val cs2Snippet = """
        <div class="game_area_purchase_game  " role="region" aria-labelledby="game_area_purchase_section_free_730">
          <h2 id="game_area_purchase_section_free_730" class="title"> 玩 Counter-Strike 2 </h2>
          <div id="freeGameBtn" class="btn_addtocart">
            <a class="btn_green_steamui btn_medium" href="javascript:ShowGotSteamModal('steam://run/730', 'CS2')">
              <span>开始游戏</span>
            </a>
          </div>
        </div>
        <div class="game_area_purchase_game" id="game_area_purchase_section_add_to_cart_54029" role="region">
          <form name="add_to_cart_54029" action="https://store.steampowered.com/cart/addtocart?redirect=1" method="POST">
            <input type="hidden" name="subid" value="54029">
            <h2 class="title">Buy Prime Status Upgrade</h2>
            <div class="game_purchase_price price" data-price-final="1499"> ${'$'}14.99 </div>
            <a href="javascript:addToCart(54029);" id="btn_add_to_cart_54029">Add to Cart</a>
          </form>
        </div>
    """.trimIndent()

    private val f2pSnippet = """
        <div class="game_area_purchase_game  " role="region" aria-labelledby="game_area_purchase_section_free_4790710">
          <h2 id="game_area_purchase_section_free_4790710" class="title"> 玩 山海幻境：无限篇 </h2>
          <div class="game_purchase_price price"> 免费开玩 </div>
          <div id="freeGameBtn" class="btn_addtocart">
            <a class="btn_green_steamui btn_medium" href="javascript:ShowGotSteamModal('steam://run/4790710', '山海幻境')">
              <span>开始游戏</span>
            </a>
          </div>
        </div>
    """.trimIndent()

    @Test
    fun `CS2 页面会被识别为有加购表单，且包号指向付费 Prime 包`() {
        val shape = SubIdParser.parse(cs2Snippet)

        assertTrue(shape.hasAddToCartForm)
        assertTrue(shape.hasFreeCard)
        assertEquals(PageShape.ADD_TO_CART_FORM, shape.shape)
        assertEquals(listOf("54029"), shape.formSubIds)
        assertEquals(listOf("54029"), shape.formInputSubIds)
        assertEquals(listOf("54029"), shape.candidateSubIds)
        // 免费卡存在，但那是 steam://run，不是入库
        assertEquals(listOf("730"), shape.freeRunAppIds)
        assertEquals(listOf("730"), shape.freeSectionAppIds)
    }

    @Test
    fun `纯 F2P 页面没有任何包号，只能走人工`() {
        val shape = SubIdParser.parse(f2pSnippet)

        assertTrue(!shape.hasAddToCartForm)
        assertTrue(shape.hasFreeCard)
        assertEquals(PageShape.FREE_SECTION_ONLY, shape.shape)
        assertTrue(shape.candidateSubIds.isEmpty())
        assertTrue(shape.channelTwoSubIds.isEmpty())
    }

    @Test
    fun `DLC 的 subid 数组不会被当成入库包号`() {
        // 真实页面里 DLC 区是 name="subid[]"，裸抓整页会误命中
        val html = """
            ${f2pSnippet}
            <div class="game_area_dlc_row">
              <form name="add_all_dlc_to_cart" action="https://store.steampowered.com/cart/">
                <input type="hidden" name="subid[]" value="431132">
              </form>
            </div>
        """.trimIndent()

        val shape = SubIdParser.parse(html)
        assertTrue(shape.candidateSubIds.none { it == "431132" })
    }

    @Test
    fun `限免页面的 AddFreeLicense 内联调用是最高优先级来源`() {
        val html = """
            <div id="game_area_purchase_section_add_to_cart_987654">
              <a onclick="AddFreeLicense(987654);" class="btn_green">添加至帐号</a>
            </div>
        """.trimIndent()

        val shape = SubIdParser.parse(html)
        assertEquals(listOf("987654"), shape.addFreeLicenseArgs)
        assertEquals("987654", shape.candidateSubIds.first())
    }

    /**
     * 真机实测样本（app 2073620 暗区突围：无限，2026-12-09 登录态抓取）。
     *
     * 这是通道二成立的唯一硬证据：常驻免费页面上也**没有** add_to_cart 表单，
     * 但登录后会渲染一个「添加到库」的 span，包号直接内联在 onclick 里。
     * 注意 `AddFreeLicense(` 后面有一个空格，正则必须容忍。
     */
    @Test
    fun `登录态 F2P 页面的添加到库按钮把包号内联在 AddFreeLicense 里`() {
        val html = """
            <div id="game_area_purchase" class="game_area_purchase">
              <div class="game_area_purchase_game" role="region" aria-labelledby="game_area_purchase_section_free_2073620">
                <h2 id="game_area_purchase_section_free_2073620" class="title">玩 暗区突围：无限</h2>
                <div class="game_purchase_price price">免费开玩</div>
                <div id="freeGameBtn" class="btn_addtocart">
                  <a class="btn_green_steamui btn_medium" href="javascript:ShowGotSteamModal('steam://run/2073620', ...)">
                    <span>开始游戏</span>
                  </a>
                </div>
                <div class="btn_addtocart btn_packageinfo">
                  <span role="button" class="btn_blue_steamui btn_medium"
                        onclick="AddFreeLicense( 1268275, &quot;暗区突围：无限&quot; );">
                    <span>添加到库</span>
                  </span>
                </div>
              </div>
            </div>
        """.trimIndent()

        val shape = SubIdParser.parse(html)

        // 没有加购表单，只有免费卡 + 内联 AddFreeLicense
        assertTrue(!shape.hasAddToCartForm)
        assertTrue(shape.hasFreeCard)
        assertEquals(PageShape.FREE_SECTION_ONLY, shape.shape)
        assertEquals(listOf("1268275"), shape.addFreeLicenseArgs)
        assertEquals("1268275", shape.channelTwoSubIds.first())
    }
}
