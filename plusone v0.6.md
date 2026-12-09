# 喜加一助手 App 开发规格说明书

**版本**：v0.6（依据 2026-11-30 的逐轮质询结论重写，替换 v0.5 中被事实推翻的部分）

**目标平台**：Android（Kotlin）

**项目定位**：手机端喜加一信息聚合 + 本地辅助领取工具

**核心原则**：不托管用户凭证、不做假入库、验证码由用户手动完成、所有自动化只在用户本机执行、失败一律降级为「交给用户」。

---

## 0. 与 v0.5 的差异（先读这一节）

| # | v0.5 的写法 | v0.6 的写法 | 为什么改 |
|---|---|---|---|
| 1 | Steam 在 WebView 里注入 `fetch` 打 `/checkout/addfreelicense` | 改为原生 HTTP 打 `POST /freelicense/addfreelicense/{subID}`（`ajax=true`），不加载任何页面 | 老端点跨源 302 后拿不到可读结果；新端点返回 `{"purchaseresultdetail":N}`，能精确判成败 |
| 2 | "`-100%` 限免"与"F2P 转付费"共用同一通道 | **按页面形态分流**：有入库表单 → 原生端点；只有免费卡 → 登录态页面点「添加到库」 | 实测（app 4790710 / 570 / 730）匿名页**没有任何 subid 表单**，两种免费的实际动作不同 |
| 2b | 未考虑「添加到库」按钮 | 新增第二通道：登录态下才渲染的蓝色「添加到库」按钮，点击后按页面反馈判定 | 用户实测登录后该按钮存在；匿名页不渲染，其端点无法离线确证（见 §10） |
| 3 | Epic「模拟点击四步」即主方案，判据是页面元素 | 保留页面流程，但选择器清单**外置为可热更新配置**，判据改为「按钮可见性 + 确认页文案」，跨域 iframe 一律交人工 | Epic 页面改版频繁，硬编码选择器等于写死保质期 |
| 4 | 采集端用 `discountPercentage == 100` 判 Epic 免费 | 改用 `totalPrice.discountPrice == 0` + 促销时间窗 | 实测（Bread and Fred）折扣百分比为 0 但价格已归零，旧判据会漏抓 |
| 5 | 主源 jsDelivr + 降级 raw | 主源 raw.githubusercontent.com + `ETag`，Pages 次之，jsDelivr 只做第三降级 | jsDelivr branch 边缘缓存 12h、浏览器 7d，撑不起「≤2 小时」 |
| 6 | `free_type` 两值（keep / limited） | 五值（keep / limited / key / dlc / unknown），且 only keep+high 才可自动入库 | key 型、DLC、区域限制条目混进 keep 会导致"点了没反应" |
| 7 | 8 个数据源全部进 M1 | M1 只 Steam + Epic + Keylol，其余整体推 M5 | 只有前三个有稳定一手来源；8 源 × 每天 48 轮会把维护成本全压在 Actions 上 |
| 8 | 无手动入口 | 新增「手动逃生舱」：搜索出候选列表 → 直达；粘贴链接直接打开 | 采集必然有盲区，用户需要一个不依赖采集端的入口 |
| 9 | 无配额概念 | 引入预算制：25 包 / 90 分钟，包间 ≥5 秒，触发限流停 90 分钟 | Steam 自身有账号级限额，硬冲只会让整批失败 |
| 10 | 多账号隔离放 M5 且未抽象 | `WebViewSession(containerId)` 从 M1 就抽出 | 否则 M5 不是加功能而是重写 WebView 层 |
| 11 | UA：从默认值里删 `; wv` | 直接 `setUserAgentString()` 设为标准 Chrome UA | 字符串替换在不同 WebView 版本上不可靠 |
| 12 | `NEED_USER` 单一状态 | 拆为 `NEED_LOGIN` / `NEED_CAPTCHA` / `NEED_MANUAL` | 三者恢复动作不同，合并写不出恢复逻辑 |

---

## 1. 项目概述

帮助用户完成三件事：

1. **聚合**：从 Steam、Epic、Keylol 等来源收集当前可免费获取的游戏，标明平台、类型、截止时间、原价；
2. **直达**：一键打开对应领取页；Steam 免费游戏与 Epic 当期免费可直接完成领取；
3. **兜底**：任何自动环节失败或需要人机验证时，把控制权交还用户，并给出明确的下一步。

明确**不做**的事：不代管账号、不代过验证码、不伪造入库、不在服务器上替用户发起任何请求。

---

## 2. 技术栈

| 层 | 选型 | 说明 |
|---|---|---|
| App | Kotlin + Jetpack Compose | 单 Activity + 导航 |
| 网络 | OkHttp + 自建 `WebViewCookieJar` | 复用 WebView 的 Cookie，原生请求不受 CORS 限制 |
| 存储 | Room | 只存条目缓存与本地 `claim_status` |
| 后台 | WorkManager | 最小 15 分钟；轮询周期取 30 分钟 |
| 采集 | Python 3（requests / feedparser） | 只跑在 GitHub Actions |
| CI | GitHub Actions（`concurrency` + Diff 降噪提交） | 每 30 分钟 |
| 数据托管 | GitHub 公开仓库 | raw.githubusercontent.com 为主源 |

---

## 3. 决策记录

证据强度：**强** = 一方实测/源码常量；**中** = 多份二手互证；**弱** = 推测。

| ID | 决策 | 依据 | 强度 |
|---|---|---|---|
| D1 | 自用起步，只发 GitHub Releases APK，不上架商店 | 自动化领取与平台 ToS 冲突，上架只会被迫阉割核心功能 | — |
| D2 | 采集与数据仓库公开，App 源码单独公开仓库 | 公开才有免费 CDN；私有仓库 jsDelivr 不可用 | 强 |
| D3 | 延迟承诺 ≤2 小时，raw + ETag 主源 | 实测：raw 5 分钟 + ETag，Pages 10 分钟，jsDelivr 边缘 12h/浏览器 7d | 强 |
| D4 | `free_type` 五值，only keep+high 可自动入库 | 见 §5.2 | — |
| D5 | Epic 走页面流程，不调内部下单端点 | 后端 `confirm-order` 存在但依赖有效会话 + 结账挑战，稳定性不优于页面且错误不可解释 | 中 |
| D6 | Steam 走原生 `addfreelicense` 端点，不点 DOM | 同一端点按钮背后打的也是它；返回 JSON 可判成败 | 中偏强 |
| D7 | 配额：25 包 / 90 分钟，包间 ≥5 秒 | FreePackages 常量 30/90min（注释写明 "Steam's imposed limit"，插件默认只用 25）；"50/小时"是 2023 年已被作者下修的旧估计 | 中偏强 |
| D8 | 超限返回不是 429，而是 200/500 + `{"error":"You got rate limited..."}` | ASF `ArchiWebHandler` 实现 | 中偏强 |
| D9 | 配额按账号、与调用方式无关 | FreePackages 统计"插件外激活"的 Complimentary license | 中 |
| D10 | 手动入口不落库、不进通知 | 避免"采集端不认识的订阅"这种一致性负担 | — |
| D11 | 过期条目保留 7 天后删除，App 默认隐藏 | 兼顾"我上周漏了什么"与列表长度 | — |
| D12 | Keylol 线报必须回查 `appdetails` 解析出 `sub_id` 才升级为 high | 否则最需要立刻入库的条目反而没有入库按钮 | — |

---

## 4. 功能模块

### 4.1 数据拉取

* 轮询 `data/version.json`：`If-None-Match` 条件请求，`304` 直接结束本轮。
* `200` 且 `hash` 变化 → 拉全量 `data/freebies.json`；`hash` 是业务字段（排除 `fetched_at`）的 sha256。
* 主备顺序：`raw.githubusercontent.com` → GitHub Pages → jsDelivr（仅第三降级，因为它的缓存最久）。
* 失败重试：指数退避 3 次，间隔 2s / 8s / 30s；全失败则沿用本地缓存并在列表顶部提示"数据更新于 X 分钟前"。

### 4.2 列表与手动逃生舱

**列表**：游戏名、平台、`free_type`、截止时间、原价、本地状态；支持平台筛选、按截止时间排序、关键字搜索；`expired` 条目默认隐藏，可通过"已结束"查看（保留 7 天）。

**手动逃生舱**（不依赖采集端，不需要登录态）：

1. 输入游戏名或粘贴链接；
2. 粘贴链接 → 按 URL 原样在 WebView 打开，不做任何 id 反解析（反解析猜错就是打开错的商品页）；
3. 输入名字 → 并行查两个原生搜索：

   * Steam：`GET https://store.steampowered.com/api/storesearch/?term={q}&cc=cn&l=schinese` → 取 `items[]` 的 `id` / `name` / `price.final`（单位：分）/ `tiny_image`；
   * Epic：`POST https://store.epicgames.com/graphql` 的 `Catalog.searchStore`（免登录可用），`keywords` 是**严格子串**匹配，中文与长词组会返回空 —— 因此先按空格取首词、失败则降级；
4. 结果以原生列表呈现，用户点选后进 WebView 打开 `store.steampowered.com/app/{id}/` 或 `store.epicgames.com/zh-CN/p/{offerMappings[0].pageSlug}`；
5. Epic 关键词搜不到结果时，**自动降级**为打开 `store.epicgames.com/zh-CN/browse?q={q}` 搜索页（和主备降级同一套思路）。

**"已在库"角标**（仅 Steam）：

* 进入手动入口前，用原生请求拉一次 `https://store.steampowered.com/dynamicstore/userdata/`（带 Cookie），解析 `rgOwnedApps`，缓存 30 分钟；
* **必须先判登录态**：该接口未登录也返回 200 + 空数组，与"库是空的"同构；判据用 `steamLoginSecure` Cookie 是否存在；
* Epic 侧不给角标：判定需要 launcher Bearer，成本高且不准。

### 4.3 登录态（WebView）

* `setUserAgentString()` 直接设为标准移动端 Chrome UA（不是从默认值里删 `; wv`）。
* `CookieManager` 开启 Cookie 与第三方 Cookie；页面切换与退出时 `flush()`。
* 登录由用户在 WebView 内手动完成（含 2FA），**不读取、不上传任何凭证**。
* 清理：按域名清 Cookie + 清对应 `WebStorage`，不做全量清库。
* 抽象：`WebViewSession(containerId)` 可实例化，v1 只用一个固定 id；M5 加多进程与 `setDataDirectorySuffix()` 时调用方不改。

### 4.4 Steam 直接入库（M3 核心）

**判定登录**：`steamLoginSecure` Cookie 存在。缺失 → `NEED_LOGIN`。

> **404 的语义**：未登录时对**任何** `subID` 发请求都返回 404（实测 `sub/197846`、`sub/298963`、`sub/1`、`sub/999999` 全是 404），与包是否存在无关。ASF 把 404 归为 Timeout，照抄会让"没登录"被当成"超时"重试三次。**404 必须映射为 `NEED_LOGIN`。**

**通道分流（先看页面长什么样，再决定发不发请求）**：

| 页面形态 | 判别依据 | 通道 |
|---|---|---|
| 有入库表单（`-100%` 限免、Free to Keep） | `section id = game_area_purchase_section_add_to_cart_<subid>` 且存在 `form[name^="add_to_cart_"]` | 通道一：原生 `addfreelicense` |
| 只有免费卡（常驻 F2P） | `section id = game_area_purchase_section_free_<appid>`，只有 `#freeGameBtn` → `steam://run` | 通道二：登录态页面**取包号**，再走通道一的请求 |
| 页面异常 / 地区不可见 | 两者都没有 | `NEED_MANUAL` |

**`sub_id` 解析顺序（仅通道一）**：

1. `extra.sub_id`（采集端预解析，见 §6.1）；
2. 原生 GET 商店页（带 Cookie），取 `section#game_area_purchase_section_add_to_cart_<subid>` 内的 `input[name="subid"]`；
3. 失败 → 转通道二；通道二也失败 → `NEED_MANUAL`。

> **禁止**用 `packages[]` 或 `package_groups[0].subs[0]` 当 `sub_id`：实测 Dota 2 / TF2 会指向 "Commercial License"，CS2 页面上唯一可见的 `subid` 是 **$14.99 的 Prime 包**。也**禁止**在整页裸抓 `input[name="subid"]`——DLC 多的页面会抓到原声带的包号（app 570 页面就有 `subid[]=431132`）。

**请求**（原生 OkHttp，带 WebView 的 Cookie）：

```
POST https://store.steampowered.com/freelicense/addfreelicense/{subID}
Content-Type: application/x-www-form-urlencoded
Origin:  https://store.steampowered.com
Referer: https://store.steampowered.com/
Body:    sessionid={sessionid}&ajax=true
```

`sessionid` 从 Cookie 中取；请求直接在原生层发，不加载页面、不受 CORS 限制。

**通道二：登录态页面「发现包号」→ 再走通道一的请求**（仅当 `sub_id` 未知时）

F2P 类条目的包号在匿名侧根本拿不到：实测 `appdetails?appids=4790710` 返回 `packages: []`、`package_groups: []`（`is_free: true`，无 `price_overview`），`packagedetails?packageids=1665331` 匿名查询返回 `success: false`。所以包号只能从**登录态页面**里读出来。

1. 在 `WebViewSession` 内带登录态打开 `https://store.steampowered.com/app/{appid}/?cc=cn&l=schinese`；
2. 等 `#game_area_purchase` 渲染完成（`MutationObserver`，超时 10 秒）；
3. 从购买区节点上提取包号，按优先级：
   * `[data-packageid]` / `[data-subid]` 属性；
   * `onclick` 中 `AddFreeLicense(<数字>)` 形式的数字；
   * `href` / `form action` 中的数字；
4. 拿到包号 → **不点按钮**，直接走通道一的原生 POST（这样能拿到可读 JSON，判定更硬）；
5. 提取不到包号时，才降级为真实点击按钮 + 页面反馈判定；仍不确定 → `/account/licenses` 复核 → 最后 `NEED_MANUAL`。

> 这条通道里页面只是"发现包号的媒介"，不是判定媒介。用户实测该按钮最终调用的就是通道一那个端点（形如 `freelicense/addfreelicense/1665331`），因此不应存在第二套入库语义。

> 平台两类文案不同：`-100%` 限免是「添加至帐号」，常驻免费是「添加到库」。判据一律用 DOM 结构（`section id`、`#freeGameBtn`），**不要用文案**——文案随语言与 A/B 变。

**响应处理**：

| 响应 | 处理 |
|---|---|
| `{"purchaseresultdetail": N}`，N 属成功集合 | `CLAIMED` |
| N 属"已拥有"集合 | `CLAIMED`（幂等，不报错） |
| `{"error":"You got rate limited, try again in an hour."}` | `RATE_LIMITED` → 停止队列 90 分钟，配额视为已满 |
| HTTP 404 | `NEED_LOGIN`（未登录门禁，不是超时、不要重试） |
| 非 JSON（HTML/重定向到登录） | `NEED_LOGIN` |
| 其他 code | `FAILED` + 记录原始 code，超过重试上限转 `NEED_MANUAL` |

> `purchaseresultdetail` 的枚举语义在实现时从 ASF 的 `EPurchaseResultDetail` 生成映射表（**禁止凭记忆写**），至少覆盖：成功、已拥有、限流、其他。

**预算与队列**：

* 滑动窗口 90 分钟内最多 25 次成功请求；包间 ≥5 秒、±1 秒抖动（防同时打点，不是反风控伪装）；
* 超额 → 剩余条目进入后台顺延任务，按窗口自动续，通知"还剩 N 个，约 X 分钟后继续"；
* 命中限流 → 立即停队列 90 分钟，剩余条目顺延，失败请求也计入配额。

**年龄墙**：`cc=CN` 实测直接 200，不触发；若返回 302 到 `/agecheck/` 且条目 `required_age > 0`，用户已确认年龄的前提下补 `birthtime` / `lastagecheckage` Cookie 后重试一次，仍失败即 `NEED_MANUAL`。

### 4.5 Epic 页面流程（M4）

状态机：`LOADING → CHECK_LOGIN → (NEED_LOGIN) → CHECK_PRODUCT → (NEED_CAPTCHA) → AUTO_CLAIM → SUCCESS / FAILED / NEED_MANUAL`

* 打开 `https://store.epicgames.com/zh-CN/p/{slug}`；注入 JS 检测登录态与商品按钮。
* 未登录 → `NEED_LOGIN`；出现 hCaptcha / 跨域验证 iframe → 立即 `NEED_CAPTCHA`，WebView 切前台并挂 Banner，**绝不尝试绕过**。
* 按钮就绪 → 依次执行："获取" → 订单/购物车弹窗 → 结算 → 0 元确认 → 确认下单；每步 `MutationObserver` 等待，超时 10 秒、最多重试 2 次。
* 结算页在 `#webPurchaseContainer` / `#purchase-app` iframe 内，跨域时一律 `NEED_MANUAL`。
* 选择器**外置为配置**（`epic-selectors.json`，可从数据仓库热更新）：优先 `data-testid` / `aria-label`，文案匹配作为兜底，并同时准备 `zh-CN` / `en` 两套文案。
* 成功判据：出现"感谢/已添加到库/收据"文案，或返回商品页后按钮变为"已在库中"。
* Epic **不做批量**；失败时提供"复制剩余清单"，由用户自行决定何时继续。

### 4.6 状态与通知

* 本地 `claim_status`：`UNCLAIMED / CLAIMED / IGNORED`；采集端刷新时保留，已领/已忽略不重复提醒。
* 新条目：**合并为一条**通知，最多列 3 个标题 + "等 N 个"。
* 临期提醒：`end_at` 前 6 小时与前 1 小时各一次（阈值可配）。
* 静默时段 22:00–08:00：期间不推送，合并到 08:00 后发出。

---

## 5. 数据契约

### 5.1 条目

```json
{
  "id": "steam-123450",
  "platform": "steam",
  "title": "Game Name",
  "url": "https://store.steampowered.com/app/123450/",
  "free_type": "keep",
  "status": "active",
  "start_at": "2026-11-29T00:00:00Z",
  "end_at": "2026-12-02T18:00:00Z",
  "source": "steam_api",
  "confidence": "high",
  "fetched_at": "2026-11-29T06:00:00Z",
  "extra": {
    "app_id": "123450",
    "sub_id": "987654",
    "original_price": "¥ 68.00",
    "is_f2p_conversion": false,
    "claim_channel": "api"
  }
}
```

`status`：`active` / `expired`（过期后保留 7 天，之后从文件中删除）。

### 5.2 `free_type`

| 值 | 含义 | 是否可出现自动入库按钮 |
|---|---|---|
| `keep` | 领取后永久保留（含 `-100%` 限免、F2P 转付费） | 仅 `confidence == high` 时出现 |
| `limited` | 限时试玩（免费周末） | 否，只给"前往商店页" |
| `key` | 需要领 key 后自行激活（Fanatical / IndieGala） | 否，只给"前往领取" |
| `dlc` | DLC / OST / 附件 | 否 |
| `unknown` | 未识别 | 否，默认安全侧 |

### 5.3 `confidence`

`high` = 一手 API 解析出可用 `sub_id`；`medium` = 聚合 API 命中但缺 `sub_id`；`low` = 仅社区源。

### 5.4 `version.json`

```json
{ "hash": "sha256_of_business_items", "count": 12, "updated_at": "2026-11-29T06:00:00Z" }
```

`hash` 排除 `fetched_at`，仅当条目新增/变更/过期时才变。

---

## 6. 采集端（M1 范围：Steam / Epic / Keylol）

### 6.1 判据修正（相对 v0.5 的关键改动）

* **Epic**：免费信号 = `totalPrice.discountPrice == 0` **且** 处于 `promotions.promotionalOffers` 的时间窗内；**不要**用 `discountPercentage`。一手源：`https://store-site-backend-static.ak.epicgames.com/freeGamesPromotions?locale=zh-CN&country=CN`。
* **Steam `-100%` 限免**：`price_overview.discount_percent == 100 && final == 0`，`sub_id` 从 `packages[]` 取。
* **Steam F2P 转付费**：不盲扫常驻 F2P；仅在 Keylol / GamerPower 命中且 `is_free == true` 时录入。**`sub_id` 只从带入库表单的页面解析**（见 §4.4 通道分流）：解析得到 → `confidence: high`、`claim_channel: "api"`；解析不到（页面只有免费卡）→ `confidence: medium`、`claim_channel: "page"`（客户端走通道二）；两者都拿不到页面 → `claim_channel: "manual"`，只提醒。
  * 禁止从 `packages[]` / `package_groups[0].subs[0]` 取包号（会指向 Commercial License 或付费 Prime 包）。
* **限时试玩**：未达 `-100%` 的免费周末 → `limited`，禁止进入自动入库集合。
* **Keylol 升级**：`https://keylol.com/forum.php?mod=rss&fid=319` 以 `tid` 去重、关键词匹配后，**回查 `appdetails`**：解析出 `sub_id` 且 `is_free` → 升级 `confidence: high`；解析不出 → 保持 `low`（自然没有入库按钮）。

### 6.2 其他源

GOG DB / itch.io / ITAD（Fanatical）/ IndieGala / Ubisoft 全部推到 M5，数据模型先留字段、不写空实现。

### 6.3 合并与提交

* 每源独立超时（10s）、重试（2 次）、降级，单源异常不阻塞整体；
* 去重：`platform + 平台唯一 ID` 优先；无 ID 时标题小写 + 去标点 + 去 `edition/goty/remastered/free/dlc/soundtrack` 后匹配；
* 字段覆盖优先级：一手 API > 聚合 API > 社区源；
* Actions：`concurrency` 互斥 + 业务字段哈希比对，无变化则不 `commit`。

---

## 7. 安全与合规

* 凭证、Cookie、2FA **不离开设备**；不提供任何"服务器代登录 / 代领取"路径。
* 首次使用自动化前弹出风险确认（说明可能违反平台条款、风险自负），确认后方可启用；自动化入口默认关闭。
* 不修改客户端、不伪造 Manifest、不注入第三方工具；不实现任何验证码绕过。
* 文案禁止"全自动免验证"；失败一律明确告知"需要你操作"。
* 保留原始来源链接与署名。

---

## 8. 里程碑

| 阶段 | 内容 | 完成判据 |
|---|---|---|
| M1 | `collect.py`（Steam / Epic / Keylol）+ `freebies.json` / `version.json` + Actions | 连续 24 小时数据无异常抖动，Diff 降噪生效 |
| M2 | App 骨架：条件请求、CDN 降级、Room、列表/筛选/详情、通知、手动逃生舱 | 断网/弱网下列表可用，来源提示正确 |
| M3 | 登录态 + **Steam 原生入库**（`sub_id` 解析、code 判定、预算制、顺延） | 真机上连续领取 5 个免费游戏全部成功且不触发限流 |
| M4 | Epic 页面流程（状态机、人工接管、选择器外置） | 至少 3 次真实领取成功，失败均落在 `NEED_*` 而非静默失败 |
| M5 | 其余数据源、多账号隔离、日志导出 | — |

---

## 9. 参数默认值

| 参数 | 默认值 |
|---|---|
| 采集周期 | 30 分钟（cron `*/30`） |
| 客户端轮询 | 30 分钟（WorkManager，最小 15） |
| 延迟承诺 | ≤2 小时（UI 显示实际"X 分钟前更新"） |
| Steam 配额预算 | 25 次 / 90 分钟滑动窗口 |
| 包间隔 | 5 秒（±1 秒抖动） |
| 限流冷却 | 90 分钟 |
| 已在库缓存 | 30 分钟 |
| 过期条目保留 | 7 天 |
| Epic 单步超时 / 重试 | 10 秒 / 2 次 |

---

## 10. 待验证清单与已知风险

1. **Steam 真机端到端未验证**：目前只验证了端点与响应形态，未在真实登录态下跑通"入库并确认"。M3 的第一步就是一次真机验证。
2. **F2P 包能否直接产生 license**：需确认 `addfreelicense` 对 F2P 包（Dota 2 / CS2 之类）是否生成 Complimentary license；这决定"F2P 转付费"这一类的价值是否成立。
3. **`purchaseresultdetail` 枚举语义**：必须从 ASF 源码生成映射表，不得凭记忆。
4. **配额数字非官方**：30/90min 来自社区代码常量，历史上被下修过；已按 25 保守取值。
5. **Epic 结账挑战频率**：现有数字来自单项目 CI 案例，不是统计样本，不能当成功率基准。
6. **端点可能加 token**：若 Steam 未来给该端点加前端 token，方案 A 会先坏；DOM 点击路径保留为兜底（这也是不做多套判据的原因）。
7. **`-100%` 的 DOM 形态**：目前无在售样本可实测，按"与付费游戏同表单"处理，M3 验证时确认。
8. **「添加到库」的端点已确认为同一个 `addfreelicense`**（用户实测形如 `freelicense/addfreelicense/1665331`），因此不存在第二套入库语义。**剩下的悬念是"包号从哪读"**：`appdetails` 对 F2P 应用返回空 `packages`（实测 app 4790710），`packagedetails` 匿名查询 `success:false`，所以 `[data-packageid]` / `onclick` / `href` 三种提取方式的具体形态需要在真机上确认一次。
9. **F2P license 不进库表**：F2P 包产生的 Complimentary license 在 `/account/licenses` 可见，但可能不出现在客户端库列表、游戏数也不 +1（FreePackages issue #121 / #126）。**因此"入库成功"的判据只能是 licenses 页，不能是库列表或游戏数**；UI 文案要写清这一点，否则用户会以为失败。
10. **"F2P 转付费保号"无可引用实录**：Valve 只文档化了"付费→免费"，机制上支持保留（license 不带 `NonPermanent` 标记）但零实证。**不得写进产品承诺**，文案只能写"授权已添加"。
11. **F2P 包号难解析**：`appdetails` 不含 `billingtype`；`is_free_license` 连 Commercial License 都为 true。采集端不要尝试"猜"F2P 包号，拿不到表单就走 `claim_channel: "page"`。

---

## 11. 给 AI 开发者的实现指令

1. **先做数据链路**（M1/M2），数据不对时不要开始写自动化。
2. **Steam 有两条入口、一套请求**：无论条目形态，最终都收敛到 `POST /freelicense/addfreelicense/{subID}`。通道一直接拿到 `sub_id`；通道二先登录态加载页面**取包号**，再发同一个请求。禁止在通道二里"点完就算成功"——能读 JSON 就必须读 JSON。
3. **禁止硬编码 Epic 选择器**：全部外置到 `epic-selectors.json`，代码只负责读取与匹配。
4. **一切自动化都必须有超时、重试上限、降级目标**；任何未知状态默认 `NEED_MANUAL`，严禁盲点。
5. **失败要可解释**：每个失败分支都要能说清"为什么失败、用户下一步做什么"，日志里保留原始 code / 状态码。
6. **不要在代码里写死配额数字**：`25 / 90min / 5s` 全部来自配置，便于限流口径变化时热改。
7. **合规文本与开关不可省略**：自动化默认关闭，首次启用必须走风险确认。任何情况下都不得上传 Cookie、sessionid 或密码。
