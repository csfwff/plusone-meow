# 喜加一喵 · PlusOne Meow

> 手机端的喜加一信息聚合 + **本地**辅助领取工具。
> 不代管账号、不做假入库、不绕验证码、所有自动化只在本机执行，失败一律交还给你。

规则来源：本仓库根目录的 `plusone v0.6.md`（v0.5 已被它明确取代）。
本 README 只写"怎么用"和"实现与规格的差异"，规格本身不重抄。

---

## 1. 目录

```
app/                      Android App（Kotlin + Compose，单 module）
  src/main/java/com/sszsj/plusone/
    automation/steam/     Steam 入库：硬校验、包号解析、配额、结果映射
    automation/epic/      Epic 页面状态机 + 外置选择器
    automation/web/       WebView 会话、UA、PageDriver
    automation/search/    手动逃生舱的原生搜索
    data/                 DTO、Room、CDN 三级降级、设置
    domain/               枚举、过滤排序、视图模型
    ui/                   Compose 界面
  src/main/assets/
    fixtures/             内置样例数据（首次启动/断网时不白屏）
    epic-selectors.json   Epic 选择器（可被数据仓库热更新覆盖）
  src/test/               JVM 单元测试（判据、配额、解析、过滤、核验）
tools/
  analyze_capture.py      分析真机抓下来的页面（只看文件，不联网）
```

**采集端与数据不在本仓库**，在公开仓库 `csfwff/plusone-meow-data`（采集 + Actions + JSON），
原因见第 3 节：raw / jsDelivr 对私有仓库一律 404，App 运行时要能直接拉。

## 2. 构建

本机已装 Android SDK（platform 36/37、build-tools 36）与 JDK 25。

```bash
# 仓库里已带 gradle wrapper
./gradlew assembleDebug          # 产物：app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # JVM 单测
./gradlew installDebug           # 真机/模拟器安装（需 adb 已连）
```

版本矩阵（钉死，别随手升）：

| 组件 | 版本 | 为什么是这个 |
|---|---|---|
| Gradle | 9.9.3 | 能在 JDK 25 上跑 |
| AGP | 9.5.3 | 与 Gradle 9 配套；**Kotlin 支持已内置，不能再应用 `kotlin-android` 插件** |
| Kotlin | 2.3.21 | KSP 2.3.15 支持的最高 Kotlin（Room 需要 KSP） |
| Compose BOM | 2026.06.01（Compose 1.11.4） | 更高版本的 AAR 要求 `compileSdk 37.1`，而 SDK 仓库里只有 37.0 |
| compileSdk | 37 | OkHttp 5.5.1 要求 ≥37 |
| minSdk | 26 | `java.time` 与自适应图标都够用 |

## 3. 首次使用

1. 装 APK → 打开。第一次启动会灌入内置样例数据，**不会白屏**。
2. 设置 → 数据源：**默认已经是 `csfwff/plusone-meow-data`，装完不用改**。想换源就填
   `owner/repo`（可写成 `owner/repo@branch`）或任意 base URL；留空会回落到默认。
   降级顺序固定 raw → Pages → jsDelivr（jsDelivr 缓存最久，只能做第三档）。
3. 设置 → 自动化：先读风险说明并确认，开关才会解锁。**三个自动化开关默认全关。**
4. 要登录 Steam：在条目上点「去领取」或「自动入库」，会在 App 内打开 WebView；登录（含 2FA）由你手动完成，
   Cookie 只落在本机。App 不读取、不上传任何凭证。

## 4. 实现与规格的差异（重要）

这些不是偷懒，是照 v0.6 的判据实测后不得不改的地方。

### 4.1 Steam：加了「发请求前硬校验」

v0.6 §4.4 的通道判据是「页面存在 `section#game_area_purchase_section_add_to_cart_<subid>` + `form[name^=add_to_cart_]`」。
但真实页面里 CS2 页面上**确实**有 `add_to_cart_54029` 与 `input[name=subid][value=54029]`，
而那是 **$14.99 的 Prime 升级包**（证据：`_research/page_730.html:1212-1233`）。

所以实现里 DOM 只当线索：**发请求前先用 `appdetails` 复核 `discount_percent == 100 && final == 0`**，
不满足就只给「打开商店页」。这条闸门同时挡住了误判和"对已涨价条目白打一次请求"。
（`automation/steam/SteamClaimEngine.kt`、`app/src/test/.../SubIdParserTest.kt`）

### 4.2 Steam：404 的语义分两种

未登录时对任何 subID 都 404，所以 `404 + 未登录 → NEED_LOGIN`；
但**已登录还 404** 说明是包不可用，实现里新增 `PACKAGE_UNAVAILABLE`
（"该包当前不可领取，不要重试"），而不是叫已登录的用户去重新登录。

### 4.3 Steam：通道二**已用真机证实成立**（但默认仍关闭）

2026-12-09 在真机上用登录态验证了 app `2073620`（暗区突围：无限）。抓下来的购买区里有：

```html
<div class="btn_addtocart btn_packageinfo">
  <span role="button" class="btn_blue_steamui btn_medium"
        onclick="AddFreeLicense( 1268275, &quot;暗区突围：无限&quot; );">
    <span>添加到库</span>
  </span>
</div>
```

结论（三条都成立）：

1. **常驻 F2P 页面登录后确实渲染「添加到库」**，而且就在 `section_free_<appid>` 区块里；
2. **包号直接内联在按钮的 `onclick` 里**（`1268275`），不需要点、也不需要抓 XHR；
3. **原生 OkHttp 带 Cookie 就能读到同样的内容**——通道二不依赖 WebView，WebView 只是"曾经验证过它存在"。

因此判定规则定为：

* `AddFreeLicense(n)` 内联参数 → 最强证据（`SubIdSource.PAGE_INLINE`），常驻 F2P 只认这一种；
* `data-packageid` → 同样算内联证据；
* `add_to_cart` 表单里的 `subid` → 只算弱证据（`PAGE_FORM`），**不能**用来给常驻 F2P 兜底，
  因为 CS2 页面上它指向 $14.99 的 Prime 包。

开关仍默认关闭，理由是"是否愿意让 App 自动往账号里加 F2P 授权"是用户的决定，不是技术决定。
开启后，设置页会明确写出这条已实测的证据。

### 4.4 没有后台任务、没有推送

按定稿选择，不做 WorkManager / 常驻服务 / 通知权限：

* 打开 App 或点刷新才同步；
* 临期提醒改成 App 内横幅（默认 <6 小时）与角标（<1 小时）；
* 因此 v0.6 §4.6 的"新条目推送 / 静默时段"没有实现。

### 4.5 Epic：分两条路，**只有常驻免费这条路验证过**

Epic 的「免费」有两种形态，行为完全不同，我第一版把它们当成一种，结论下早了：

| 形态 | 点击 CTA 之后 | 验证状态 |
|---|---|---|
| **常驻免费（F2P）** 例如 `petit-planet-5f821d` | 没有弹窗，直接「已在库中」，约 6 秒 | ✅ 真机 2026-12-09 跑通，重复执行返回 `AlreadyOwned` |
| **限时 0 元（限免）** | **先弹窗**，弹窗里再点「添加到库」/「确认」，之后才进库 | ⚠️ **未验证**，当期唯一限免（Strange Antiquities）已被手动领掉 |

F2P 那条路的实测：

```
点「获取」 → 页面直接变成「已在库中」 → 6 秒内完成，payment iframe 没出现
```

**我之前"结算在跨域 iframe 里、WebView 点不动"的判断是错的**——至少 F2P 这条路走的是同源快捷路径。
但限免那条路有没有弹窗、有没有跨域结算，现在**没有样本，不下结论**。

实测暴露并已修的两件事：

1. **`[data-testid="purchase-cta-button"]` 已经不存在了**（4 月快照里的选择器），「获取」按钮照常渲染。
   判据改成：testid 优先 → **文案兜底**（`获取/立即获取/Get`），命中后仍要求元素可见且未 disabled。
2. **已拥有的页面必须报「已在库中」而不是「页面结构变化」**：
   第二次执行时页面只有灰的「已在库中」，没有可点按钮；原实现先判"找不到按钮"就返回 NEED_MANUAL。
   现在先查「已在库中」文案，命中即 `AlreadyOwned`（幂等）。

限免那条路已按描述实现（弹窗 → 按文案找 `添加到库/确认/下单` 再点一次，最多 3 轮），
但**没有活样本就不算验证过**，等下一期免费游戏解锁后再实测。

### 4.5.1 Epic 限时 0 元：**2026-12-10 首次全自动跑通**

实测目标 `pinlody-midnight-gold-0befd9`（原价 US$4.99，-100%）：点一次「开始自动领取」后，
页面翻成「已在库中」；**新开 WebView 重新加载，服务端状态仍是「已在库中」**，确认不是界面残留。

三个真机踩出来的关键点（之前一直在猜，这次是抓 DOM 得到的）：

| 现象 | 真因 |
|---|---|
| 点「获取」后出现半透明遮罩、点不动 | 那是 **hCaptcha 的挑战遮罩**，挑战框渲染失败（`TRY AGAIN`），不是订单弹窗 |
| 「最后一步跨域点不到」的判断 | **错的**。结算是同源 `<iframe src="/checkout?purchaseToken=…">`，可以进去点 |
| 一直被挑战 | UA 写死 `Chrome/131` + 假机型，而引擎是 158 —— **UA 与引擎能力不一致**是最典型的风控特征 |

改法：

* UA 改用 `WebSettings.getDefaultUserAgent()` 的真实值，只去掉 `; wv`（不再造假身份）；
* 结算页在同源 iframe 内查找并点击，只有**外部支付域名**才交还人工；
* EULA 勾选 `input#agree` + 「接受/同意/Accept」（参考 vogler 实测序列）；
* hCaptcha / 付款容器一律按**可见性**判定（按存在判定误报过两次）；
* 关闭 WebView 多窗口，避免 `window.open` 弹层被丢弃。

**边界**：一旦 Epic 真的弹出 hCaptcha，WebView 里过不去（也没打算绕过），
这时用领取页右上角的「用系统浏览器打开」交回系统浏览器。
### 4.6 采集端：Epic 的 URL 来自 `offerMappings[0].pageSlug`

免费游戏的 `productSlug` 是 `null`，`urlSlug` 是裸 hex（不是 URL 段）。
用错字段会让所有 Epic 链接失效。判据是双层嵌套：
`promotions.promotionalOffers[0].promotionalOffers[0].discountSetting.discountPercentage == 0`
**且** `price.totalPrice.discountPrice == 0` **且**当前时间在窗口内
——否则"今晚 0 点才开始免费"的条目会被误判成现在免费。

### 4.7 GOG / IndieGala / itch.io：只有网页，按文案领取

这三家没有可用的公开领取接口，只能在 WebView 里点。差异被抽成 `assets/claim-profiles.json`：

| 平台 | 领取入口 | 形态（据实测/描述） |
|---|---|---|
| **GOG** | **首页** `gog.com`（不是商品页） | 登录后首页会出现赠品横幅，点一下自动入库 |
| **IndieGala** | 赠品页 | 有「领取 / Get it free」按钮，可能先弹窗再确认，常见人机验证 |
| **itch.io** | 商品页 | 「Download」→ 弹窗里「Claim」才真正入账 |

实现要点：

* **完全没有 testid 依赖**，只按文案匹配（中英两套），因为这三家没有可信的 DOM 样本；
* 匹配是**去除空白后的精确相等**，避免把「立即购买」误判成「立即领取」；
* 认不出的状态一律 `NEED_MANUAL`；出现密码框 → `NEED_LOGIN`；出现验证码 widget → `NEED_CAPTCHA`；
* 开关独立（设置 → 「GOG / IndieGala / itch.io」），默认关闭。

**验证状态**：GOG 横幅（见 4.8.1）与 itch.io（见 4.7.1）已真机跑通；
IndieGala 需要登录后实测，暂无成功记录。


### 4.7.1 itch.io 领取：真机确认的**三步链**

2026-12-10 实测（`garagemonke.itch.io/rulebound`、`galengames.itch.io/academy-carols`）：

| 步骤 | 页面 | 要点的东西 |
|---|---|---|
| 1 | 游戏页 | `Download or claim`（有的游戏是 `Download Now`） |
| 2 | 支持页（name your own price） | `No thanks, just take me to the downloads` |
| 3 | 下载页 | `Claim …` 提交按钮 ← **真正的入账动作**（普通游戏是 `Claim game`，Horror Game 是 `Claim Horror Game`） |

实现要点：

* 每步都是**整页跳转**，按时间轮询；主链窗口 60s、最多 8 次点击；同一文案 3s 内不重复点
  （页面还没跳走时会反复命中同一个按钮，以前会把点击次数耗光）；
* **成功判据**（一次 JS 求值内同帧判断）：
  * 页面出现 `You claimed this` / `This page is linked to the account` / `now linked to your account`；
  * 或 URL 到 `/download/…` **且** `document.readyState !== 'loading'` **且** 没有待点的确认按钮
    （`confirmTexts` 精确文案，加上 `confirmSelector` 结构定位）。
  **不能只看 URL**：2026-12-26 实测从 No thanks 跳到下载页后 URL 先变，`Claim game` 要过 31s 才出现，
  旧逻辑在它出现前就报「授权已添加」——实际根本没入库；
* itch 的确认按钮文案**随项目类型变**：见过 `Claim game` 和 `Claim Horror Game`（Hotdog Killer）。
  所以除文案外还按结构找 `form[action*="claim-key"] button`（`confirmSelector`）；
* `evaluateJavascript` 在页面跳转途中可能不再回调（点了 No thanks 后卡死过一次）→ 4s 超时返回 `null`，
  继续轮询下一页；观察窗 25s。

**验证**：Rulebound 领取成功（页面显示 `The game is now linked to your account`）；
Dual Chroma 走到下载页。App 内报「授权已添加」。

**2026-12-26 真机复测**：Madness Inside 完整走通
`Download or claim` → `No thanks, just take me to the downloads` →（约 31 秒后）`Claim …` → 
页面显示 `You claimed this game` / `This page is linked to the account 954679574`。
同日 Hotdog Killer 走了同一条链，并暴露了 `Claim Horror Game` 变体（按钮文案随项目类型变），
因此补了 `confirmSelector` 结构定位；复测点击 `Claim Horror Game` 成功，
页面显示 `You claimed this Horror Game`。两个条目都已出现在 itch.io「My Library → Things you own」。
### 4.8 账号与登录（一个地方管五个平台）

设置 → 「账号与登录」进入，或直接 `plusone://accounts`。

每个平台一张卡：状态 + 判定依据 + 「登录 / 打开首页 / 清除」。

**判定精度是分级的，界面上照实写**：

| 平台 | 判定方式 | 精度 |
|---|---|---|
| Steam | `steamLoginSecure` Cookie + 原生接口 | 精确 |
| Epic / GOG / itch.io / IndieGala | 看该域名 Cookie 里有没有已知的会话名 | 启发式，卡上标「可能不准」 |

判不出来时显示**「未知」**而不是"未登录"——两者对用户的下一步动作完全不同。
清除动作按域名清 Cookie + WebStorage，不动其它平台。

**已验证部分**：Steam 的精确判定在真机上验证过（登录后设置页显示"已检测到 steamLoginSecure"）。
其余四家的 Cookie 名是**照公开行为推测的**，第一次真机登录后需要核对一次：如果显示"未知"但实际已登录，
把真实 Cookie 名告诉我，我改 `Accounts.targets` 里的列表即可，不用动逻辑。


### 4.8.1 GOG 首页横幅：**真机跑通**

2026-12-26 实测（Memoria）：

| 步骤 | 内容 |
|---|---|
| 入口 | **首页横幅**（不是商品详情页——详情页上没有按钮，在那找会报"找不到"） |
| 点击 | 「添加到游戏库」 |
| 结果 | 横幅区域更新为 "Success! Memoria was added to your library." |

踩的两个坑：

* 一度把入口改成商品页直达（因为数据里有商品页 URL）——**错**。
  按钮只在首页横幅上，已改回 `entryUrl = gog.com`；
* 成功文案是 `was added to your library`，与判据表里所有词都不匹配，
  流程报"没有可判定结果"但**实际已入库**（第三次出现同款误报：Epic 两次、GOG 一次）。
  已补进 successTexts。

**验证**：重新打开首页，横幅文案已变为 Success 确认句。
频控把失败判成 NeedManual 后会静默 24 小时——测试时可用设置里的「重置频率限制」。
### 4.9 防手滑、日志、已拥有缓存

**频率限制**（`AttemptLimiter`，用户要求"不要限制成一天一次"）：

| 规则 | 值 | 作用 |
|---|---|---|
| 同条目冷却 | 10 分钟 | 不对着一个按钮反复砸 |
| 同平台间隔 | 20 秒 | 连续请求不像脚本 |
| 每小时上限 | 12 次 | 总量兜底 |
| 需人工后静默 | 24 小时 | 验证码/找不到按钮/失败 → 只禁"自动"，手动仍可 |

**运行日志**（`RunLog`）：环形保存最近 60KB，记录限制拦截、领取开始/结果、每个流程步骤。
设置 → 维护 → 导出日志，写到 `Android/data/com.sszsj.plusone/files/logs/`。
这是排错效率工具：以后不用远程盯手机。

**已拥有缓存**（`OwnedAppsProbe`）：内存 30 分钟 + **落盘 12 小时**。
断网、重启、未登录时也能在列表打「已在库」角标（Steam 专属，Epic 不给角标）。

**新增平台**：**Fanatical**（橘红）与 **Fab**（靛蓝，Epic 素材市场）。
已接进平台枚举、配色、领取路由与采集端识别：
Fanatical 的免费 key 是"加购 → 0 元结算 → 邮箱收 key"的重流程，
Fab 走 Epic 账号的"加入库"。两者**都未实测**，文案表认不出时会立刻交还用户。
### 4.10 能力边界：人机验证（Epic / Fab）

**结论先说**：Epic 系的"网页领取"在 Android WebView 里**做不完**，Fab 同理（它和 Epic 共用账号与风控）。
这不是实现没做够，是环境做不到——所以定位成"能自动到最后一颗按钮之前，验证码交还用户"。

真实证据（2026-12-10/11 真机抓 DOM）：

* 点「获取」后页面被压暗，DOM 里确实有 `<iframe src="newassets.hcaptcha.com/captcha/v1/…?frame=challenge">`，
  且页面上渲染出 `TRY AGAIN` —— 挑战框在我们的 WebView 里**出不来交互**；
* 环境自检（抓取页面时附带）：`webgl: true`、`renderer: Adreno 730`、真实 UA、`cores: 8`，
  说明**不是渲染能力问题**，是 hCaptcha 主动拒绝 WebView 类环境。

在正式修掉之前，我们改对了三件真问题（这些是真 bug，不是风控）：

| 曾经的现象 | 真因 |
|---|---|
| 点「获取」出现半透明遮罩点不动 | 那层就是 hCaptcha 挑战遮罩 |
| 判断"最后一步跨域点不到" | 错的：结算是同源 `/checkout` iframe，可以进 |
| 一直被挑战 | UA 写死旧版本 + 假机型，与引擎版本矛盾 |

**为什么别家（小黑盒）能过**：它用腾讯 X5/TBS 内核，UA、插件列表、`window.chrome` 等特征更像真浏览器。
我们**不会**去伪造这些特征骗过人机验证——那是绕过风控，属于红线。

因此：

* Epic / Fab 一旦检测到验证码 → 领取页给出「**用系统浏览器完成领取**」按钮；
* 系统浏览器是独立 Cookie 容器，需要登录一次（这是浏览器的安全边界，无法搬 Cookie）；
* 想要"零网页"就必须走 Epic 官方 API（`EPIC_BEARER_TOKEN` → checkout），那是另一条独立的路。
## 5. 真机验证清单

- [ ] `adb devices` 能看到设备；`./gradlew installDebug` 能装上
- [ ] 首屏有样例数据，且顶部提示"显示内置样例数据"
- [ ] 设置里填数据源后能拉到真实数据（`version.json` 304 时不会重复拉全量）
- [ ] Steam 登录后：诊断页显示"已登录（检测到 steamLoginSecure）"
- [ ] 诊断页解析 app 570 / 730 / 4790710，确认页面形态分别是「纯 F2P」/「有加购表单（付费包）」/「纯 F2P」
- [ ] 诊断页解析一个**正在限免**的游戏，看 `AddFreeLicense()` / `data-packageid` 到底有没有值
      —— 这一步决定通道二要不要打开
- [ ] WebView 右上角下载图标能把 `#game_area_purchase` 存成文件，`adb pull` 能取出来
- [ ] 自动入库跑通一次后：`purchaseresultdetail` 判为成功，条目变「已领取」

## 6. 合规与红线

* 自动化默认关闭，首次启用必须过风险确认；
* 不读、不传、不存密码 / Cookie / 2FA / sessionid；所有请求只在本机发起；
* 不实现任何验证码绕过，检测到 hCaptcha 立即挂起等你操作；
* 成功文案只写「授权已添加」，不承诺"永久入库"——F2P 包产生的 Complimentary license
  可能不出现在库列表、游戏数也不 +1（规格 §10 第 9/10 条）；
* 采集端只跑在 GitHub Actions 上，公开数据、公开可审计。

---

## 7. 当前已验证到哪一步

### 已在本机验证

| 项目 | 结果 |
|---|---|
| `./gradlew assembleDebug` | ✅ BUILD SUCCESSFUL，产出 `app/build/outputs/apk/debug/app-debug.apk` |
| APK 清单 | ✅ `package=com.sszsj.plusone`、`label=喜加一喵`、`minSdk=26`、`targetSdk=36` |
| `./gradlew testDebugUnitTest` | ✅ **45 个单测全通过**（判据 12 / 配额 6 / 包号解析 5 / 领取核验 4 / 数据源 8 / 网络异常 2 / 过滤排序 8） |
| `python collect.py --out data`（在 `plusone-meow-data` 里） | ✅ 三个源真实跑通，产出 `data/freebies.json` + `data/version.json` |

### 已在真机验证（小米 22081212C / Android 15 / 1220×2712）

- ✅ `adb install` 成功，冷启动 ~2.1s，无启动崩溃
- ✅ 首屏、详情、设置、手动入口、诊断页全部正常渲染
- ✅ 未配置数据源时显示「未配置数据源 · 显示内置样例」，不再空等 45 秒
- ✅ 诊断页**实时**拉取 app 730 商店页（159 KB）并解析成功
- ✅ 手动入口原生搜索：Steam 返回真实结果（Counter-Strike 2 等），Epic 无结果时自动降级到商店搜索页
- ✅ 自动化开关、风险确认对话、配额显示（0/25）均按预期工作
- ✅ **登录态抓取**：app 2073620 抓到整页 519 KB + 购买区 2.1 KB，从中读出 `AddFreeLicense( 1268275, ... )`
- ✅ **通道二在原生 HTTP 侧同样成立**：诊断页用 OkHttp（带 Cookie、无 WebView）解析同一页面，
  得到 `AddFreeLicense() 参数：1268275`、`通道二可用包号：1268275`
- ✅ 深链 `plusone://diag?app=2073620` 可直达诊断页并自动解析
- ✅ **数据源跑通**：默认指向 `csfwff/plusone-meow-data`，真机上拉到 4 条真实条目
  （Epic `Strange Antiquities` + 3 条 Steam F2P 线索），头部显示「刚刚更新 · raw」
- ✅ **条件请求生效**：冷启动与手动刷新都是 `GET version.json -> 304 (conditional)`，
  数据没变时不会重复拉全量（logcat tag `PlusOneHttp` 可观察）

### 诊断页在真机上给出的关键结论（app 730）

```
页面形态：有加购表单（可能是限免，也可能是付费包，需外部校验）
加购 section id：54029
form 内 input[subid]：54029
AddFreeLicense() 参数：无
data-packageid：无
通道二可用包号：无
```

这条实测一次性证实了两件事：

1. v0.6 §4.4 的 DOM 判据在**真实页面**上会把 CS2 的 $14.99 Prime 包当成免费包
   —— 发请求前的 `appdetails` 硬校验不是保险，是必需品；
2. **未登录**时通道二依赖的 `AddFreeLicense(...)` 与 `data-packageid` 一个都没有
   —— 这也是为什么必须登录后再验证（登录后的结论见下一节，通道二成立）。

### 真机暴露并已修掉的问题

- **主题**：只设了 `surfaceVariant`，`surfaceContainer*` 还是默认紫调，卡片在真机上是紫色的
  → 补齐整套 surface 容器色。
- **首屏空等**：占位仓库也会真发请求，最多等 45 秒才回退样例
  → 识别占位仓库后直接显示样例并提示去配置。
- **搜索卡住**：Epic 的 GraphQL 慢会把 Steam 的结果一起拖住
  → 两个平台并行、谁先回来谁先上屏；Epic 单独用 8 秒超时的客户端。
- **超时反噬**：给 Steam 也上了短超时，结果国内移动网络下 6 秒必死
  → Steam 保留宽松超时，只收紧 Epic；裸 socket 报错翻译成「连不上 Steam（网络超时…）」。
- **键盘挡结果**：搜索时不再收起键盘 → 搜索前自动收起。
- **批量入口骗人**：自动化没开也显示「一键领取」，点了只会得到一句"未开启"
  → 只在真的能发请求时才显示。
- **304 把样例数据锁死**：数据库升级重建后本地是空的，但 `lastHash`/ETag 还在，
  于是服务器回 304、App 守着内置样例不放，永远看不到真实数据。
  → 两处修：① 同步前不再预灌样例；② 收到 304 但本地库为空时，强制拉一次全量。
- **没有封面图的条目也占一块灰**：一排灰方块很难看 → 没有 URL 就整块不显示。

### 真机跑通的一次完整领取（app 2073620，2026-12-09）

| 阶段 | 发生了什么 |
|---|---|
| 预检 | `appdetails`：`is_free=true`、`type=game`、无 `price_overview` → 判定为「常驻 F2P」，走通道二 |
| 取包号 | 登录态页面里读到 `AddFreeLicense( 1268275, ... )` → `SubIdSource.PAGE_INLINE` |
| 发请求 | `POST /freelicense/addfreelicense/1268275`，配额从 0/25 → **1/25** |
| Steam 响应 | **`[]`（空数组）** —— 既不是 `purchaseresultdetail` 也不是 `error` |
| 页面变化 | 商店页从「添加到库」变成 **「在库中」**（绿色横幅），`AddFreeLicense` 从页面消失 |
| 再解析 | `AddFreeLicense() 参数：无` → 「没有可用包号，不会发送任何请求」，**幂等**成立 |
| 授权页 | 今天新增一行，物品列显示 **`CA_CN`**；抓 HTML 后看到它是 `RemoveFreeLicense( 1268275, 'Q0FfQ04=' )` —— 包号与本次 subId 一致，`Q0FfQ04=` 解码就是 `CA_CN`，获取方式「免费赠送」 |

最后一行是最有价值的发现：**F2P 授权在授权页里显示的是内部包名，不是游戏名。**

* 我第一眼按游戏名找「暗区突围」没找到，差点判成"没加进去"；
* 实际它就在第一行，叫 `CA_CN`，靠 `RemoveFreeLicense( 1268275, ... )` 里的包号才能确认身份；
* 也就是说 §10 第 9 条那个坑不是"看不见"，而是"看得见但认不出"。

另外 `[]` 确实不能当成功：它只是"没给结果码"，真正的证据是页面状态变化。
新增的 `ClaimVerifier` 就是干这个的——收到 `[]` 后复查一次商店页，`AddFreeLicense(n)` 消失才判已拥有。

### Epic 全自动领取（真机 2026-12-09，`petit-planet-5f821d`）

| 阶段 | 结果 |
|---|---|
| 打开商品页 | ✅ WebView 正常渲染，Cloudflare 不拦（脚本 curl 会 403，真浏览器不会） |
| 找按钮 | ⚠️ `[data-testid="purchase-cta-button"]` 已失效 → **文案兜底命中「获取」** |
| 点击 | ✅ 派发完整事件链（pointerdown / mousedown / pointerup / mouseup / click） |
| 结果 | ✅ 页面变成「**已在库中**」，约 6 秒完成；**跨域支付 iframe 没出现** |
| 再执行一次 | ✅ 返回 `AlreadyOwned`（"你已经拥有该内容，无需重复领取"），幂等 |

**我之前的判断错了**：我以为结算在跨域 iframe 里、WebView 点不到，所以只能做到"结算前"。
实际上 0 元订单走了同源快捷路径（quickPurchase），payment 容器根本没注入。
但代码里"一旦检测到 purchase 容器就 NEED_MANUAL"仍然保留——真需要支付方式时它还是会出现。

### 真机踩到并修掉的崩溃

```
FATAL EXCEPTION: main
java.net.SocketTimeoutException: timeout
  at okhttp3...execute
  at FreebieRemote$get$2.invokeSuspend(FreebieRemote.kt:107)
  at Dispatchers.Main.immediate
```

**网络一超时，App 直接崩**：异常从 IO 协程抛回主协程，没人接住。
之前一直没崩只是因为网络一直成功——这个洞一直都在。

两层修复：

1. `FreebieRemote.attempt()` 里每个端点调用包 `runCatching`，任何异常降级成一条 `Failed`；
2. `FreebieRepository.refresh()` 外面再套 try/catch（`CancellationException` 除外），
   保证同步炸了也只是顶部一条错误提示，而不是掉进程。

配了 2 个回归单测：连一个必然失败的地址（`127.0.0.1:1`），断言返回 `Failed` 而不是抛异常。

### 仍未验证

- **Steam 真实入库的成功判定**：需要真的发一次 `POST /freelicense/addfreelicense/{subID}`。
  诊断页现在有「执行一次入库」按钮，会先做完全部校验再发，结果直接显示 code。
- **Epic 四步自动**：选择器来自快照，`store.epicgames.com` 对非浏览器客户端一律 403，
  真机上是否还对得上只能靠你点一次看结果。

## 8. 调试用深链

诊断页支持带上 app id 直达并自动解析（省得手动找入口）：

```bash
adb shell am start -a android.intent.action.VIEW -d "plusone://diag?app=2073620"
```

抓取文件落在外部私有目录，`adb pull` 直接取：

```bash
adb pull /sdcard/Android/data/com.sszsj.plusone/files/captures
python tools/analyze_capture.py <目录>
```

真机第一次跑，建议顺序：`安装 → 看首屏有没有样例数据 → 设置里填数据源 → 诊断页解析 730`，
这四步能一次性排掉 90% 的"第一次就崩"。


