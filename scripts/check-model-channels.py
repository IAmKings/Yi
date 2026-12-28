#!/usr/bin/env python3
"""校验模型清单通道：清单地址、模型代际与受支持 APK 的 contentId 一一对应。

规则：
- `models/registry.json` 是唯一事实来源；每个清单 Release（如 models-v1）对应一个
  模型代际，contentId 一经发布不可原地更改；换模型必须新增通道（如 models-v3）。
- 对每个受支持 App tag，从 tag 里的 `ModelShelfInstaller.kt` 读取实际常量并与
  注册表、仓库清单、线上 Release 的两份清单逐项核对。
- 只校验 `supportedAppTags` 中的版本；已退役/不支持下载的旧版（如 v0.3.3）不在其中。

用法：
    python3 scripts/check-model-channels.py                  # 含线上 Release 核对
    python3 scripts/check-model-channels.py --skip-hosted    # 离线/本地单测
    python3 scripts/check-model-channels.py --repo IAmKings/Yi

退出码：0 全部通过；1 有失败项。
"""

from __future__ import annotations

import argparse
import copy
import hashlib
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_REGISTRY = "models/registry.json"
APP_MODEL_FILE = "app/src/main/java/com/yi/app/download/ModelShelfInstaller.kt"
ALLOWED_STATUSES = {"planned", "active", "frozen", "retired"}
CHECKED_HOSTED_STATUSES = {"active", "frozen"}
HEX64 = re.compile(r"^[0-9a-f]{64}$")
RELEASE_RE = re.compile(r"^models-v\d+$")
DOWNLOAD_PATH_RE = re.compile(r"/releases/download/([^/]+)/(manifest(?:-hf-first)?\.json)$")

APP_PATTERNS = {
    "ID": r'const\s+val\s+ID\s*=\s*"([^"]+)"',
    "COMPAT_VERSION": r"const\s+val\s+COMPAT_VERSION\s*=\s*(\d+)",
    "PACKAGE_DIGEST": r'const\s+val\s+PACKAGE_DIGEST\s*=\s*"([0-9a-f]{64})"',
    "ENTRY": r'const\s+val\s+ENTRY\s*=\s*"([^"]+)"',
    "SIZE_BYTES": r"const\s+val\s+SIZE_BYTES\s*=\s*([0-9][0-9_]*)L",
    "MANIFEST_URL": r'const\s+val\s+MANIFEST_URL\s*=\s*"([^"]+)"',
    "MANIFEST_URL_HF_FIRST": r'const\s+val\s+MANIFEST_URL_HF_FIRST\s*=\s*"([^"]+)"',
}


class CheckError(Exception):
    """可读的校验失败原因。"""


def fail(msg: str):
    raise CheckError(msg)


def content_id(manifest: dict) -> str:
    """与 App / ModelShelf 的 PackageContentId 保持一致。"""
    files = sorted(manifest["files"], key=lambda f: f["path"])
    payload = [{"path": f["path"], "sha256": f["sha256"], "size": f["size"]} for f in files]
    canonical = json.dumps(payload, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()


def derive_hf_first(manifest: dict) -> dict:
    """与 .github/workflows/models.yml 的 Derive hf-first variant 步骤一致。"""
    out = copy.deepcopy(manifest)
    for f in out.get("files", []):
        urls = list(f.get("urls") or ([f["url"]] if f.get("url") else []))
        hf = [u for u in urls if "huggingface.co" in u]
        rest = [u for u in urls if "huggingface.co" not in u]
        if not hf:
            continue
        ordered = hf + rest
        f["urls"] = ordered
        if "url" in f:
            f["url"] = ordered[0]
    return out


def parse_manifest_url(url: str) -> tuple[str, str]:
    if not isinstance(url, str) or not url.startswith("https://"):
        fail(f"清单地址必须是 https URL：{url!r}")
    path = urlsplit(url).path
    m = DOWNLOAD_PATH_RE.search(path)
    if not m:
        fail(f"无法从清单地址解析出 GitHub Release 通道与资产名：{url}")
    return m.group(1), m.group(2)


def git_show(tag: str, relpath: str) -> str:
    proc = subprocess.run(
        ["git", "-C", str(ROOT), "show", f"{tag}:{relpath}"],
        capture_output=True,
        text=True,
    )
    if proc.returncode != 0:
        fail(f"无法读取 tag {tag} 的 {relpath}（tag 不存在，或浅克隆缺 tag；CI 需 fetch-depth: 0）")
    return proc.stdout


def parse_app_constants(src: str) -> dict:
    out: dict = {}
    for name, pattern in APP_PATTERNS.items():
        m = re.search(pattern, src)
        if not m:
            fail(f"ModelShelfInstaller.kt 里找不到常量 {name}")
        out[name] = m.group(1)
    try:
        out["COMPAT_VERSION"] = int(out["COMPAT_VERSION"])
        out["SIZE_BYTES"] = int(out["SIZE_BYTES"].replace("_", ""))
    except ValueError as exc:
        fail(f"App 常量不是合法整数：{exc}")
    return out


def load_json_file(path: Path, label: str) -> dict:
    if not path.is_file():
        fail(f"{label} 不存在：{path}")
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        fail(f"{label} 不是合法 JSON：{exc}")
    if not isinstance(data, dict):
        fail(f"{label} 顶层必须是 JSON 对象")
    return data


def validate_manifest_shape(manifest: dict) -> None:
    if manifest.get("schemaVersion") != 1:
        fail(f"清单 schemaVersion 必须是 1，实际 {manifest.get('schemaVersion')!r}")
    for key in ("modelId", "entry"):
        if not isinstance(manifest.get(key), str) or not manifest.get(key):
            fail(f"清单缺少非空字符串字段 {key}")
    compat = manifest.get("compatVersion")
    if not isinstance(compat, int) or isinstance(compat, bool):
        fail("清单 compatVersion 必须是整数")
    files = manifest.get("files")
    if not isinstance(files, list) or not files:
        fail("清单 files 必须是非空数组")
    seen_paths: set[str] = set()
    total = 0
    for i, f in enumerate(files):
        if not isinstance(f, dict):
            fail(f"清单 files[{i}] 不是对象")
        path = f.get("path")
        if not isinstance(path, str) or not path or path.startswith("/") or ".." in Path(path).parts:
            fail(f"清单 files[{i}].path 非法：{path!r}")
        if path in seen_paths:
            fail(f"清单文件路径重复：{path}")
        seen_paths.add(path)
        size = f.get("size")
        if not isinstance(size, int) or isinstance(size, bool) or size <= 0:
            fail(f"清单 {path} 的 size 非法：{size!r}")
        if not isinstance(f.get("sha256"), str) or not HEX64.fullmatch(f["sha256"]):
            fail(f"清单 {path} 的 sha256 非法")
        urls = f.get("urls") or ([f["url"]] if f.get("url") else [])
        if not isinstance(urls, list) or not urls or not all(isinstance(u, str) and u.startswith("https://") for u in urls):
            fail(f"清单 {path} 缺少 https 下载地址")
        total += size
    if manifest.get("totalBytes") != total:
        fail(f"清单 totalBytes={manifest.get('totalBytes')!r} 与文件大小之和 {total} 不一致")
    if manifest["entry"] not in seen_paths:
        fail(f"清单 entry={manifest['entry']!r} 不在 files 中")


def check_channel_manifest(channel: dict) -> tuple[dict, dict]:
    rel = channel["manifest"]
    if not isinstance(rel, str) or not rel.startswith("models/"):
        fail(f"manifest 路径必须在 models/ 下：{rel!r}")
    path = (ROOT / rel).resolve()
    try:
        path.relative_to((ROOT / "models").resolve())
    except ValueError:
        fail(f"manifest 路径越出 models/：{rel!r}")
    manifest = load_json_file(path, f"{channel['release']} 仓库清单")
    validate_manifest_shape(manifest)

    for key, expected in (
        ("modelId", channel["modelId"]),
        ("compatVersion", channel["compatVersion"]),
        ("entry", channel["entry"]),
        ("totalBytes", channel["size"]),
    ):
        if manifest.get(key) != expected:
            fail(f"仓库清单 {key}={manifest.get(key)!r} 与注册表 {expected!r} 不一致")

    cid = content_id(manifest)
    if cid != channel["contentId"]:
        fail(f"仓库清单 contentId={cid} 与注册表 {channel['contentId']} 不一致")

    entry_file = next(f for f in manifest["files"] if f["path"] == manifest["entry"])
    if channel["size"] != manifest["totalBytes"]:
        fail(f"注册表 size={channel['size']} 与清单 totalBytes={manifest['totalBytes']} 不一致")
    _ = entry_file  # entry 存在性已在 validate_manifest_shape 校验

    derived = derive_hf_first(manifest)
    if derived == manifest:
        fail("仓库清单里没有任何 huggingface.co 地址，无法派生 hf-first 清单")
    if derived["files"][0]["urls"][0].find("huggingface.co") == -1:
        fail("派生 hf-first 清单失败：首个 URL 不是 huggingface.co")
    return manifest, derived


def check_supported_app(channel: dict, tag: str, manifest: dict, derived_hf: dict) -> dict:
    src = git_show(tag, APP_MODEL_FILE)
    got = parse_app_constants(src)

    expected = {
        "ID": channel["modelId"],
        "COMPAT_VERSION": channel["compatVersion"],
        "PACKAGE_DIGEST": channel["contentId"],
        "ENTRY": channel["entry"],
        "SIZE_BYTES": channel["size"],
    }
    for key, want in expected.items():
        if got[key] != want:
            fail(f"App 常量 {key}={got[key]!r} 与通道 {channel['release']} 期望 {want!r} 不一致")

    release_default, asset_default = parse_manifest_url(got["MANIFEST_URL"])
    release_hf, asset_hf = parse_manifest_url(got["MANIFEST_URL_HF_FIRST"])
    if asset_default != "manifest.json":
        fail(f"MANIFEST_URL 必须指向 manifest.json，实际 {asset_default!r}")
    if asset_hf != "manifest-hf-first.json":
        fail(f"MANIFEST_URL_HF_FIRST 必须指向 manifest-hf-first.json，实际 {asset_hf!r}")
    if release_default != channel["release"] or release_hf != channel["release"]:
        fail(
            f"App 清单地址指向 {release_default}/{release_hf}，"
            f"但注册表通道 {channel['release']} 是另一份清单"
        )
    # 两份 App URL 都合法且同属该通道；内容一致性由仓库清单 + 线上资产核对保证
    _ = (manifest, derived_hf)
    return got


def fetch_hosted_json(url: str) -> dict:
    req = urllib.request.Request(url, headers={"User-Agent": "yi-model-channel-check/1"})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read()
    except (urllib.error.URLError, TimeoutError, OSError) as exc:
        fail(f"拉取线上清单失败 {url}：{exc}")
    try:
        data = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        fail(f"线上清单不是合法 JSON {url}：{exc}")
    if not isinstance(data, dict):
        fail(f"线上清单顶层不是对象 {url}")
    return data


def detect_repo() -> str:
    env = os.environ.get("GITHUB_REPOSITORY", "").strip()
    if env:
        return env
    proc = subprocess.run(
        ["git", "-C", str(ROOT), "remote", "get-url", "origin"],
        capture_output=True,
        text=True,
    )
    url = proc.stdout.strip()
    m = re.search(r"github\.com[:/]([^/]+)/([^/]+?)(?:\.git)?$", url)
    if not m:
        fail("无法从 git remote origin 推断 GitHub 仓库，请使用 --repo owner/name")
    return f"{m.group(1)}/{m.group(2)}"


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="校验模型清单通道与受支持 APK 的 contentId 对应关系")
    ap.add_argument("--registry", help="注册表路径（默认 models/registry.json）")
    ap.add_argument("--repo", help="GitHub 仓库 owner/name（默认 GITHUB_REPOSITORY 或 git origin）")
    ap.add_argument("--skip-hosted", action="store_true", help="跳过线上 Release 清单核对（离线/本地测试用）")
    args = ap.parse_args(argv)

    reg_path = ROOT / (args.registry or DEFAULT_REGISTRY)
    failures: list[str] = []
    try:
        registry = load_json_file(reg_path, "注册表")
    except CheckError as exc:
        print(f"  ❌ {exc}")
        return 1

    try:
        if registry.get("schemaVersion") != 1:
            failures.append(f"注册表 schemaVersion 必须是 1，实际 {registry.get('schemaVersion')!r}")
        channels = registry.get("channels")
        if not isinstance(channels, list) or not channels:
            failures.append("注册表 channels 必须是非空数组")
            channels = []
    except AttributeError:
        channels = []

    repo = args.repo
    if not args.skip_hosted:
        try:
            repo = repo or detect_repo()
        except CheckError as exc:
            failures.append(str(exc))

    seen_release: dict[str, str] = {}
    seen_model: dict[str, str] = {}
    seen_digest: dict[str, str] = {}
    seen_tag: dict[str, str] = {}
    checked_tags = 0
    checked_channels = 0

    print("== 模型清单通道校验 ==")
    for i, ch in enumerate(channels):
        label = ch.get("release") if isinstance(ch, dict) else None
        label = label or f"channels[{i}]"
        try:
            if not isinstance(ch, dict):
                fail("通道条目不是 JSON 对象")
            required = (
                "release", "status", "manifest", "modelId", "compatVersion",
                "entry", "size", "contentId", "supportedAppTags",
            )
            missing = [k for k in required if k not in ch]
            if missing:
                fail(f"缺少字段：{', '.join(missing)}")
            release = ch["release"]
            if not isinstance(release, str) or not RELEASE_RE.fullmatch(release):
                fail(f"release 必须形如 models-v<N>：{release!r}")
            if release in seen_release:
                fail(f"release 重复登记：{release}")
            status = ch["status"]
            if status not in ALLOWED_STATUSES:
                fail(f"status 非法：{status!r}（允许：{', '.join(sorted(ALLOWED_STATUSES))}）")
            if not isinstance(ch["modelId"], str) or not ch["modelId"]:
                fail("modelId 必须是非空字符串")
            if ch["modelId"] in seen_model:
                fail(f"模型 {ch['modelId']} 已由通道 {seen_model[ch['modelId']]} 登记，不能挂到第二个通道")
            if not isinstance(ch["compatVersion"], int) or isinstance(ch["compatVersion"], bool):
                fail("compatVersion 必须是整数")
            if not isinstance(ch["entry"], str) or not ch["entry"]:
                fail("entry 必须是非空字符串")
            if not isinstance(ch["size"], int) or isinstance(ch["size"], bool) or ch["size"] <= 0:
                fail("size 必须是正整数")
            if not isinstance(ch["contentId"], str) or not HEX64.fullmatch(ch["contentId"]):
                fail("contentId 必须是 64 位小写十六进制")
            if ch["contentId"] in seen_digest:
                fail(f"contentId 与通道 {seen_digest[ch['contentId']]} 重复：{ch['contentId']}")
            tags = ch["supportedAppTags"]
            if not isinstance(tags, list) or not all(isinstance(t, str) and t for t in tags):
                fail("supportedAppTags 必须是字符串数组")
            if len(set(tags)) != len(tags):
                fail("supportedAppTags 有重复 tag")
            if status in CHECKED_HOSTED_STATUSES and not tags:
                fail(f"{status} 通道必须至少列出一个 supportedAppTags")
            if status in ("planned", "retired") and tags:
                fail(f"{status} 通道不应列出 supportedAppTags（受支持版本必须已发布且可校验）")
            for t in tags:
                if t in seen_tag:
                    fail(f"tag {t} 同时挂在 {seen_tag[t]} 与本通道")

            manifest, derived_hf = check_channel_manifest(ch)
            checked_channels += 1
            seen_release[release] = label
            seen_model[ch["modelId"]] = release
            seen_digest[ch["contentId"]] = release
            for t in tags:
                seen_tag[t] = release

            print(f"[通道] {release} ({status}) → {ch['modelId']} / {ch['entry']}")
            print(f"       仓库清单 {ch['manifest']}，contentId {ch['contentId']}")

            for tag in tags:
                try:
                    check_supported_app(ch, tag, manifest, derived_hf)
                    checked_tags += 1
                    print(f"[APK]  {tag}: ID/COMPAT_VERSION/ENTRY/SIZE_BYTES/PACKAGE_DIGEST/清单地址 全部匹配")
                except CheckError as exc:
                    failures.append(f"{release} / {tag}: {exc}")

            if args.skip_hosted:
                print("[线上] 跳过（--skip-hosted）")
            elif status in CHECKED_HOSTED_STATUSES:
                try:
                    if not repo:
                        fail("未指定 GitHub 仓库，无法核对线上 Release 资产")
                    base = f"https://github.com/{repo}/releases/download/{release}/"
                    hosted_default = fetch_hosted_json(base + "manifest.json")
                    hosted_hf = fetch_hosted_json(base + "manifest-hf-first.json")
                    hosted_cid = content_id(hosted_default)
                    if hosted_cid != ch["contentId"]:
                        fail(f"线上 manifest.json 的 contentId={hosted_cid} 与注册表 {ch['contentId']} 不一致")
                    if hosted_default != manifest:
                        fail("线上 manifest.json 与仓库清单内容不一致（可能被原地改动或清单漂移）")
                    if derive_hf_first(hosted_default) != hosted_hf:
                        fail("线上 manifest-hf-first.json 不是 manifest.json 的正确派生（URL 顺序/内容不一致）")
                    if content_id(hosted_hf) != ch["contentId"]:
                        fail("线上 manifest-hf-first.json 的 contentId 与注册表不一致")
                    print(f"[线上] {repo} / {release}: manifest.json 与 manifest-hf-first.json 核对通过")
                except CheckError as exc:
                    failures.append(f"{release}: {exc}")
            else:
                print(f"[线上] {status} 通道跳过线上资产核对")
        except CheckError as exc:
            failures.append(f"{label}: {exc}")

    print()
    print(f"通道 {checked_channels} 个，受支持 APK tag {checked_tags} 个")
    for f in failures:
        print(f"  ❌ {f}")
    if failures:
        print(f"\n失败 {len(failures)} 项")
        return 1
    print("\n全部通过")
    return 0


if __name__ == "__main__":
    sys.exit(main())
