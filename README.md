<h1 align="center">影视车</h1>

<p align="center">
  <strong>影视、短剧、直播、Emby、六平台音乐，一壳全包。</strong><br>
  基于 Koreplay 二次开发的 Android 媒体播放器，内部专用。
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-238636" alt="Android 8.0 及以上">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-2F45FF" alt="Kotlin 与 Jetpack Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-AGPL--3.0-6842C2" alt="AGPL-3.0"></a>
</p>

<p align="center">
  <a href="https://yingshiche.pages.dev/"><strong>影视车官网</strong></a> ·
  <a href="https://github.com/zhaozhang568-dotcom/Koreplay/releases/latest"><strong>下载最新版</strong></a> ·
  <a href="#快速开始">快速开始</a> ·
  <a href="#功能概览">功能概览</a> ·
  <a href="#常见问题">常见问题</a> ·
  <a href="https://github.com/zhaozhang568-dotcom/Koreplay/issues">反馈问题</a>
</p>

> [!IMPORTANT]
> 本软件仅供影视车内部使用，禁止外传。首次打开会收到一封欢迎信，只弹一次，阅后即焚。

## 快速开始

准备一台 **Android 8.0 及以上的 ARM64 手机或平板**。影视车不内置媒体源，也不托管或分发影视及直播内容，请使用你有权使用的接口。

1. **下载安装。** 从[影视车官网](https://yingshiche.pages.dev/)或本仓库 [Releases](https://github.com/zhaozhang568-dotcom/Koreplay/releases/latest) 下载最新正式版 APK 安装。软件内支持在线更新，有新版会提示。
2. **登录。** 打开软件按提示登录，登录后自动生成影视车接口并设为当前使用。接口拉取成功后设置页解锁；拉取不成功设置页锁定，请检查账号资料。
3. **开始看。** 回到首页选站源，打开详情页选集播放。短剧、直播、Emby、音乐都在底部导航里。
4. **装插件（可选）。** 「设置 → 其他 → 插件管理」打开插件市场，已预填影视车插件清单，一键下载安装：

   ```text
   https://yingshiche.pages.dev/plugins.json
   ```

## 功能概览

- **影视与短剧**　分类、搜索、详情选集，短剧分类可手动分配且更新不丢；播放失败自动换站源、自动换播放器（开关默认开）。
- **播放内核**　MPV / IJK / EXO 三内核可切换，日常推荐 MPV，4K 卡顿切 EXO；倍速、画中画、后台听视频、下载缓存。
- **AI 陪看**　播放页机器人陪你看，只聊已播内容不剧透；AI 字幕自动识别并翻译为简体中文，与陪看共用同一 API。
- **AI 修 py**　AI 助手页上传 `.py` 站源文件，AI 修好后自动保存到自定义站源目录并登记。
- **弹幕**　影视车弹幕（支持 LogVar，可填本地 Node.js 自建地址）优先，其次接口自带，再其次下方新建列表第一个；三处都没有不启用。
- **六平台音乐**　酷我 / QQ / 网易云 / 酷狗 / 汽水 / 咪咕集成在壳内，歌词、频谱、本地音乐、离线下载，播放失败自动换音源。
- **Emby**　集成 Emby 客户端，节点测速、代理只对 Emby 流量生效。
- **防杀保活**　视频 / 音乐 / 下载时前台服务保活，对接系统媒体控制，锁屏和通知栏可控制播放；各品牌还需在「设置 → 防杀进程」按三步放行后台。
- **插件市场**　影视车自有插件清单，13 个插件一键下载安装，插件单独更新不用重装本体；卸载的插件重启不会自动装回。
- **赞助榜**　设置里单独页面，名单与官网实时同步。

## 常见问题

**设置页被锁定了？**
接口拉取不成功会锁定设置页，只有退出登录可点。请检查账号资料，改对或网络恢复后会自动解锁，不用重启。

**弹幕不加载？**
先看「设置 → 弹幕」说明里的优先级：影视车弹幕框填写的 → 接口自带 → 下方新建列表第一个。填 LogVar 地址时填根地址，测试连接会真探测。

**后台播放被杀？**
到「设置 → 防杀进程」按三步做：开通知权限、忽略电池优化、按你的品牌开完全后台 / 自启动 / 锁最近任务。

**插件卸载后又回来？**
新版已修复：卸载后重启不再自动装回，也不再提示升级。想恢复从插件市场装回即可。

**怎么更新？**
软件内在线更新，或到[官网](https://yingshiche.pages.dev/) / [Releases](https://github.com/zhaozhang568-dotcom/Koreplay/releases/latest) 下载最新版覆盖安装。

## 开发

本仓库是影视车二开源码，基于 Koreplay（AGPL-3.0）。正式版与 Debug 版经 GitHub Actions 云端编译，产物见 [Releases](https://github.com/zhaozhang568-dotcom/Koreplay/releases)。

## 许可

[AGPL-3.0](LICENSE)。基于 Koreplay 二次开发。

<p align="center">© 2027 尘醉流年 · 影视车</p>
