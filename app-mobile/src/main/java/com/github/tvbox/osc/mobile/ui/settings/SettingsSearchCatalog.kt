package com.github.tvbox.osc.mobile.ui.settings

import com.github.tvbox.osc.mobile.ui.Page

internal data class SettingsSearchLink(
    val title: String,
    val keywords: String = "",
    val location: SettingsSearchLocation? = SettingsSearchLocation(title),
    val page: Page? = null,
    val path: String? = null,
)

private fun links(vararg titles: String) = titles.map(::SettingsSearchLink)

private fun at(title: String, anchor: String, keywords: String = "") =
    SettingsSearchLink(title, keywords, SettingsSearchLocation(anchor))

private fun onPage(title: String, page: Page, anchor: String? = null, keywords: String = "", path: String? = null) =
    SettingsSearchLink(title, keywords, SettingsSearchLocation(anchor), page, path)

private fun inSection(section: NavSection, vararg titles: String) =
    listOf(SettingsSearchLink(section.label, section.desc, SettingsSearchLocation(null, section.name))) +
        titles.map { SettingsSearchLink(it, location = SettingsSearchLocation(it, section.name), path = section.label) }

private fun inPanel(panel: String, vararg titles: String) =
    titles.map { SettingsSearchLink(it, location = SettingsSearchLocation(it, panel), path = panel) }

internal const val WebDavSearchPanel = "WebDAV 备份与恢复"
internal const val LiveEditorSearchPanel = "直播源编辑"
internal const val DiyPrioritySearchPanel = "规则与优先级"
internal val playbackPrecacheOptions = setOf("预缓存网络", "预缓存量", "无缝衔播")
internal val tmdbWatermarkOptions = setOf("水印位置", "水印大小", "水印深浅")
internal val wallpaperTypeOptions = mapOf(
    "本地图片" to setOf("本地图片", "选择图片"),
    "网络图片" to setOf("网络图片", "图片地址", "预设壁纸"),
    "渐变色" to setOf("渐变色", "渐变方向", "预设渐变"),
)
internal val wallpaperEffectOptions = setOf("壁纸不透明度", "模糊程度", "深色遮罩", "文字颜色")
internal val navigationAdvancedGlassOptions = setOf(
    "折射强度", "边缘厚度感", "边缘折射范围", "色散程度", "表面高光", "光线方向",
    "边缘亮线", "内部阴影", "悬浮阴影", "磨砂颗粒",
)

// 索引使用界面上的功能名称和常用关键词，不读取用户填写的地址、凭据或日志。
internal val settingsSearchLinks = mapOf(
    Page.ApiList to (
        links("新增接口", "添加自定义站源", "批量导入 py/js 站源", "刷新本地 py/js 站源") +
            SettingsSearchLink("恢复已删除的自定义站源", "站源备份 恢复站源") +
            at("编辑或删除接口", "新增接口") +
            at("Node.js 缓存设置", "Node.js 缓存设置", "缓存保留时间 清空缓存")
    ),
    Page.LiveConfig to (
        links("添加直播源") + listOf(
            SettingsSearchLink("节目单 EPG", "直播预告 电视节目单", SettingsSearchLocation("节目单 EPG", LiveEditorSearchPanel)),
            SettingsSearchLink("台标", "频道图标 logo", SettingsSearchLocation("台标", LiveEditorSearchPanel)),
            SettingsSearchLink("直播请求 UA", "User-Agent", SettingsSearchLocation("UA", LiveEditorSearchPanel)),
        )
    ),
    Page.SpecialSources to links("短剧", "小说", "漫画", "听书", "自动归类", "手动归类"),
    Page.TmdbConfig to (
        links("启用 TMDB 集成", "详情页内联播放", "详情页样式二", "自动播放预告片", "自动刮削", "智能匹配片头片尾",
            "失败静默跳过", "播放水印", "Access Token", "MDBList API Key", "API 代理", "图片代理", "保存配置", "清除配置") +
            tmdbWatermarkOptions.map { SettingsSearchLink(it) } +
            onPage("站源匹配管理", Page.TmdbSourceMatch, keywords = "站源 TMDB 匹配") +
            onPage("匹配失败提示", Page.TmdbSourceMatch, "匹配失败提示", path = "站源匹配管理")
    ),
    Page.PlaybackSetting to (
        listOf(
            SettingsSearchLink("播放器界面", "经典 影院 播放控件"),
            SettingsSearchLink("Exo 渲染方式", "SurfaceView TextureView"),
            SettingsSearchLink("点播默认内核", "播放器 IJK EXO Media3"),
            SettingsSearchLink("默认画面比例", "缩放 拉伸 裁剪"),
            SettingsSearchLink("自动画中画", "PIP 悬浮小窗"),
            SettingsSearchLink("后台播放", "锁屏 退到后台 通知栏"),
            SettingsSearchLink("快进快退步长", "快进秒数 快退秒数"),
            SettingsSearchLink("长按倍速", "长按加速 播放速度"),
            SettingsSearchLink("站源健康排序", "站源评分 测速 健康度"),
            SettingsSearchLink("清除站源健康数据", "重置健康度 站源打分"),
            SettingsSearchLink("播放失败自动换源", "自动换源 失败换源 续播"),
            SettingsSearchLink("自动换源等待时间", "换源超时 等待秒数 仅报错换源"),
            onPage("集号匹配规则", Page.EpisodeRuleSetting, keywords = "集名 正则 弹幕匹配"),
            onPage("自定义规则", Page.EpisodeRuleSetting, "自定义规则", "正则", "集号匹配规则"),
            onPage("预制规则", Page.EpisodeRuleSetting, "预制规则", path = "集号匹配规则"),
            onPage("自动兜底", Page.EpisodeRuleSetting, "自动兜底", path = "集号匹配规则"),
            at("恢复默认播放设置", "恢复默认"),
        ) + links(
            "IJK 解码方式", "EXO 视频解码", "Dolby Vision 输出", "FFmpeg 音频解码优先", "缓冲策略", "跨区域小窗",
            "小窗控制按钮", "小窗隐藏弹幕", "与其他应用互斥", "耳机断开时暂停", "跨站源共享播放记录", "清除共享记录",
            "自动播放", "显示播放背景", "自动播放下一集", "下一集预加载", "下一集预缓存", "预缓存网络", "预缓存量",
            "无缝衔播", "记忆播放进度", "记忆播放倍速", "起播自动全屏", "默认全屏方向", "移动网络提醒", "弹幕提示",
            "网盘链接有效性检测", "逐帧弹幕引擎", "双击画面", "左右滑动调节进度", "上下滑动调节亮度和音量",
        )
    ),
    Page.AiSubtitle to links(
        "启用 AI 字幕", "翻译服务", "目标语言", "服务器地址", "API Key", "模型", "测试连接", "原语言", "启用语音识别",
        "识别模型", "识别服务器（可选）", "识别 API Key（可选）", "清除翻译缓存",
    ),
    Page.DanmakuStyleSetting to (
        links("保留彩色弹幕", "粗体", "滚动弹幕", "顶部弹幕", "底部弹幕", "逆向弹幕", "壳子弹幕地址", "LogVar 弹幕地址",
            "启用特效弹幕", "特效密度", "爱心跳动", "臻彩流光", "樱花飘落", "主演徽章", "CP 糖果", "剑匣流光") +
            listOf(
                at("弹幕配色", "配色", "色池 纯色 渐变"),
                SettingsSearchLink("随机色池"),
                SettingsSearchLink("渐变色池"),
                at("弹幕字体", "字体", "导入字体 TTF OTF"),
                at("弹幕描边", "描边样式", "边框 轮廓"),
                at("恢复默认外观", "恢复默认"),
            )
    ),
    Page.ThemeSetting to (
        listOf(
            SettingsSearchLink("外观模式", "深色模式 暗黑模式 夜间模式 浅色模式 跟随系统"),
            SettingsSearchLink("强调色", "主题颜色 自定义强调色"),
            SettingsSearchLink("字体大小", "字号 全局字号 缩放"),
            at("恢复默认外观", "恢复默认"),
        ) + links(
            "个性化启动页", "平时启动图", "预览平时启动页", "节日启动页", "预览元旦启动页", "预览小年启动页", "预览除夕启动页", "预览春节启动页", "预览元宵启动页", "预览清明启动页", "预览五一启动页", "预览端午启动页", "预览七夕启动页", "预览中秋启动页", "预览国庆启动页", "预览重阳启动页", "预览冬至启动页", "预览圣诞启动页", "界面风格", "深色底色", "跟随系统壁纸取色", "最近自定义", "背景染色", "染色强度", "卡片圆角", "详情页标题字体大小",
            "首页分类项间距", "筛选项间距", "界面切换动画", "触感反馈", "保留模块品牌色", "导出主题代码", "导入主题代码",
        )
    ),
    Page.RfwTheme to listOf(
        SettingsSearchLink("规则与优先级", "生效规则", SettingsSearchLocation(null, DiyPrioritySearchPanel)),
        at("新建主题", "新建或导入"),
        at("导入主题", "新建或导入", "文件 剪贴板"),
        SettingsSearchLink("组件编辑", "源码编辑 主题预览 导出主题 编辑首页主题", location = null),
    ),
    Page.NavigationSetting to (
        links("独立自定义导航", "首页推送入口", "顶部按钮", "边缘悬浮", "重置悬浮位置") +
            at("快速套用", "快速套用", "导航预设 经典 现代 玻璃") +
            inSection(NavSection.ITEMS, "启动页面", "恢复排序") +
            listOf("导航项目排序", "隐藏导航项目", "编辑导航图标").map {
                SettingsSearchLink(it, location = SettingsSearchLocation(NavSection.ITEMS.label, NavSection.ITEMS.name), path = NavSection.ITEMS.label)
            } +
            inSection(NavSection.LAYOUT, "导航外形", "对齐方式", "横屏与大屏", "侧栏放在右侧", "栏高", "项目间距", "主栏按钮数", "左右留白",
                "底部悬浮距离", "可用宽度占比", "大屏最大宽度", "圆角", "侧栏宽度", "快捷操作") +
            inSection(NavSection.ICONS, "文字显示", "图标风格", "图标大小", "文字大小", "图文间距", "图标与文字横排", "选中项展开",
                "选中文字加粗", "选中效果", "选中背景浓度", "选中背景内缩", "选中背景描边") +
            inSection(NavSection.COLORS, "配色方式", "自动增强对比", "玻璃与背景底色", "渐变结束色", "选中图标", "普通图标", "选中文字",
                "普通文字", "选中背景", "外轮廓描边", "描边粗细", "渐变方向") +
            inSection(NavSection.GLASS, "背景材质", "玻璃方案", "深色沿用浅色参数", "快速调配", "通透度", "磨砂程度", "染色强度", "展开高级光影",
                "折射强度", "边缘厚度感", "边缘折射范围", "色散程度", "表面高光", "光线方向", "边缘亮线", "内部阴影", "悬浮阴影", "磨砂颗粒") +
            inSection(NavSection.ACTIONS, "切换动画", "图标轻微缩放", "导航触感反馈", "沿底栏滑动切换", "滚动时自动收起", "再次点击返回顶部") +
            inSection(NavSection.SAVED, "我的预设", "保存为我的预设", "复制导航方案", "导入导航方案", "撤销本次修改", "恢复导航默认值")
    ),
    Page.WallpaperSetting to (
        links("启用壁纸背景", "沉浸式详情", "历史壁纸", "壁纸来源") +
            wallpaperTypeOptions.values.flatten().map { SettingsSearchLink(it) } +
            wallpaperEffectOptions.map { SettingsSearchLink(it) } +
            onPage("壁纸库", Page.WallpaperLibrary, keywords = "在线壁纸 精选 AI 绘画 电脑壁纸") +
            at("重置壁纸设置", "重置")
    ),
    Page.BackupSync to (
        links("备份到本机文件", "从本机文件恢复") +
            inPanel(WebDavSearchPanel, WebDavSearchPanel, "WebDAV 目录地址", "用户名", "密码 / 应用专用密码",
                "测试连接", "上传备份", "下载恢复", "自动备份", "备份间隔", "保存自动备份设置")
    ),
    Page.CacheManage to links(
        "重新扫描", "智能清理", "自选清理", "首页秒开", "自动维护", "TMDB 资料保鲜期", "图片缓存上限",
    ) + listOf(
        at("图片缓存", "图片", "海报 剧照 头像 图标"),
        at("TMDB 资料缓存", "TMDB 资料"),
        at("爬虫包缓存", "爬虫包", "脚本缓存 站源包缓存"),
        at("首页快照缓存", "首页快照"),
        at("网络请求缓存", "网络请求"),
        at("临时文件缓存", "临时文件"),
        at("Node 接口数据", "Node 接口数据", "Node.js 缓存"),
    ),
    Page.LogSettings to (
        links("崩溃日志", "记录详细运行日志", "运行日志", "悬浮窗实时日志", "清空全部日志") +
            SettingsSearchLink("导出全部日志", "分享日志 保存日志 下载日志")
    ),
)
