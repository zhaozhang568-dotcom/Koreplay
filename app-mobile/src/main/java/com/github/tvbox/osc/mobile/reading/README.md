# ext/reading —— 漫画 / 小说 / 听书共用的底座

这个包**没有 `PluginEntry.kt`**，所以不会被当成独立扩展加载；它只是被 `comic` / `novel` / `audio` 三个包引用。

## 目录

```
reading/
├── data/
│   ├── ReadingHttp.kt      # JDK HttpURLConnection 极简 GET（header、超时、按 contentType charset 解码）
│   ├── ReadingModels.kt    # ReadingSource/Class/Item/Chapter/Detail/Home/PageResult
│   └── site/
│       ├── ReadingSites.kt    # 按站名标记从接口配置筛站 + 回环地址归一化 + 排除不可用形态
│       └── DrpyReadingSite.kt # drpy 五接口（filter/list/search/detail/play）
└── ui/
    ├── ReadingKit.kt          # 封面、分类胶囊、标题、加载/空/错误态、条目卡、换源居中弹窗
    └── ReadingSearchScreen.kt # 通用搜索页：当前源 / 全部源并发 + 左侧源栏（含「全部」聚合）
```

## 关键约定

- 站点识别与归类由 `SpecialSources.kt` 统一控制：自动识别声明为小说/漫画/听书的源或带 `[书]` / `[画]` / `[听]` 标记的站点（排除动漫/番剧），并可在「特殊源归类」手动添加 T4、py/js/jar 爬虫、Node.js、XML/JSON 等全类型站源。
- `DrpyReadingSite.kt` 按站源实际类型自动分派 VPM 推送、Node.js、`type == 3` 爬虫（`ApiConfig.getCSP`）及 T4/T1/T0 HTTP 接口，统一处理筛选参数解码、多线路章节提取与本地代理地址归一化。
- 章节 id 客户端内部编码为 `<flag>|||<地址>`，`playRaw()` 负责还原，`chapterAddress()` / `chapterFlag()` 可取单段。
- 三个模块的搜索页、换源弹窗、列表卡片、3D 书架与下载中心都来自这里，改一处三处同步生效。
