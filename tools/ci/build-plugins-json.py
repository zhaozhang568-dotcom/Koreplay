#!/usr/bin/env python3
"""Generate the Yingshiche plugin market catalog (plugins.json) from built packages.

Scans a directory of .koreplugin files, reads each package manifest, and emits
schemaVersion 1 catalog entries with real download url/size/sha256/guardSha256.
"""
import argparse, hashlib, json, sys, zipfile
from datetime import datetime, timezone
from pathlib import Path

# Market display order and copy. Builtin plugins are also embedded in the host
# APK; the downloadable copies let the market repair/update them separately.
ENTRIES = [
    ("ui", "影视车界面", "界面插件，随本体更新；也可在此单独下载安装修复。"),
    ("media3", "Media3 / Exo 播放器", "Media3 播放器插件，随本体更新；也可在此单独下载安装修复。"),
    ("ijk", "IJK 播放器", "IJK 播放器插件，随本体更新；也可在此单独下载安装修复。"),
    ("node", "Node.js 运行时", "Node.js 运行时插件，随本体更新；也可在此单独下载安装修复。"),
    ("nodeprojects", "Node.js 项目管理器", "导入本地 Node.js 项目，安装 npm 依赖，独立启动、停止和查看实时日志。"),
    ("python", "Python 运行时", "Python 运行时插件，随本体更新；也可在此单独下载安装修复。"),
    ("java", "Java 运行时", "Java 运行时插件，随本体更新；也可在此单独下载安装修复。"),
    ("quickjs", "QuickJS 运行时", "QuickJS 运行时插件，随本体更新；也可在此单独下载安装修复。"),
    ("download", "离线下载", "按剧集和画质缓存视频，支持多任务并发、多线程加速、断点续传、边下边播与空间管理，下载可存公共目录 Movies/Yingshiche。"),
    ("zhuiju", "追剧", "追剧推荐、追更周历、详情页追更与剧评、高级配置。"),
    ("novel", "小说", "小说书架、分类与搜索，仿真翻页与3D书架，支持阅读进度与本机离线下载。需新版影视车宿主（阅读扩展点）；不自带书源，靠接口里[书]开头的站源供书。"),
    ("comic", "漫画", "漫画书架、分类与搜索，支持条漫滚动与页漫翻页两种阅读模式。需新版影视车宿主（阅读扩展点）；不自带源，靠接口里[画]开头的站源供漫。"),
    ("audio", "听书", "听书书架与黑胶播放页，支持后台播放、章节切换与阅读进度。需新版影视车宿主（阅读扩展点）；不自带源，靠接口里[书]开头的听书站源。"),
    ("demo", "计算器 Demo", "通用扩展 SDK 示例：计算器、导航 Tab、设置入口及公开接口演示，自己选择装不装。"),
    ("ssh", "SSH 管理", "多台 SSH 主机管理、交互终端、SFTP 文件浏览传输与编辑、系统资源监控、Docker 容器管理，自己选择装不装。"),
    ("webpages", "网页", "从底部导航浏览网页，支持媒体资源、搜索与播放，自己选择装不装。"),
    ("proxy", "代理", "HTTP/SOCKS5 代理配置管理、连通测试与启用切换，自己选择装不装。"),
]

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dist", required=True)
    parser.add_argument("--base-url", required=True, help="Release download base URL without trailing slash")
    parser.add_argument("--out", required=True)
    args = parser.parse_args()
    dist = Path(args.dist)
    by_id = {}
    for package in sorted(dist.glob("*.koreplugin")):
        with zipfile.ZipFile(package) as archive:
            manifest = json.loads(archive.read("plugin.json"))
        plugin_id = manifest["pluginId"]
        abi = manifest["abis"][0]
        data = package.read_bytes()
        version = {
            "version": manifest["pluginVersion"],
            "abi": abi,
            "url": f"{args.base_url}/{package.name}",
            "size": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
            "notes": "影视车插件包，CI 编译发布；未签包同在发布页可手动安装。",
            "publishedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "minSdk": 26,
        }
        if manifest.get("guardSha256"):
            version["guardSha256"] = manifest["guardSha256"]
        by_id.setdefault(plugin_id, []).append(version)
    entries = []
    for plugin_id, name, description in ENTRIES:
        versions = sorted(by_id.pop(plugin_id, []), key=lambda item: item["abi"])
        if not versions:
            print(f"missing plugin package: {plugin_id}", file=sys.stderr)
            return 1
        entries.append({
            "id": plugin_id, "name": name, "kind": "plugin",
            "description": description, "versions": versions,
        })
    if by_id:
        print(f"unexpected plugin packages: {sorted(by_id)}", file=sys.stderr)
        return 1
    catalog = {
        "schemaVersion": 1,
        "name": "影视车插件市场",
        "description": "影视车自己的插件市场。内嵌插件随本体更新，也可在此单独下载安装修复；离线下载、小说、漫画、听书、SSH 管理、网页、代理、计算器为单独插件，自己选择装不装，一键下载安装。未签插件仍可在插件管理里手动安装。",
        "updatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "mirrors": [{"name": "GH Proxy · com", "prefix": "https://gh-proxy.com/"}],
        "entries": entries,
    }
    Path(args.out).write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {args.out}: {len(entries)} entries")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
