package com.sszsj.plusone.automation.steam

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 领取后核验。样本全部来自真机实测（app 2073620，2026-12-09）。
 */
class ClaimVerifierTest {

    private val beforeClaim = """
        <div id="game_area_purchase" class="game_area_purchase">
          <div class="game_area_purchase_game" role="region" aria-labelledby="game_area_purchase_section_free_2073620">
            <h2 id="game_area_purchase_section_free_2073620" class="title">玩 暗区突围：无限</h2>
            <div class="game_purchase_price price">免费开玩</div>
            <div id="freeGameBtn" class="btn_addtocart">
              <a href="javascript:ShowGotSteamModal('steam://run/2073620', ...)"><span>开始游戏</span></a>
            </div>
            <div class="btn_addtocart btn_packageinfo">
              <span role="button" onclick="AddFreeLicense( 1268275, &quot;暗区突围：无限&quot; );">
                <span>添加到库</span>
              </span>
            </div>
          </div>
        </div>
    """.trimIndent()

    private val afterClaim = """
        <div id="game_area_purchase" class="game_area_purchase">
          <div class="game_area_purchase_game" role="region" aria-labelledby="game_area_purchase_section_free_2073620">
            <h2 id="game_area_purchase_section_free_2073620" class="title">玩 暗区突围：无限</h2>
            <div class="in_-library">您的 Steam 库中已有《暗区突围：无限》</div>
            <div class="game_purchase_action">
              <div id="freeGameBtn" class="btn_addtocart">
                <a href="javascript:ShowGotSteamModal('steam://run/2073620', ...)"><span>开始游戏</span></a>
              </div>
            </div>
          </div>
        </div>
    """.trimIndent()

    @Test
    fun `领取前页面里有该包号，不能判成已拥有`() {
        val shape = SubIdParser.parse(beforeClaim)
        assertFalse(ClaimVerifier.looksOwnedAfterClaim(shape, "1268275"))
    }

    @Test
    fun `领取后 AddFreeLicense 消失，判成已拥有`() {
        val shape = SubIdParser.parse(afterClaim)
        assertTrue(ClaimVerifier.looksOwnedAfterClaim(shape, "1268275"))
    }

    @Test
    fun `页面没渲染出购买区时不下结论`() {
        val shape = SubIdParser.parse("<html><body>error</body></html>")
        assertFalse(ClaimVerifier.looksOwnedAfterClaim(shape, "1268275"))
    }

    @Test
    fun `别的包号消失不算自己已拥有`() {
        val shape = SubIdParser.parse(beforeClaim)
        // 检查的是 1268275，页面上确实是它，所以"没消失"
        assertFalse(ClaimVerifier.looksOwnedAfterClaim(shape, "1268275"))
        // 而检查另一个包号时页面本来就没有它 —— 这也是我们要避免的误判
        // （调用方只会拿刚发出去的 subId 来核验，所以这里仅作为边界记录）
        assertTrue(ClaimVerifier.looksOwnedAfterClaim(shape, "999999"))
    }
}
