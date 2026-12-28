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

- 站点筛选只认标记：漫画 `[画]`、小说 `[书]`、听书 `[听]`；`[漫]` 是动漫，不算。
- 排除 `do=php`、`/cat/` 单文件 JS、`csp_`/`jar`（返回的不是 JSON）。
- 章节 id 客户端内部编码为 `<flag>|||<地址>`，`playRaw()` 负责还原，`chapterAddress()` / `chapterFlag()` 可取单段。
- 三个模块的搜索页、换源弹窗、列表卡片都来自这里，改一处三处同步生效（也就是「三套界面完全一致」的原因）。
