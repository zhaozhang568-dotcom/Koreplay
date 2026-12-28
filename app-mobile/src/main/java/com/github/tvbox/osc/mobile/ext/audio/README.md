# ext/audio —— 听书模块

底部导航「听书」tab（`order = 55`）。听书源 = 接口配置里站名带 `[听]` 的站点。

## 目录

```
audio/
├── PluginEntry.kt          # 只登记 navTab「听书」
├── AudioFullscreen.kt      # 播放器全屏 → NavTab.hideNavigation
├── data/
│   ├── AudioStore.kt       # Hawk：书架、收听记录、当前源、倍速
│   └── AudioRepository.kt  # play → 音频直链（兼容 url 数组 / data 包裹 / header）
└── ui/
    ├── AudioTabScreen.kt     # 路由 Home / Detail / Play / Search / History
    ├── AudioHomeScreen.kt    # 左上角换源、右上角搜索+历史、分类、书架、无限滚动
    ├── AudioDetailScreen.kt  # 信息 + 目录（正序/倒序）+ 开始/继续收听
    ├── AudioPlayerScreen.kt  # ExoPlayer 播放器：进度拖动、±15s、上下章、倍速、定时关闭、目录
    └── AudioHistoryScreen.kt # 收听历史，点条目直接续听
```

## 播放器

- 内核 `androidx.media3.exoplayer.ExoPlayer`（与宿主播放器同源，mp3 / m4a / m3u8 都能吃）。
- 播完自动接下一章；每 10 秒落一次进度，退出时再落一次。
- 倍速 0.75 / 1.0 / 1.25 / 1.5 / 1.75 / 2.0，落地保存。
- 定时关闭 15 / 30 / 60 分钟（仅本次会话有效，不持久化）。

## 已知边界

- 只解析了 `header` 字段，暂未注入到 ExoPlayer 的请求头；需要 Referer/Cookie 的站点可能播不了。
- `play` 返回里没有 `url` 时，界面显示接口给的 `msg` / `error` 文案，方便直接定位是哪个 `.js` 的问题。
