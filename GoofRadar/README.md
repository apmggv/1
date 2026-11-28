# 捡漏雷达 GoofRadar（Android）

闲鱼 / 转转 / 爱回收 三平台二手捡漏监控 App：24 小时轮询 → 命中即推 → 一键跳原平台下单。

---

## 0. 先拿到 APK（文件夹不能直接装）

手机只认 `.apk`。**源码目录拷到手机里是打不开的**，必须先在电脑或云端编译一次。

| 路线 | 你要准备什么 | 首次耗时 | 适合 |
|---|---|---|---|
| **A. GitHub 云构建（推荐，零安装）** | 只要一个 GitHub 账号 | 5~10 分钟 | 没装过 Android 工具链 |
| B. Android Studio 本地编译 | Android Studio（约 1.2 GB，自带 JDK+SDK） | 30~60 分钟 | 以后要改代码/看日志 |
| C. 纯命令行 | JDK 17 + Android cmdline-tools + Gradle | 20~40 分钟 | 服务器 / CI |

### 路线 A：GitHub 云构建（最省事，不用装任何东西）

1. github.com → New repository（Private 也可以）
2. 把 `GoofRadar` 里的**全部内容**上传上去，注意 `.github` 这个隐藏目录也要一起（它带着打包脚本）
3. 仓库 → **Actions** → 左侧 `Build APK` → 右侧 `Run workflow`
4. 等 3~6 分钟 → 点进这次运行 → 页面底部 **Artifacts** → 下载 `goofradar-debug-apk`
5. 解压得到 `app-debug.apk` → 传到手机（微信文件传输 / 数据线 / 网盘）→ 点开安装，允许「未知来源」

打包脚本已写好：`.github/workflows/build-apk.yml`，不用改。

### 路线 B：Android Studio

Android Studio → Open → 选 `GoofRadar` 目录 → 等 Gradle Sync（会自己下 34 的 SDK）→ Run 直接装到手机。
产物在 `app/build/outputs/apk/debug/app-debug.apk`。

### 路线 C：命令行

见下面第 3 节，或直接跑 `.\build.ps1`（会先检查 JDK / SDK）。

### 装到手机后第一次打开，还差这 4 步

1. 允许**通知权限**（Android 13+ 不给就收不到推送）
2. 主界面填关键词 → 点「立即扫描」，跑通一次（第一次只建基线，不推送）
3. 想要更快更准：设置页填闲鱼 Cookie（含 `_m_h5_tk`），或直接切远程模式
4. 菜单「开始雷达」→ 弹后台保活引导时全部允许

---

## 1. 功能对照

| 需求 | 实现位置 |
|---|---|
| 24h 轮询、上新立刻推送 | `service/RadarService.kt`（前台服务 + 协程循环，间隔可配 30s~3600s）+ `core/Notify.kt` |
| 自动翻译标题 | `core/Translator.kt`（Google gtx 主通道 / MyMemory 备用，本地缓存） |
| 货币换算 | `core/FxRates.kt`（open.er-api.com 全量汇率，缓存 6h） |
| 去重 | `data/Store.kt`（平台+商品ID 指纹，LRU 6000 条） |
| 高级关键词筛选 | `core/Filters.kt`（OR/AND 关键词、排除词、价格区间、卖家地区、只看拍卖） |
| 拍卖倒计时提醒 | `core/Reminders.kt`（AlarmManager 精确闹钟 + `AuctionAlarmReceiver`） |
| 直接跳原平台下单 | `net/Links.kt`（deeplink 优先，Web 回落，支持 `fleamarket://` / `zhuanzhuan://`） |
| 三平台实时轮询 | `core/PlatformAdapter.kt` + `net/*Api.kt` + `net/WebViewScraper.kt` |

---

## 2. 采集层：为什么是三条通道

三个平台都没有给第三方的公开搜索 API，所以采集做成**可降级的三通道**，一条挂了自动走下一层：

```
┌──────────────┐   remoteUrl 已配置？  ┌──────────────────────┐
│  RadarEngine │ ──────── yes ───────► │ PC 采集服务(远程模式) │  ← 推荐 24h 挂机
└──────┬───────┘                       └──────────────────────┘
       │ no
       ▼
┌──────────────────────┐   有 Cookie   ┌──────────────────────┐
│ 平台适配器 Adapter   │ ──── yes ───► │ 接口直连 mtop / H5 API│
└──────┬───────────────┘               └──────────────────────┘
       │ 失败或空结果
       ▼
┌────────────────────────────────────────────────────────────┐
│ WebView 通道：加载平台自己的 H5 搜索页，让页面 JS 自己签名   │
│ 再从 DOM 里抽卡片（价格/标题/链接/剩余时间）                 │
└────────────────────────────────────────────────────────────┘
```

* **远程模式（最稳）**：`collector/server.py` 跑在电脑/小主机/NAS 上，手机只拉 JSON。手机省电、不被后台杀、Cookie 只存一处。设置页填 `http://<电脑IP>:8899` 即可。
* **接口直连**：闲鱼 `mtop.taobao.idlemtopsearch.pc.search`，`sign = md5(token&t&appKey&data)`，token 取自 Cookie 的 `_m_h5_tk`。需要登录态 Cookie。
* **WebView 通道**：不需要逆向签名，平台前端改版时反而最抗打，代价是慢、耗电。

---

## 3. 编译

工程是标准 Gradle Kotlin DSL 项目，`minSdk 24 / targetSdk 34 / AGP 8.5.2 / Kotlin 1.9.24`。

**方式 A（推荐）**：Android Studio 打开 `GoofRadar/` 目录 → 等 Gradle Sync → Run。

**方式 B（命令行）**：

```powershell
# 前置：JDK 17 + Android SDK（platform 34 + build-tools 34.x）
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"

cd GoofRadar
# 首次没有 wrapper jar，用本机 gradle 生成一次
gradle wrapper --gradle-version 8.7
.\gradlew.bat assembleDebug
# 产物：app\build\outputs\apk\debug\app-debug.apk
```

或直接跑仓库里的 `.\build.ps1`（会先检查 JDK / SDK 再调用 wrapper）。

---

## 4. 上手 5 步

1. 装 App，授予**通知权限**（Android 13+ 必须）。
2. 设置页 → 填关键词（空格分隔 = 任意命中），例如 `iphone13 256g`，排除词填 `屏幕 换 维修 有锁`。
3. 需要精确抓取就填 **闲鱼 Cookie**：电脑 Chrome 打开 `goofish.com` 登录 → F12 → Network → 任一 `h5api.m.goofish.com` 请求 → 复制整条 `Cookie`（含 `_m_h5_tk`）。
4. 回主界面点「立即扫描」跑一次。**首次是基线**：只记录不推送，避免一次炸 200 条通知。
5. 点右上角菜单「开始雷达」。会弹后台保活引导，务必允许。

---

## 4.5 远程模式（推荐长期挂机）

```powershell
cd collector
copy config.example.json config.json
# 编辑 config.json，把 xianyu_cookie 填上（可选，不填会走 H5 兜底）
python selftest.py          # 自检：签名 / mtop 解析 / 通用兜底 / H5 解析
python server.py --port 8899

# 另开一个窗口验证
curl "http://127.0.0.1:8899/api/search?platform=xianyu&keyword=iphone13&page=1"
```

App 设置页 → 「远程采集服务地址」填 `http://<电脑局域网IP>:8899`，保存后重启雷达。
之后手机只收 JSON + 推送，抓取与 Cookie 全在电脑上。

手机与电脑不在同一网段时，用 frp / tailscale 之类打洞，别直接把端口暴露公网。

---

## 5. 国产 ROM 保活清单

App 只能申请，能不能活看系统：

1. 设置 → 电池 → 关闭「电池优化 / 省电策略」对捡漏雷达的限制（App 内已加跳转按钮）。
2. 小米：应用管理 → 捡漏雷达 → 省电策略「无限制」+ 允许自启动 + 后台弹出界面。
3. 华为/荣耀：应用启动管理 → 手动管理，三个开关全开。
4. OPPO/vivo：允许自启动 + 允许后台运行 + 锁定最近任务。
5. 长期挂机建议走**远程模式**：手机只收推送，抓取交给 PC。

---

## 6. 轮询频率与风控

* 默认 60s。低于 30s 会被强制拉到 30s（平台侧也扛不住）。
* 每个「关键词 × 平台」是一组请求，关键词多了请调大间隔：`总请求/轮 ≈ 关键词数 × 平台数`。
* 高频请求会触发平台限流/滑块，表现为返回空结果或 `令牌为空`。应对：
  * 填真实登录 Cookie；
  * 官方 App 与采集器不要共用同一账号；
  * 采集服务挂代理（`collector/config.json` 的 `proxy`）；
  * 间隔抖动是内置的（每轮随机 0~5s 的排队误差），不要自己再去掉。
* 出现 `风控校验失败` 时先停 10 分钟再开。

---

## 7. 改版维护点（平台一改就改这几处）

| 症状 | 改哪里 |
|---|---|
| 某平台直连返回空/报错 | `net/ItemMapper.kt` 的字段别名表（`TITLE/PRICE/ID/IMAGE/REGION`） |
| WebView 抓不到卡片 | `net/WebViewScraper.kt` 的 `selectors()`，换 DOM 选择器 |
| 转转/爱回收接口变了 | `net/GenericJsonApi.kt` 的 `ENDPOINTS` 常量 |
| 闲鱼签名算法变了 | `net/XianyuApi.kt`（`APP_KEY` / `API` / `sign()`） |
| 远程服务解析不出 | `collector/server.py` 的 `ALIAS` 表 |
| 详情页跳转不对 | `net/Links.kt` |

`ItemMapper` 用的是「深度遍历 + 别名打分」，平台加字段不用改代码；只有改字段名才需要动别名表。

---

## 8. 目录

```
GoofRadar/
├─ app/src/main/java/com/yg/goofradar/
│  ├─ App.kt
│  ├─ model/        Listing.kt  RadarSettings.kt
│  ├─ data/         Store.kt                     # 设置/去重/缓存/翻译/汇率
│  ├─ net/          Http.kt JsonScan.kt ItemMapper.kt XianyuApi.kt
│  │                GenericJsonApi.kt WebViewScraper.kt RemoteApi.kt Links.kt
│  ├─ core/         RadarEngine.kt PlatformAdapter.kt Filters.kt Dedup(Store)
│  │                Translator.kt FxRates.kt Notify.kt Reminders.kt RadarBus.kt
│  ├─ service/      RadarService.kt              # 前台服务轮询循环
│  ├─ receiver/     BootReceiver AuctionAlarmReceiver ActionReceiver
│  └─ ui/           MainActivity ListingAdapter SettingsActivity
│  └─ res/          布局 / 图标 / 主题 / 通知渠道文案
├─ collector/       server.py  config.example.json   # PC 端采集服务（零依赖）
├─ build.ps1
└─ README.md
```

---

## 9. 数据流

```
RadarService(循环)
   └─ RadarEngine.scan(settings)
        ├─ 并发: Adapters[platform].search(keyword)   ← remote / API / WebView
        ├─ FxRates.apply()        货币 → CNY
        ├─ Filters.match()        关键词/排除/价格/地区/拍卖
        ├─ Store.isSeen()         指纹去重
        ├─ Translator.toZh()      外文标题翻译（≤12条/轮）
        ├─ Reminders.schedule()   拍卖闹钟
        └─ Store.saveCache()      落盘 300 条
   ├─ Notify.postNew(fresh)      本地推送（含汇总 InboxStyle）
   └─ RadarBus.post(event)       UI 实时刷新
```

---

## 10. 已知限制

* 「卖家地区」：平台没返回地区字段时放行，避免漏掉大量结果（`Filters.kt` 里有注释，可改成严格模式）。
* 爱回收以回收估价为主，二手商城列表结构变动最频繁，建议远程模式 + 定期核对 `selectors`。
* 拍卖倒计时依赖平台返回的结束时间；只给出「剩余 X 天 Y 小时」时会按当前时间推算，误差在分钟级。
* 翻译/汇率都是第三方免费接口，被限流时会静默降级（标题保留原文、价格显示原币）。
