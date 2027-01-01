# 影视车 · 手机版

**影视、短剧、直播、Emby、六平台音乐、小说、漫画、听书，一壳全包。**

影视车手机/平板版，内部专用。电视请用 [影视车 TV 版](https://github.com/zhaozhang568-dotcom/yingshiche-tv)（32/64 双包），两端独立更新、扫码同步配置。

Android 8.0+ · ARM64 · Kotlin / Jetpack Compose · [AGPL-3.0](LICENSE)

[**影视车官网**](https://yingshiche.pages.dev/) · [**下载最新版**](https://github.com/zhaozhang568-dotcom/yingshiche-mobile/releases/latest) · [TV 版](https://github.com/zhaozhang568-dotcom/yingshiche-tv)

> [!IMPORTANT]
> 本软件仅供影视车内部使用，禁止外传。首次打开会收到一封欢迎信，只弹一次，阅后即焚。

## 快速开始

准备一台 **Android 8.0 及以上的 ARM64 手机或平板**（32 位老平板装不了）。影视车不内置媒体源，也不托管或分发影视及直播内容，请使用你有权使用的接口。

1. **下载安装。** 从[影视车官网](https://yingshiche.pages.dev/)或本仓库 [Releases](https://github.com/zhaozhang568-dotcom/yingshiche-mobile/releases) 下载最新正式版 APK 安装。软件内支持在线更新，有新版会提示。
2. **登录。** 打开软件按提示登录，登录后自动生成影视车接口并设为当前使用。进设置时会验证一次，验证失败会提示重新登录（断网不会踢，恢复后下次再验）。
3. **开始看。** 回到首页选站源，打开详情页选集播放。短剧、直播、Emby、音乐都在底部导航里；小说、漫画、听书装上阅读插件后也在导航里。
4. **装插件（可选）。** 「设置 → 其他 → 插件管理」打开插件市场，已预填影视车插件清单，一键下载安装：`https://yingshiche.pages.dev/plugins.json`

## 功能概览

- **影视与短剧** 分类、搜索、详情选集，短剧分类可手动分配且更新不丢；播放失败自动换站源、自动换播放器。
- **播放内核** MPV / IJK / EXO 三内核可切换，日常推荐 MPV，4K 卡顿切 EXO；倍速、画中画、后台听视频、下载缓存。
- **站源注入** 本地 `.py` / `.js` 放到 `Yingshiche/peekpro_sources/` 刷新即自动注入当前接口，跨接口保留，更新不丢。
- **AI 陪看 / AI 字幕 / AI 修 py** 播放页机器人陪看不剧透；AI 字幕识别翻译；上传 `.py` 站源 AI 修好自动保存登记。
- **弹幕** 影视车弹幕（支持 LogVar，可填本地地址）优先，其次接口自带，再其次列表第一个。
- **六平台音乐** 酷我 / QQ / 网易云 / 酷狗 / 汽水 / 咪咕，歌词、频谱、本地音乐、离线下载，播放失败自动换音源。
- **Emby** 集成客户端，节点测速、代理只对 Emby 流量生效。
- **防杀保活** 前台服务保活 + 系统媒体控制；各品牌还需在「设置 → 防杀进程」按三步放行后台。
- **小说 / 漫画 / 听书** 阅读插件按需安装，进度本机保存。
- **插件市场** 自有插件清单一键安装，插件单独更新不用重装本体；卸载后重启不会自动装回。
- **赞助荣誉墙** 设置里单独页面，名单与官网实时同步。
- **扫码同步** 手机扫 TV 二维码，同步配置与登录到电视。

## 常见问题

**验证失败被踢回登录？** 账号资料不对或接口拉不到站源时会提示「验证失败，请重新登录」。断网/超时不会踢，检查账号后重新登录即可。

**弹幕不加载？** 优先级：影视车弹幕框填写的 → 接口自带 → 下方新建列表第一个。填 LogVar 地址时填根地址。

**后台播放被杀？** 「设置 → 防杀进程」按三步做：开通知权限、忽略电池优化、按品牌开完全后台 / 自启动 / 锁最近任务。

**怎么更新？** 软件内在线更新，或到[官网](https://yingshiche.pages.dev/) / [Releases](https://github.com/zhaozhang568-dotcom/yingshiche-mobile/releases) 下载最新版覆盖安装，设置、分类、本地源文件都会保留。

## 开发

本仓库是影视车手机版源码。正式版经 GitHub Actions 云端编译，产物见 [Releases](https://github.com/zhaozhang568-dotcom/yingshiche-mobile/releases)。当前正式版 1.8.0。

## 许可

[AGPL-3.0](LICENSE)。

© 2027 尘醉流年 · 影视车
