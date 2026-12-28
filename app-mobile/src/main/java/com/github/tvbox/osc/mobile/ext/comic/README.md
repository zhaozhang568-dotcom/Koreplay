# comic 扩展：漫画阅读

底部导航「漫画」页签 + 书架 + 分类浏览 + 双模式搜索 + 阅读历史 + 条漫/页漫双模式阅读器。作为**扩展插件**实现，宿主页面只改了两处（都是只增不改）。

**漫画源不自带、也不单独配置**：数据来自「设置 → 接口配置」里站名带 `[画]` 标记的站点，走 drpy / TVBox 的一套 JSON 接口（分类 / 列表 / 搜索 / 详情 / 看图）。`[漫]` 是动漫（番剧视频）、`[书]` 是小说，都不收。

## 目录

```
ext/comic/
├── PluginEntry.kt          # 扩展入口：只登记 navTab（不再有源管理页/设置入口）
├── plugin.properties       # 插件名与描述（进签名清单，插件管理页显示）
├── ComicFullscreen.kt      # 阅读器整屏状态（被 NavTab.hideNavigation 读取）
├── data/
│   ├── ComicModels.kt      # 源、条目、章节、进度、阅读模式
│   ├── ComicHttp.kt        # 极简 GET（HttpURLConnection，不引新依赖）
│   ├── ComicRepository.kt  # 唯一出口；图集内存缓存（LRU 24 话）+ 下一话预热
│   ├── ComicStore.kt       # Hawk 持久化：书架、进度、阅读偏好、预加载并发（源列表不落地）
│   └── site/
│       ├── ApiComicSites.kt# 从接口配置里挑 [画] 站点 + 地址归一化
│       └── TvBoxApiSite.kt # drpy 五接口 → 漫画五方法
└── ui/
    ├── ComicKit.kt          # 通用小件：封面、胶囊、卡片、空/错/载入、标题栏
    ├── ComicTabScreen.kt    # tab 内路由：首页 ⇄ 详情 → 阅读器，另有 搜索 / 历史
    ├── ComicHomeScreen.kt   # 左上角源名换源（弹层）/ 右上角搜索·历史 / 书架 / 分类 / 无限滚动
    ├── ComicSourcePicker.kt # 换源弹窗：屏幕居中卡片，搜索框 + 纯站名列表 + 当前项勾选
    ├── ComicSearchScreen.kt # 搜索页：当前源 / 全部源并发，左侧源列表 + 全部聚合
    ├── ComicHistoryScreen.kt# 阅读历史：点一条直接续读上次那话那页
    ├── ComicDetailScreen.kt # 封面信息 + 章节网格（正序/倒序、继续阅读）
    └── ComicReaderScreen.kt # 阅读器：条漫/页漫 + 双指缩放 + 目录 + 阅读设置 + 并发预取
```

## 界面结构

- **首页顶栏**：左边是当前源名（带下拉箭头），点一下弹出 `ComicSourcePicker`（屏幕居中的圆角卡片，只有站名，当前源打勾，不显示接口地址）；右边两个图标——放大镜进搜索页、时钟进阅读历史。
- **搜索页**：顶部输入框 + 两个模式胶囊。
  - `当前源`：只调正在访问的源的 `search` 接口，结果平铺成三列网格。
  - `全部源`：并发调所有漫画源的 `search` 接口；左侧竖排源名（最上面是「全部」并显示各源命中数），右侧显示「全部」聚合结果或选中源的结果，失败/加载中在源名下面标 `失败` / `…`。
- **阅读历史**：原来首页的「继续阅读」区块已移除，所有有进度的漫画在这里列出（封面、书名、第几话第几页、源名、时间），点一条先拉详情再直接跳回上次那话那页，右侧垃圾桶删记录。

## 源从哪来

1. 本体按「设置 → 接口配置」拉取配置，站点进 `ApiConfig.get().getSourceBeanList()`。
2. `ApiComicSites` 过滤：站名含 `[画]` / `[畫]` / `[漫画]`，排除「动漫 / 番剧」，且地址是 http 的 `/api/…`、不是 `do=php`、不是 `/cat/*.js`。
3. 地址归一化：配置里写 `127.0.0.1` 的站点，自动换成接口配置地址所在主机（如 `192.168.1.5`），手机才连得上。
4. 选中源记在 Hawk（`comic_selected_source`），书架/进度/阅读模式同样持久化。

接口对照见仓库根目录 `docs/source-protocol/阅读源协议.md`（漫画 / 小说 / 听书三合一）。
小说、听书模块与本模块共用 `ext/reading` 里的 HTTP、模型、站点筛选、通用 UI 与搜索页。

## 阅读器与加载加速

- **顶栏**：返回 / 书名·话名·页数 / `目录` / `阅读设置`；**底部**：上一话 · `n/N` · 下一话。单击画面显隐控件。
- **目录**：整本书的话数三列网格，当前话高亮，点一下直接跳。
- **阅读设置**：阅读模式（条漫 / 页漫）+ 图片预加载并发（关闭 / 2 / 4 / 6 / 8，默认 4），都落地保存。
- **加速三件套**：
  1. `ComicRepository` 对章节图集做 LRU 内存缓存（最近 24 话），来回翻不重复请求；
  2. 图集到手后在后台按并发数把整话图片灌进 coil 缓存，滚动基本直接出图；
  3. 顺手预热下一话的图集，点「下一话」不再等一次接口；页漫还开了 `beyondViewportPageCount = 2` 预合成。
- 图片解码按屏宽下发（`size(widthPx)`），不按原图全尺寸解码。

## 对宿主的两处改动

| 文件 | 改动 | 兼容性 |
| --- | --- | --- |
| `extension/MobileExtension.kt` | `NavTab` 增加 `hideNavigation: () -> Boolean = { false }` | 只增不改，有默认值，已有调用点不受影响 |
| `ui/MobileRoot.kt` | `showNav` 条件里加 `tab.extension?.hideNavigation?.invoke() != true` | 扩展 tab 可用；内置 tab 的 `extension` 为 null，行为不变 |

另在 `core/.../api/ApiConfig.java` 的 `fetchConfigAsync` 里加了「配置地址带 `user:pass@` 时自动转 `Authorization: Basic`」——drpy-node 的 `/config` 默认要 Basic，`/api/*` 只要 `?pwd=`。

## 构建与验证

```powershell
# 1) debug 包（扩展会自动打进包，无需签名）
.\gradlew.bat :app-mobile:assembleUniversalDebug

# 2) 装到真机后：底部导航应多出「漫画」
# 3) 设置 → 接口配置 填带 [画] 站点的配置，如 http://admin:qqyyds@<电脑IP>:7788/config?healthy=1&pwd=qqyyds
# 4) 漫画 tab → 左上角源名弹出源列表，选中后首页出现分类与内容即通
```

改动扩展后重新编译安装即可，不需要清数据；阅读进度与书架存在 Hawk 里（键前缀 `comic_`）。

## 已知边界

- 只支持「章节 → 图片列表」，不做分镜坐标、翻页方向元数据、整话下载。
- 条漫模式下每张图按「屏宽 × 3 屏高」解码（内存安全优先），极端长图会略微变软；页漫按屏幕 Fit。
- 双指缩放上限 5×，放大后单指拖动改为平移，此时页漫的翻页手势让位。
- 搜索只取第 1 页结果（各源 `search` 接口的第一页），不做分页续加载。
- 站点好不好用取决于它自己的 `.js` 规则：分类/列表/详情/看图任一环节坏掉，就会空白。App 不做兜底抓取。
