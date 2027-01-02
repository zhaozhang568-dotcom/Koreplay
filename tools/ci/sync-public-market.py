#!/usr/bin/env python3
"""Synchronize a verified formal Koreplay release to Koreplay-site market/."""
import argparse
import base64
import copy
from datetime import datetime, timezone
import fnmatch
import hashlib
import importlib.util
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

PRODUCT_TAG_RE = re.compile(r"^v[0-9]+\.[0-9]+\.[0-9]+-build\.[1-9][0-9]*$")
ALLOWED_ABIS = ("all", "arm64-v8a", "armeabi-v7a")
MAX_PACKAGE_BYTES = 100 * 1024 * 1024
DOWNLOAD_PATTERNS = (
    "release.json",
    "SHA256SUMS",
    "market-compatibility.json",
    "*.apk",
    "*.koreplugin",
)
TRANSIENT_HTTP_CODES = (408, 429, 500, 502, 503, 504)


def parse_iso8601(timestamp):
    return datetime.fromisoformat(timestamp.replace("Z", "+00:00"))


def sha256_file(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def write_lines(path, items):
    Path(path).write_bytes(("".join(f"{item}\n" for item in items)).encode("utf-8"))


def save_json(path, obj):
    write_lines(path, [json.dumps(obj, ensure_ascii=False, indent=2)])


def check(condition, message):
    if not condition:
        raise ValueError(message)


def select_latest_product_release(releases):
    candidates = [
        rel
        for rel in releases
        if not rel.get("draft")
        and not rel.get("prerelease")
        and rel.get("published_at")
        and PRODUCT_TAG_RE.fullmatch(rel.get("tag_name") or "")
    ]
    candidates.sort(key=lambda rel: parse_iso8601(rel["published_at"]), reverse=True)
    if not candidates:
        raise ValueError("没有找到符合规范的正式产品构建")
    if len(candidates) > 1 and candidates[0]["published_at"] == candidates[1]["published_at"]:
        raise ValueError("最新正式产品构建的发布时间并列，无法唯一确定来源")
    return candidates[0]


def expected_release_inventory(plan):
    changed_plugins = plan.get("changedPlugins") or []
    files = plan.get("files") or []
    changed_host = bool(plan.get("changedHostContent"))
    if not changed_host and not changed_plugins and not files:
        return {}
    expected = {
        f"{p['id']}-{p['abi']}-v{p['version']}.koreplugin": (p["id"], p["version"], p["abi"])
        for p in changed_plugins
    }
    if changed_host:
        version = plan["releaseVersion"]
        expected[f"Koreplay-mobile-universal-v{version}.apk"] = ("host", version, "all")
    actual_names = [PurePosixPath(item).name for item in files]
    check(
        expected and sorted(actual_names) == sorted(expected),
        "release.json 增量清单为空或与 changedHostContent/changedPlugins 不一致",
    )
    check(
        all(re.search(r"\.(apk|koreplugin)$", name) for name in actual_names),
        "增量白名单包含非安装包文件",
    )
    return expected


def allowed_market_paths(plan):
    allowed = {"market/catalog.json", "market/SHA256SUMS"}
    if plan.get("changedHostContent"):
        v = plan["releaseVersion"]
        allowed.add(f"market/packages/host/{v}/all/Koreplay-mobile-universal-v{v}.apk")
    for p in plan.get("changedPlugins") or []:
        allowed.add(f"market/packages/{p['id']}/{p['version']}/{p['abi']}/{p['id']}-{p['abi']}-v{p['version']}.koreplugin")
    return allowed


def validate_staged_market_changes(changed, replaced, deleted, plan):
    allowed = allowed_market_paths(plan)
    bad = [path for path in changed if path not in allowed]
    if bad or replaced or deleted:
        raise ValueError(
            f"出现计划外文件、历史包被修改或删除，停止推送。"
            f"bad={bad} replaced={replaced} deleted={deleted}"
        )


def resolve_tool(build_tools_dir, unix_name, windows_names):
    candidates = [build_tools_dir / unix_name]
    if os.name == "nt":
        candidates = [build_tools_dir / name for name in windows_names] + candidates
    for candidate in candidates:
        if candidate.is_file():
            return candidate
    raise FileNotFoundError(f"在 {build_tools_dir} 中未找到 {unix_name}")


def find_build_tools(explicit=None):
    if explicit:
        path = Path(explicit)
        if path.is_dir():
            return path
        raise FileNotFoundError(f"指定的 Android build-tools 目录不存在：{path}")
    sdk_root = (
        os.environ.get("ANDROID_HOME")
        or os.environ.get("ANDROID_SDK_ROOT")
        or (str(Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk") if os.environ.get("LOCALAPPDATA") else "")
    )
    check(bool(sdk_root), "未设置 ANDROID_HOME/ANDROID_SDK_ROOT 且未传入 --build-tools")
    bt_root = Path(sdk_root) / "build-tools"
    preferred = os.environ.get("ANDROID_BUILD_TOOLS", "36.0.0")
    if (bt_root / preferred).is_dir():
        return bt_root / preferred
    versions = sorted((p for p in bt_root.iterdir() if p.is_dir()), key=lambda p: p.name, reverse=True)
    if not versions:
        raise FileNotFoundError(f"在 {bt_root} 下未找到任何 build-tools 版本")
    return versions[0]


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class GitHubClient:
    def __init__(self, token):
        self.token = token
        self._no_redirect = urllib.request.build_opener(_NoRedirect)

    def _headers(self, accept="application/vnd.github+json", content_type=None):
        headers = {
            "Accept": accept,
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "Koreplay-public-market-sync",
        }
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        if content_type:
            headers["Content-Type"] = content_type
        return headers

    def request_json(self, method, path, body=None):
        url = path if path.startswith("https://") else "https://api.github.com/" + path.lstrip("/")
        data = json.dumps(body).encode("utf-8") if body is not None else None
        headers = self._headers(content_type="application/json" if data is not None else None)
        for attempt in range(4):
            req = urllib.request.Request(url, data=data, headers=headers, method=method)
            try:
                with urllib.request.urlopen(req, timeout=60) as resp:
                    raw = resp.read()
                    return (json.loads(raw.decode("utf-8")) if raw else None), dict(resp.headers.items())
            except urllib.error.HTTPError as err:
                if err.code not in TRANSIENT_HTTP_CODES or attempt == 3:
                    detail = err.read().decode("utf-8", errors="replace")[:500]
                    raise RuntimeError(f"GitHub API {method} {url} 失败 ({err.code}): {detail}") from err
            except (OSError, urllib.error.URLError):
                if attempt == 3:
                    raise
            time.sleep(2 * (attempt + 1))

    def paginate(self, path):
        items = []
        sep = "&" if "?" in path else "?"
        url = f"https://api.github.com/{path.lstrip('/')}{sep}per_page=100"
        while url:
            batch, headers = self.request_json("GET", url)
            check(isinstance(batch, list), f"期望列表响应：{url}")
            items.extend(batch)
            next_url = None
            link = headers.get("Link") or headers.get("link") or ""
            for part in link.split(","):
                if 'rel="next"' in part:
                    match = re.search(r"<([^>]+)>", part)
                    if match:
                        next_url = match.group(1)
            url = next_url
        return items

    def fetch_redirected_bytes(self, path, accept="application/vnd.github+json", dest_path=None):
        url = path if path.startswith("https://") else "https://api.github.com/" + path.lstrip("/")
        headers = self._headers(accept=accept)
        for attempt in range(4):
            req = urllib.request.Request(url, headers=headers, method="GET")
            try:
                try:
                    resp = self._no_redirect.open(req, timeout=60)
                    stream = resp
                except urllib.error.HTTPError as err:
                    if err.code in (301, 302, 303, 307, 308) and err.headers.get("Location"):
                        # Strip GitHub Authorization header before following signed storage redirects.
                        stream = urllib.request.urlopen(err.headers["Location"], timeout=180)
                    else:
                        raise
                with stream:
                    if dest_path is None:
                        return stream.read()
                    tmp = Path(dest_path).with_suffix(Path(dest_path).suffix + ".part")
                    with tmp.open("wb") as handle:
                        while True:
                            chunk = stream.read(1024 * 1024)
                            if not chunk:
                                break
                            handle.write(chunk)
                    tmp.replace(dest_path)
                    return None
            except urllib.error.HTTPError as err:
                if err.code not in TRANSIENT_HTTP_CODES or attempt == 3:
                    detail = err.read().decode("utf-8", errors="replace")[:500]
                    raise RuntimeError(f"下载失败 ({err.code}) {url}: {detail}") from err
            except (OSError, urllib.error.URLError):
                if attempt == 3:
                    raise
            time.sleep(2 * (attempt + 1))


def git_env_with_token(token, remote_url=None):
    env = {**os.environ, "GIT_TERMINAL_PROMPT": "0"}
    if not token:
        return env
    # GitHub Git Smart HTTP expects HTTP Basic auth with x-access-token:<PAT>.
    # Pass via git config env so the token is never written into .git/config or URLs.
    basic = base64.b64encode(f"x-access-token:{token}".encode("utf-8")).decode("ascii")
    scope = remote_url or "https://github.com/"
    count = int(env.get("GIT_CONFIG_COUNT", "0"))
    env[f"GIT_CONFIG_KEY_{count}"] = f"http.{scope}.extraheader"
    env[f"GIT_CONFIG_VALUE_{count}"] = f"Authorization: Basic {basic}"
    env["GIT_CONFIG_COUNT"] = str(count + 1)
    return env


def run_git(args, cwd=None, token=None, remote_url=None, capture=True):
    env = git_env_with_token(token, remote_url=remote_url) if token else {**os.environ, "GIT_TERMINAL_PROMPT": "0"}
    result = subprocess.run(
        ["git", *args],
        cwd=cwd,
        env=env,
        text=True,
        capture_output=capture,
        check=False,
    )
    if result.returncode != 0:
        detail = (result.stderr or result.stdout or "").strip() if capture else ""
        raise RuntimeError(f"git {' '.join(args)} 失败 ({result.returncode}): {detail}")
    return result.stdout if capture else ""


def verify_source_ci_run(src_gh, src_repo, tag, source_sha):
    runs_resp, _ = src_gh.request_json(
        "GET",
        f"repos/{src_repo}/actions/workflows/release.yml/runs?branch=main&head_sha={source_sha}&per_page=100",
    )
    runs = runs_resp.get("workflow_runs") or []
    for run in runs:
        if run.get("status") != "completed" or run.get("conclusion") != "success":
            continue
        jobs_resp, _ = src_gh.request_json("GET", f"repos/{src_repo}/actions/runs/{run['id']}/jobs?per_page=100")
        for job in jobs_resp.get("jobs") or []:
            if "prepare" in (job.get("name") or "").lower() and job.get("conclusion") == "success":
                log_bytes = src_gh.fetch_redirected_bytes(f"repos/{src_repo}/actions/jobs/{job['id']}/logs")
                log_text = log_bytes.decode("utf-8", errors="replace")
                if tag in log_text:
                    return run
    raise RuntimeError(
        f"无法验证 {src_repo} 的 release.yml 成功运行及其 prepare 日志中包含完整标签 {tag}（commit {source_sha}）"
    )


def upgrade_catalog_entries(data):
    # Legacy clients announce the highest version before checking compatibility.
    # Keep their plugin inventory intact, but share every APK update.
    legacy = data["entries"]
    if "currentEntries" not in data:
        data["currentEntries"] = copy.deepcopy(legacy)
    current = data["currentEntries"]
    hosts = [entry for entry in current if entry["kind"] == "host"]
    check(len(hosts) == 1, "市场必须包含一个本体条目")
    data["entries"] = hosts + [entry for entry in legacy if entry["kind"] != "host"]
    entries = {entry["id"]: entry for entry in current}
    extension_defaults = (
        ("download", "离线下载", "按剧集和画质缓存视频，支持多任务并发、多线程加速、边下边播、断点续传与空间管理"),
        ("novel", "小说", "小说书架、分类与搜索，支持仿真翻页、TTS 朗读与分章离线下载"),
        ("comic", "漫画", "漫画书架、分类与搜索，支持条漫滚动、横屏双页与整话离线缓存"),
        ("audio", "听书", "听书书架与黑胶沉浸播放页，支持后台播放、悬浮条与离线缓存"),
    )
    for identity, name, description in extension_defaults:
        if identity not in entries:
            entry = {
                "id": identity,
                "name": name,
                "kind": "plugin",
                "category": "扩展",
                "description": description,
                "versions": [],
            }
            current.append(entry)
            entries[identity] = entry
        elif not (entries[identity].get("description") or "").strip():
            entries[identity]["description"] = description
    return entries


def load_compat_module(repo_root):
    spec = importlib.util.spec_from_file_location("compat", repo_root / "tools/ci/market-compatibility.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def prepare_local_outputs(repo_root, work, build_tools, source_release):
    inbox = work / "source"
    out_dir = work / "public-assets"
    market = work / "site/market"
    assets_by_name = {a["name"]: a for a in source_release["assets"]}

    def verified_source(name):
        check(name in assets_by_name, f"源 Release 缺少资产：{name}")
        path, asset = inbox / name, assets_by_name[name]
        check(
            asset.get("state") == "uploaded"
            and path.is_file()
            and path.stat().st_size == asset["size"]
            and f"sha256:{sha256_file(path)}" == asset.get("digest"),
            f"源资产校验失败：{name}",
        )
        return path

    plan = json.loads(verified_source("release.json").read_bytes())
    expected = expected_release_inventory(plan)
    if not expected:
        return plan, {}, None, 0

    sums_text = verified_source("SHA256SUMS").read_text(encoding="utf-8")
    sums = dict(
        (name, digest)
        for digest, name in (line.split("  ", 1) for line in sums_text.splitlines() if line.strip())
    )
    report_path = verified_source("market-compatibility.json")
    check(sums.get(report_path.name) == sha256_file(report_path), "market-compatibility.json 校验值不匹配")

    compat = load_compat_module(repo_root)
    checker, pin = compat.verifier(), compat.release_certificate()
    apksigner = resolve_tool(build_tools, "apksigner", ("apksigner.bat", "apksigner.exe"))
    aapt = resolve_tool(build_tools, "aapt", ("aapt.exe",))

    catalog_path = market / "catalog.json"
    data = json.loads(catalog_path.read_bytes())
    before = json.dumps(data, sort_keys=True)
    entries = upgrade_catalog_entries(data)
    flat_hashes = {}

    for rel_file in plan["files"]:
        name = PurePosixPath(rel_file).name
        comp_id, version, abi = expected[name]
        check(
            comp_id in entries
            and re.fullmatch(r"[a-z][a-z0-9-]*", comp_id)
            and re.fullmatch(r"\d+\.\d+\.\d+", version)
            and abi in ALLOWED_ABIS,
            f"发现未知或非法组件，请先人工审核市场条目：{name}",
        )
        src_path = verified_source(name)
        file_hash = sha256_file(src_path)
        size = src_path.stat().st_size
        check(sums.get(rel_file) == file_hash and 0 < size < MAX_PACKAGE_BYTES, f"文件大小或哈希校验失败：{name}")

        archive_rel = PurePosixPath("packages", comp_id, version, abi, name)
        archive_dst = market / str(archive_rel)
        row = {
            "version": version,
            "abi": abi,
            "url": "./" + str(archive_rel),
            "size": size,
            "sha256": file_hash,
            "publishedAt": source_release["published_at"],
        }
        if comp_id == "host":
            signer_out = subprocess.check_output(
                [str(apksigner), "verify", "--print-certs", str(src_path)]
            ).decode("utf-8", "replace")
            certs = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", signer_out, re.M)
            check([c.lower() for c in certs] == [pin.lower()], f"APK 正式证书指纹不匹配：{name}")
            manifest = checker.verify_protection(src_path, pin)
            badging = subprocess.check_output([str(aapt), "dump", "badging", str(src_path)]).decode("utf-8", "replace")
            pkg = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.M)
            min_sdk = re.search(r"^sdkVersion:'(\d+)'", badging, re.M)
            check(
                pkg
                and min_sdk
                and (pkg[1], int(pkg[2]), pkg[3], version)
                == (manifest["applicationId"], manifest["versionCode"], manifest["versionName"], manifest["releaseVersion"]),
                f"APK 身份信息与保护清单不一致：{name}",
            )
            row.update(
                versionCode=int(pkg[2]),
                minSdk=int(min_sdk[1]),
                hostApi=manifest["pluginSystem"]["hostApi"],
            )
        else:
            manifest = checker.verify_plugin_package(src_path, pin)
            check(
                (comp_id, version, [abi]) == (manifest["pluginId"], manifest["pluginVersion"], manifest["abis"]),
                f"插件包身份与签名清单不一致：{name}",
            )
            compat_info = manifest["compatibility"]
            row.update(
                minSdk=manifest.get("minSdk", 26),
                minHostApi=compat_info["hostApiMin"],
                maxHostApi=compat_info["hostApiMax"],
                guardSha256=manifest["guardSha256"],
            )

        versions = entries[comp_id]["versions"]
        same = [item for item in versions if (item["version"], item["abi"]) == (version, abi)]
        check(
            not same or (len(same) == 1 and same[0]["sha256"] == file_hash and same[0]["url"] == row["url"]),
            f"市场已存在同版本不同哈希条目，停止覆盖：{name}",
        )
        check(not archive_dst.exists() or sha256_file(archive_dst) == file_hash, f"归档文件冲突：{name}")
        archive_dst.parent.mkdir(parents=True, exist_ok=True)
        if not archive_dst.exists():
            shutil.copyfile(src_path, archive_dst)
        if not same:
            versions.insert(0, row)
        shutil.copyfile(src_path, out_dir / name)
        flat_hashes[name] = file_hash

    write_lines(out_dir / "SHA256SUMS", [f"{flat_hashes[n]}  {n}" for n in sorted(flat_hashes, key=str.casefold)])
    save_json(catalog_path, data)
    check_report_path = work / "market-check.json"
    audit = compat.scan_catalog(catalog_path, check_report_path, report_path)
    data = json.loads(catalog_path.read_bytes())
    if json.dumps(data, sort_keys=True) != before:
        data["updatedAt"] = datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    save_json(catalog_path, data)

    rows = [r for entry in data["currentEntries"] for r in entry["versions"]]
    check(all(r["url"].startswith("./packages/") for r in rows), "市场索引包含非归档 URL")
    write_lines(market / "SHA256SUMS", [f"{r['sha256']}  {r['url'][2:]}" for r in rows])
    return plan, flat_hashes, audit, len(rows)


def sync_market_git(site_dir, dst_repo, tag, site_base, plan, git_token, remote_url=None):
    run_git(["add", "--", "market/catalog.json", "market/SHA256SUMS", "market/packages"], cwd=site_dir)
    run_git(["diff", "--cached", "--check"], cwd=site_dir)
    changed = [p for p in run_git(["diff", "--cached", "--no-renames", "--name-only"], cwd=site_dir).splitlines() if p]
    replaced = [
        p
        for p in run_git(
            ["diff", "--cached", "--no-renames", "--diff-filter=a", "--name-only", "--", "market/packages"],
            cwd=site_dir,
        ).splitlines()
        if p
    ]
    deleted = [
        p
        for p in run_git(["diff", "--cached", "--no-renames", "--diff-filter=D", "--name-only"], cwd=site_dir).splitlines()
        if p
    ]
    validate_staged_market_changes(changed, replaced, deleted, plan)
    if not changed:
        print("市场已同步，无需提交或推送。")
        return None, []

    run_git(["fetch", "--no-tags", "origin", "main"], cwd=site_dir, token=git_token, remote_url=remote_url)
    remote_main = run_git(["rev-parse", "origin/main"], cwd=site_dir).strip()
    check(remote_main == site_base, f"site/main 已更新（{site_base} -> {remote_main}），拒绝强推，请重试")

    owner = os.environ.get("PUBLIC_SITE_COMMIT_NAME") or dst_repo.split("/")[0]
    email = os.environ.get("PUBLIC_SITE_COMMIT_EMAIL") or f"{owner}@users.noreply.github.com"
    run_git(["config", "user.name", owner], cwd=site_dir)
    run_git(["config", "user.email", email], cwd=site_dir)
    run_git(["commit", "-m", f"同步 {tag} 安装包与市场兼容信息"], cwd=site_dir)
    commit_sha = run_git(["rev-parse", "HEAD"], cwd=site_dir).strip()
    run_git(
        ["-c", "push.followTags=false", "push", "--no-follow-tags", "origin", "HEAD:refs/heads/main"],
        cwd=site_dir,
        token=git_token,
        remote_url=remote_url,
        capture=False,
    )
    print(f"已推送市场提交：{commit_sha}")
    return commit_sha, changed


def write_summary(summary_lines):
    text = "\n".join(summary_lines) + "\n"
    print("\n" + text)
    summary_file = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_file:
        with Path(summary_file).open("a", encoding="utf-8") as handle:
            handle.write(text)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--src-repo", default=os.environ.get("GITHUB_REPOSITORY", "ingriddaleusag-dotcom/Koreplay"))
    parser.add_argument("--dst-repo", default=os.environ.get("PUBLIC_SITE_REPOSITORY", "ingriddaleusag-dotcom/Koreplay-site"))
    parser.add_argument("--tag", default="")
    parser.add_argument("--build-tools", default="")
    parser.add_argument("--work-dir", type=Path)
    parser.add_argument("--report-out", type=Path)
    parser.add_argument("--use-ssh-for-git", action="store_true")
    parser.add_argument("--skip-ci-check", action="store_true")
    args = parser.parse_args()

    src_token = os.environ.get("SRC_GH_TOKEN") or os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN") or ""
    dst_token = os.environ.get("PUBLIC_SITE_TOKEN") or ""
    check(bool(src_token), "缺少读取源仓库所需的 SRC_GH_TOKEN / GH_TOKEN")
    if not args.use_ssh_for_git:
        check(
            bool(dst_token),
            "缺少 PUBLIC_SITE_TOKEN Secret（需为指向 Koreplay-site 单仓库、具备 Contents: Read and write 权限的 Fine-Grained PAT）",
        )

    src_gh = GitHubClient(src_token)
    dst_gh = GitHubClient(dst_token or src_token)
    repo_root = Path(__file__).resolve().parents[2]
    build_tools = find_build_tools(args.build_tools or None)

    # 1. Select and lock source release
    tag = (args.tag or "").strip()
    if tag:
        check(bool(PRODUCT_TAG_RE.fullmatch(tag)), f"不是正式产品构建标签：{tag}")
        source_release, _ = src_gh.request_json(
            "GET", f"repos/{args.src_repo}/releases/tags/{urllib.parse.quote(tag, safe='')}"
        )
        check(
            source_release.get("tag_name") == tag
            and not source_release.get("draft")
            and not source_release.get("prerelease"),
            f"标签 {tag} 不是预期的正式非草稿 Release",
        )
    else:
        source_release = select_latest_product_release(src_gh.paginate(f"repos/{args.src_repo}/releases"))
        tag = source_release["tag_name"]

    commit_info, _ = src_gh.request_json(
        "GET", f"repos/{args.src_repo}/commits/{urllib.parse.quote(tag, safe='')}"
    )
    source_sha = commit_info["sha"]
    print(f"本次固定源：{args.src_repo} {tag} @ {source_sha}")

    ci_run = None
    if not args.skip_ci_check:
        ci_run = verify_source_ci_run(src_gh, args.src_repo, tag, source_sha)
        print(f"已验证 CI 运行：#{ci_run['run_number']} ({ci_run['html_url']})")

    # 2. Download source assets and clone target site repository
    temp_ctx = None
    if args.work_dir:
        work = args.work_dir.resolve()
        check(not work.exists(), f"工作目录已存在：{work}")
        work.mkdir(parents=True)
    else:
        temp_ctx = tempfile.TemporaryDirectory(prefix=f"koreplay-site-sync-{tag}-")
        work = Path(temp_ctx.name)

    try:
        inbox = work / "source"
        out_dir = work / "public-assets"
        site_dir = work / "site"
        inbox.mkdir(parents=True)
        out_dir.mkdir(parents=True)
        save_json(work / "source.json", source_release)

        for asset in source_release["assets"]:
            name = asset["name"]
            if any(fnmatch.fnmatch(name, pat) for pat in DOWNLOAD_PATTERNS):
                print(f"下载源资产：{name} ({asset['size']} bytes)")
                src_gh.fetch_redirected_bytes(
                    f"repos/{args.src_repo}/releases/assets/{asset['id']}",
                    accept="application/octet-stream",
                    dest_path=inbox / name,
                )

        remote_url = f"git@github.com:{args.dst_repo}.git" if args.use_ssh_for_git else f"https://github.com/{args.dst_repo}.git"
        git_token = None if args.use_ssh_for_git else dst_token
        run_git(
            ["clone", "--depth", "1", "--single-branch", "--no-tags", "--branch", "main", "-c", "core.autocrlf=false", remote_url, str(site_dir)],
            token=git_token,
            remote_url=remote_url,
            capture=False,
        )
        site_base = run_git(["rev-parse", "HEAD"], cwd=site_dir).strip()
        print(f"目标仓库基线：{args.dst_repo} main @ {site_base}")

        # 3. Local verification, packaging, and full market compatibility check
        plan, flat_hashes, audit, total_market_rows = prepare_local_outputs(repo_root, work, build_tools, source_release)
        if not flat_hashes:
            write_summary([
                f"## Koreplay 插件市场同步结果（{tag}）",
                f"- **源构建**：`{args.src_repo}` `{tag}` @ `{source_sha[:12]}`",
                "- **结论**：无新增安装包（`changedHostContent=false`，`changedPlugins` 与 `files` 均为空），已跳过市场推送。",
            ])
            return

        if args.report_out and (work / "market-check.json").is_file():
            args.report_out.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(work / "market-check.json", args.report_out)

        # 4. Sync market/ to site main
        market_commit, pushed_files = sync_market_git(site_dir, args.dst_repo, tag, site_base, plan, git_token, remote_url=remote_url)

        # 5. Final remote verification
        live_branch, _ = dst_gh.request_json("GET", f"repos/{args.dst_repo}/branches/main")
        live_sha = live_branch["commit"]["sha"]
        expected_sha = market_commit or site_base
        check(live_sha == expected_sha, f"远端 main ({live_sha}) 与本地提交 ({expected_sha}) 不一致")

        combos = sum(len(p["hostChecks"]) for p in audit["plugins"])
        summary = [
            f"## Koreplay 插件市场同步完成（`{tag}`）",
            "",
            f"- **源构建**：`{args.src_repo}` `{tag}` @ `{source_sha}`",
        ]
        if ci_run:
            summary.append(f"- **源 CI 运行**：[release.yml #{ci_run['run_number']}]({ci_run['html_url']})")
        if market_commit:
            summary.append(
                f"- **插件市场提交**：[`{market_commit[:7]}`](https://github.com/{args.dst_repo}/commit/{market_commit})（变更 {len(pushed_files)} 个文件，仅限 `market/`）"
            )
        else:
            summary.append(f"- **插件市场**：已同步，无需改动（当前 `main` @ `{live_sha[:7]}`）")
        summary.append(
            f"- **兼容性验收**：校验 {len(audit['hosts'])} 个本体、{len(audit['plugins'])} 个插件包、{combos} 组组合，全市场共 {total_market_rows} 条归档记录"
        )
        summary.append("")
        summary.append("### 本次同步安装包 SHA-256")
        for name in sorted(flat_hashes, key=str.casefold):
            summary.append(f"- `{name}`: `{flat_hashes[name]}`")
        write_summary(summary)
    finally:
        if temp_ctx is not None:
            temp_ctx.cleanup()


if __name__ == "__main__":
    main()
