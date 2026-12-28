# ext/novel —— 小说模块

底部导航「小说」tab（`order = 45`）。小说源 = 接口配置里站名带 `[书]` 的站点。

## 目录

```
novel/
├── PluginEntry.kt          # 只登记 navTab「小说」（无设置入口、无源管理页）
├── NovelFullscreen.kt      # 阅读器全屏状态 → NavTab.hideNavigation
├── data/
│   ├── NovelStore.kt       # Hawk：书架、阅读记录、当前源、字号/行距/字体/背景
│   └── NovelRepository.kt  # 列表详情 + 正文解析（novel:// / 网页 / 纯文本）
└── ui/
    ├── NovelTabScreen.kt     # 路由 Home / Detail / Read / Search / History
    ├── NovelHomeScreen.kt    # 左上角换源、右上角搜索+历史、分类、书架、无限滚动
    ├── NovelDetailScreen.kt  # 信息 + 目录（正序/倒序）+ 开始/继续阅读
    ├── NovelReaderScreen.kt  # 整章滚动 + 目录弹窗 + Aa 排版面板
    └── NovelHistoryScreen.kt # 阅读历史，点条目直接续读
```

## 阅读器设置（都落地保存）

| 项 | 范围 | 默认 |
| --- | --- | --- |
| 字号 | 13–34 | 19 |
| 行距 | 1.2–2.4 | 1.7 |
| 字体 | 系统 / 宋体 / 黑体 / 等宽 | 系统 |
| 背景 | 纸黄 / 白纸 / 护眼 / 夜间 | 纸黄 |

## 正文解析

1. `play` 返回 `{"url":"novel://{title,content}"}` → 取 JSON 里的 `title` / `content`；
2. `url` 是网页 → Jsoup 找 `#content` / `#chaptercontent` / `#nr1` / `#booktxt` / `.showtxt` / `.read-content` / `article`，兜底 `body`；
3. 纯文本或带 `<br>` 的片段 → 清洗标签、解 HTML 实体、合并空行。

进度按「章节 + 章节内 0~1000 的比例」记录，重进同一章会等排版完成后滚回原位置。
