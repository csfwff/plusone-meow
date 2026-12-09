
# 喜加一助手 App 开发规格说明书

**版本**：v0.5（供 AI 开发使用）

**目标平台**：Android 优先（Kotlin + WebView），后续可扩展 iOS

**项目定位**：手机端喜加一信息聚合 + 本地 WebView 辅助领取工具

**核心原则**：不托管用户凭证、不做假入库、验证码由用户手动完成、自动化仅限用户本地 WebView 内。

---

## 1. 项目概述

开发一个 Android App，帮助用户：

1. 聚合 Steam、Epic、GOG、itch.io、IndieGala、Ubisoft、Fanatical、Keylol 等来源的喜加一信息；
2. 在 App 内嵌 WebView 中登录各平台账号，登录态仅保存在本机；
3. 对 Steam 永久免费游戏（含 `-100%` 限时 0 元及即将转付费的 F2P 游戏），在已登录 WebView 中调用 `addfreelicense` 接口完成入库；
4. 对 Epic 免费游戏，打开领取页面，用户手动完成 hCaptcha/登录验证后，脚本自动执行“加入购物车 → 0 元结算 → 确认”流程；
5. 通过 GitHub 仓库维护公开的喜加一数据（含轻量版本校验文件），App 从仓库拉取 JSON 展示，并提供 WebView 手动兜底直达入口。

---

## 2. 技术栈建议

| 层 | 技术选型 |
| --- | --- |
| Android App | Kotlin，Jetpack Compose 或 XML，WebView + `evaluateJavascript` |
| 数据采集 | Python 3，`requests` / `feedparser` / `beautifulsoup4` |
| 定时任务 | GitHub Actions（每 30–60 分钟运行一次，带 `concurrency` 互斥锁与 Diff 降噪提交） |
| 数据存储 | 仓库内 `data/freebies.json` + `data/version.json`；App 本地 Room 数据库缓存 |
| 通知 | Android 本地通知（WorkManager 定时轮询 `version.json`） |
| 仓库 | GitHub 公开仓库，含采集脚本、Actions、数据、App 源码 |

---

## 3. 功能模块

### 3.1 信息聚合与展示

* **增量拉取与多源降级**：
* WorkManager 后台轮询优先请求轻量的 `data/version.json`（仅含 `hash` 与 `updated_at`），哈希变化时再拉取全量 `data/freebies.json`；
* 静态资源请求配置主备 URL 自动降级（优先 jsDelivr CDN / GitHub Pages，失败自动降级至 `raw.githubusercontent.com`）。


* **本地缓存与状态管理**：
* 本地 Room 表（`FreebieEntity`）需维护客户端独立状态 `claim_status`（`UNCLAIMED` / `CLAIMED` / `IGNORED`）；
* 数据合并刷新时保留本地 `claim_status`，已领或已忽略的条目不重复触发“新条目”本地通知。


* **列表与交互**：
* 列表展示：游戏名、平台、免费类型（永久 `keep` / 限时试玩 `limited`）、截止时间、原价、领取链接、本地领取状态；
* 支持按平台筛选、按截止时间排序、关键字搜索；
* 点击条目跳转对应平台 WebView 领取页；仅 `free_type == "keep"` 的条目展示“一键自动入库”按钮，`limited`（如周末试玩）仅展示“前往商店页”；
* **手动兜底直达入口**：在“发现/更多”菜单中内置 **SteamDB 实时免费榜（`[https://steamdb.info/upcoming/free/](https://steamdb.info/upcoming/free/)`）** WebView 快捷入口，供高阶用户绕过云端采集限制直接浏览与手动入库；
* 本地通知：新条目推送、即将截止提醒（支持时间阈值配置）。



### 3.2 平台账号登录态管理

* **WebView 环境与防拦截**：
* 初始化 WebView 时，必须从默认 `userAgentString` 中移除 `; wv` 标识，替换为标准移动端 Chrome UA，避免 Google / Epic / Steam 第三方 OAuth 登录报 `403 disallowed_useragent`；
* 启用 `CookieManager.getInstance().setAcceptCookie(true)` 与第三方 Cookie 支持，并在页面切换及退出时调用 `CookieManager.getInstance().flush()` 持久化至 App 沙箱。


* **隔离与清理策略**：
* **v1（单账号多平台）**：同进程内共用默认 `CookieManager`，利用各平台独立域名天然隔离；提供“清除该平台登录数据”入口，通过遍历清理指定域名 Cookie 及对应 `WebStorage` 实现；
* **M5（多账号隔离）**：需在 `AndroidManifest.xml` 中为不同账号容器配置独立进程（如 `android:process=":webview_acc_1"`），并在 `Application.onCreate()` 首次初始化 WebView 前调用 `WebView.setDataDirectorySuffix()`。


* **隐私红线**：登录由用户在 WebView 中手动完成（含 2FA），严禁向任何服务器上传密码、Cookie 或 2FA 密钥。

### 3.3 WebView 自动化层

* **串行任务队列（ClaimQueue）**：
* 批量领取时采用串行队列调度，同一时间仅允许一个 WebView 自动化实例运行，强制间隔 **≥2 秒/次**，防止并发抢占焦点或触发平台风控。


* **页面状态机**：
* `LOADING` → `CHECK_LOGIN` → `NEED_LOGIN` / `CHECK_CAPTCHA` → `NEED_CAPTCHA` / `PRODUCT_READY` → `AUTO_CLAIM` → `SUCCESS` / `FAILED` / `NEED_USER`


* **人工接管与恢复**：
* 检测到 hCaptcha、登录失效或跨域支付弹窗时，立即暂停脚本，将 WebView 切至前台并弹出 Banner 提示用户手动操作；
* 用户操作完成后，脚本持续监听商品页或完成页就绪信号，自动恢复后续流程。


* **DOM 穿透与事件模拟**：
* 注入脚本需支持遍历同源 `iframe`（应对 Epic 结算弹窗嵌套）；
* 模拟点击动作需依次派发完整事件链（`pointerdown` → `mousedown` → `mouseup` → `click`），确保触发 React/Next.js 等现代前端框架的合成事件；
* 每一步基于 `MutationObserver` 或轮询等待目标元素，设置明确超时（如 10 秒）与最大重试次数（如 2 次），失败安全降级进入 `NEED_USER`。



### 3.4 平台自动化策略

| 平台 | 自动化策略 |
| --- | --- |
| Steam | **统一入库通道**：无论是 `-100%` 限时 0 元还是即将转付费的 F2P 游戏（均标记为 `free_type: "keep"`），在已登录 WebView 中统一向 `[https://store.steampowered.com/checkout/addfreelicense](https://store.steampowered.com/checkout/addfreelicense)` 发送 POST（携带 `sessionid` 与 `subid`）；控制频率（≥2 秒/次），不支持免费周末试玩入库 |
| Epic | 打开免费游戏页，用户手动过登录与 hCaptcha；检测到商品页“获取”按钮后，注入 JS 依次执行：点击“获取” → 等待加入购物车/订单弹窗 → 点击结算 → 等待 0 元确认页 → 点击确认；遇到跨域验证 iframe 立即切 `NEED_USER` |
| 其他平台 | 第一版仅提供信息聚合与 WebView 打开领取页，不承诺自动领取 |

### 3.5 数据源采集（GitHub Actions）

采集脚本输出统一结构到 `data/freebies.json`：

```json
{
  "id": "steam-123450",
  "platform": "steam",
  "title": "Game Name",
  "url": "https://store.steampowered.com/app/123450/",
  "free_type": "keep",
  "start_at": "2026-11-29T00:00:00Z",
  "end_at": "2026-12-02T18:00:00Z",
  "source": "steam_api",
  "confidence": "high",
  "fetched_at": "2026-11-29T06:00:00Z",
  "extra": {
    "app_id": "123450",
    "sub_id": "987654",
    "original_price": "¥ 68.00",
    "is_f2p_conversion": false
  }
}

```

同步生成轻量版本文件 `data/version.json`：

```json
{
  "hash": "sha256_of_business_items",
  "count": 12,
  "updated_at": "2026-11-29T06:00:00Z"
}

```

**数据源清单与获取方式：**

1. **GamerPower API**（主聚合源）
* 端点：`[https://www.gamerpower.com/api/giveaways](https://www.gamerpower.com/api/giveaways)`
* 无需 Key，频率 ≤4 req/s，需标注来源。


2. **Epic 公共 API**（Epic 一手源）
* 端点：`[https://store-site-backend-static.ak.epicgames.com/freeGamesPromotions](https://store-site-backend-static.ak.epicgames.com/freeGamesPromotions)`
* 筛选 `discountPercentage == 0` 且处于有效促销窗口的项，解析 `productSlug` 与领取窗口。


3. **Steam Store API**（元数据与 `sub_id` 预解析源）
* 端点：`[https://store.steampowered.com/api/appdetails?appids=](https://store.steampowered.com/api/appdetails?appids=)<app_id>&cc=cn&l=schinese`
* **过滤与识别规则**：
* **限时 0 元永久入库**：`price_overview.discount_percent == 100` 且 `final == 0` → 标记 `free_type: "keep"`，提取免费 `packageid` 写入 `extra.sub_id`；
* **F2P 转付费**：不盲扫全站常驻 F2P，仅当 Keylol 线报或 GamerPower 命中且 `is_free == true` 时录入 → 标记 `free_type: "keep"`、`extra.is_f2p_conversion: true`，从 `packages` 数组提取主 `packageid` 写入 `extra.sub_id`；
* **周末试玩（Free Weekend）**：未达到 `-100%` 折扣的限时试玩标记为 `free_type: "limited"`（或直接过滤），禁止触发自动入库。




4. **Keylol 福利放送 RSS**（中文社区与 F2P 转付费核心源）
* RSS：`[https://keylol.com/forum.php?mod=rss&fid=319](https://keylol.com/forum.php?mod=rss&fid=319)`
* 解析标题与链接，以 `tid` 去重；匹配关键词（如 `限免`、`转付费`、`即将收费`、`免费入库`、`Add to Account`），抓取详情页提取 Steam/Epic 链接并调用对应一手 API 补全元数据，低频（≥30 分钟一次）。


5. **SteamDB 策略说明**（不直接爬虫，客户端直达兜底）
* **严禁在 GitHub Actions 中直接抓取 `steamdb.info**`（Cloudflare Turnstile 防护极强且违反其 ToS）；
* 数据覆盖依赖上游搬运源（Keylol 论坛与 GamerPower 通常在 SteamDB 更新后 10–30 分钟内同步），同时在 Android 客户端提供 WebView 直达入口由用户真实设备访问。


6. **GOG DB**（GOG 数据源）
* 下载 `/data` 目录下的 JSON dump 或 SQLite 索引，避免频繁请求小文件。


7. **itch.io API / RSS**（itch.io 源）
* 使用官方 REST API（免费 API Key）或页面 RSS（URL + `.xml`），过滤 `price=free`。


8. **Fanatical 免费游戏**（通过 ITAD）
* 调用 ITAD Giveaways 端点筛选 Fanatical 条目，辅以 `[https://www.fanatical.com/api/blog-feed](https://www.fanatical.com/api/blog-feed)` 低频交叉验证。


9. **IndieGala & Ubisoft**（页面解析）
* 低频抓取 `[https://freebies.indiegala.com](https://freebies.indiegala.com)` 与 `[https://ubisoft.com/games/free](https://ubisoft.com/games/free)`，第一版仅信息聚合。



**采集与合并规则：**

* 每个源独立超时、重试、降级，单源异常不阻塞整体流程；
* **去重优先级**：优先使用 `platform + 平台唯一ID`（如 `steam-123450`、`epic-slug`）去重；无 ID 时将标题转小写、剔除标点及常见后缀（`edition`, `goty`, `remastered`, `free`, `dlc`, `soundtrack`）后匹配；
* **多源字段覆盖优先级**：一手官方 API（`epic_api` / `steam_api`） > 聚合 API（`gamerpower` / `itad`） > 社区源（`keylol`）；
* **Git 提交降噪**：GitHub Actions 在提交前比对业务字段哈希（忽略 `fetched_at`），仅当条目新增、变更或过期移除时才执行 `git commit` 与 `git push`。

---

## 4. App 核心流程

### 4.1 Steam 自动入库流程（含限免与 F2P 转付费）

1. 用户点击列表项的“一键入库”（或加入批量领取队列）；
2. WebView 加载 `[https://store.steampowered.com/account/](https://store.steampowered.com/account/)` 校验登录态并从 `document.cookie` 提取 `sessionid`；若未登录 → 进入 `NEED_LOGIN` 提示用户手动登录；
3. 读取 `freebies.json` 中的 `extra.sub_id`；**若 `sub_id` 为空（如部分特殊 F2P 游戏），WebView 自动加载游戏商店页，注入正则 `AddFreeLicense\(\s*(\d+)\s*\)` 从页面源码提取 `subid` 作为兜底**；
4. 注入 JS 发起请求：
```javascript
fetch('https://store.steampowered.com/checkout/addfreelicense', {
  method: 'POST',
  headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
  body: 'sessionid=' + encodeURIComponent(sessionid) + '&subid=' + encodeURIComponent(subid)
})

```


5. 校验响应状态，成功后更新本地 Room 状态为 `CLAIMED` 并提示入库成功；失败则按退避策略重试，超限后进入 `NEED_USER` 跳转商店页由用户手动点击“添加到库”。

### 4.2 Epic 辅助领取流程

1. 用户从列表点击 Epic 免费游戏 → WebView 加载领取页；
2. 注入检测脚本识别登录态与页面元素；
3. 若未登录 → 切前台提示用户手动登录；若出现 hCaptcha → 切前台提示用户手动完成验证；
4. 验证通过后，脚本检测到商品详情页“获取”按钮就绪；
5. 自动执行事件派发点击：“获取” → 等待加入购物车/订单弹窗 → 点击结算 → 等待 0 元确认页 → 点击确认；
6. 每一步由 `MutationObserver` 监听，超时或遇到跨域验证弹窗 → 切换为 `NEED_USER` 交由用户手动完成；
7. 检测到成功提示页后，更新本地状态为 `CLAIMED` 并提示领取成功。

---

## 5. 安全与合规要求（必须实现）

* 用户平台密码、Cookie、2FA 密钥**不得离开设备**；App 不提供“服务器代登录”；
* 首次使用自动化功能前，弹出明确风险提示弹窗（说明自动化可能违反平台服务条款，账号风险自负），用户确认后方可启用；
* 不做假入库：不修改客户端、不伪造 Manifest、不使用第三方注入工具；
* 产品文案与 UI 严禁宣称“全自动免验证”；
* 数据条目保留原始来源链接，尊重原站版权。

---

## 6. 仓库结构

```
/
├─ README.md
├─ docs/
│  ├─ 开发规格说明书.md   （本文档）
│  ├─ 数据源说明.md
│  └─ 风险与合规.md
├─ data/
│  ├─ freebies.json
│  └─ version.json
├─ scripts/
│  ├─ collect.py
│  └─ sources/           （各数据源独立模块）
├─ .github/workflows/
│  └─ update-freebies.yml
└─ app/                  （Android 源码）
   ├─ build.gradle.kts
   └─ src/main/java/...

```

---

## 7. 开发里程碑（供 AI 分阶段实现）

**M1：数据采集与仓库**

* 实现 `collect.py` 及模块化数据源（GamerPower、Epic API、Steam API 元数据解析、Keylol RSS、ITAD）；
* 输出 `freebies.json` 与 `version.json`；
* 配置带互斥锁与 Diff 降噪的 GitHub Actions 工作流。

**M2：Android App 基础**

* 实现 `version.json` 增量检查与主备 CDN 降级拉取；
* Room 数据库缓存与 `claim_status` 本地状态管理；
* 列表筛选、排序、详情跳转、本地通知及 SteamDB WebView 手动直达入口。

**M3：WebView 登录与 Steam 统一入库**

* WebView UA 伪装与 Cookie 持久化；
* Steam 登录态与 `sessionid` 提取；
* `addfreelicense` 串行队列调用 + 页面 `AddFreeLicense(subid)` 正则兜底提取。

**M4：Epic 辅助领取**

* Epic 页面状态机与跨同源 `iframe` 监听；
* hCaptcha 检测与人工暂停恢复；
* 完整事件链模拟点击与 `NEED_USER` 超时兜底。

**M5：扩展与打磨**

* 增加 GOG/itch/IndieGala/Ubisoft 信息源；
* 基于独立进程与 `setDataDirectorySuffix` 的多账号隔离；
* 本地错误日志诊断导出。

---

## 8. 给 AI 开发者的实现指令

1. **分阶段交付**：优先实现 M1 和 M2，确保数据链路与 App 基础展示闭环可用后再进入自动化阶段；
2. **安全失败原则**：所有网络请求和 WebView 脚本必须具备超时、重试与降级机制；元素找不到或遇到未知弹窗时立即进入 `NEED_USER`，严禁盲目点击；
3. **WebView 环境规范**：初始化 WebView 时必须移除默认 UA 中的 `; wv` 标识；v1 版本同进程共用 `CookieManager` 并按域名清理数据，多进程隔离留待 M5 实现；
4. **跨 iframe 与事件派发**：自动化点击需依次派发 `pointerdown`、`mousedown`、`mouseup`、`click` 事件链，并支持遍历同源 `iframe`；遇到跨域验证 iframe 立即切至 `NEED_USER`；
5. **Steam 双重 `sub_id` 保障**：采集端优先通过 Steam `appdetails` API 预解析 `sub_id` 写入 `extra`；客户端在 `sub_id` 缺失时，必须加载商店页并通过正则 `AddFreeLicense\(\s*(\d+)\s*\)` 兜底提取，支持 `-100%` 限免与即将转付费的 F2P 统一入库；
6. **反爬边界遵守**：采集脚本不得包含针对 `steamdb.info` 的直连爬虫代码，SteamDB 仅作为客户端 WebView 内的用户手动浏览直达链接提供；
7. **合规与零硬编码**：代码中严禁包含任何硬编码凭证或绕过验证码的逻辑；所有自动化入口前必须挂载风险提示确认弹窗。

---