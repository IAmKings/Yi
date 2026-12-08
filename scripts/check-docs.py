#!/usr/bin/env python3
"""校验仓库里的 Markdown 链接与图片。

默认只查「仓库内」的东西：相对路径是否存在、`#锚点` 是否对得上标题。
这是因为外链在生产/CI 环境里天然不稳定（限流、地区封锁、对方改版），
把它塞进每次 push 的必过项只会逼人学会忽略红灯。

外链要查就显式加 `--external`，并对结果放宽处理：
  - 4xx/5xx、超时、DNS 失败 → 失败
  - 403 / 429（GitHub、HuggingFace 对无 UA 或高频请求的常规拒绝）→ 仅告警

用法：
    python3 scripts/check-docs.py                 # 只查本地（CI 默认）
    python3 scripts/check-docs.py --external      # 本地 + 外链
    python3 scripts/check-docs.py --strict-external

退出码：0 全部通过；1 有失败项。
"""

from __future__ import annotations

import argparse
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SKIP_DIRS = {".git", "build", "libs", ".trellis", ".dsh", "node_modules",
             ".gradle", ".kotlin", ".idea", "app/build"}

# 代码块里的示例链接不算真链接；~~~ 和 ``` 都支持
FENCE = re.compile(r"^(?P<fence>\s*(?:```+|~~~+)).*?^(?P=fence)\s*$", re.S | re.M)
HTML_COMMENT = re.compile(r"<!--.*?-->", re.S)
INLINE_CODE = re.compile(r"`[^`\n]*`")
LINK = re.compile(r"(?<!!)\[([^\]]*)\]\(\s*(<[^>]*>|[^)\s]+)(?:\s+\"[^\"]*\")?\s*\)")
IMAGE = re.compile(r"!\[([^\]]*)\]\(\s*(<[^>]*>|[^)\s]+)(?:\s+\"[^\"]*\")?\s*\)")
# 引用式链接：正文里 [文字][ref] / [ref][] / [ref]，url 在文件末尾的 [ref]: url 里定义
REF_USE = re.compile(r"(?<!!)\[([^\]]+)\]\[([^\]]*)\]")
REF_USE_SHORT = re.compile(r"(?<!!)\[([^\]]+)\](?![\[(])")
REF_DEF = re.compile(r"^\s{0,3}\[([^\]]+)\]:\s*(<[^>]*>|\S+)", re.M)
# HTML 里的图片与链接（docs 目前没用，但别人加了不该静默放过）
HTML_SRC = re.compile(r"<(?:img|source)[^>]*\bsrc\s*=\s*[\"']([^\"']+)[\"']", re.I)
HTML_HREF = re.compile(r"<a[^>]*\bhref\s*=\s*[\"']([^\"']+)[\"']", re.I)
HEADING = re.compile(r"^(#{1,6})\s+(.+?)\s*#*\s*$", re.M)


def md_files() -> list[Path]:
    out = []
    for path in ROOT.rglob("*.md"):
        rel = path.relative_to(ROOT)
        if any(part in SKIP_DIRS for part in rel.parts):
            continue
        out.append(path)
    return sorted(out)


def strip_noise(text: str) -> str:
    """去掉代码块、行内代码、HTML 注释 —— 里面的内容不是真链接。"""
    text = FENCE.sub("", text)
    text = HTML_COMMENT.sub("", text)
    text = INLINE_CODE.sub("", text)
    return text


def slugify(heading: str) -> str:
    """复刻 GitHub 的标题锚点规则（够用即可）。

    - 去掉行内代码反引号、链接、强调符号
    - 转小写
    - 丢掉除字母/数字/下划线/CJK/连字符/空格之外的一切
    - 空格转连字符
    """
    s = re.sub(r"!?\[([^\]]*)\]\([^)]*\)", r"\1", heading)
    s = s.replace("`", "")
    s = re.sub(r"[*_~]", "", s)
    s = s.lower()
    s = re.sub(r"[^\w\u3400-\u9fff\-\s]", "", s, flags=re.UNICODE)
    return s.strip().replace(" ", "-")


def anchors_of(path: Path) -> set[str]:
    text = strip_noise(path.read_text(encoding="utf-8"))
    seen: dict[str, int] = {}
    anchors: set[str] = set()
    for _, raw in HEADING.findall(text):
        base = slugify(raw)
        # GitHub 对重名标题追加 -1、-2…
        n = seen.get(base, 0)
        seen[base] = n + 1
        anchors.add(base if n == 0 else f"{base}-{n}")
    return anchors


def is_external(target: str) -> bool:
    return bool(re.match(r"^[a-zA-Z][a-zA-Z0-9+.\-]*:", target)) and not target.startswith(
        ("tel:", "mailto:", "sms:")
    )


def clean(target: str) -> str:
    return target[1:-1] if target.startswith("<") and target.endswith(">") else target


def check_local(source: Path, target: str) -> str | None:
    """返回错误描述，通过则返回 None。"""
    path_part, _, anchor = target.partition("#")
    path_part = clean(path_part)

    if not path_part:            # 纯锚点，指向本文件
        target_file = source
    else:
        target_file = (source.parent / path_part).resolve()
        if not target_file.exists():
            return f"目标不存在：{path_part}"
        if target_file.is_dir():
            return None
        if target_file.suffix != ".md":
            return None              # 指向图片/脚本等实体文件，存在即可

    if anchor:
        if not target_file.is_file():
            return f"锚点无法校验（目标不是文件）：{target}"
        got = anchors_of(target_file)
        if anchor.lower() not in {a.lower() for a in got}:
            near = ", ".join(sorted(a for a in got if anchor[:2] in a)[:3])
            return f"锚点不存在：#{anchor}" + (f"（相近：{near}）" if near else "")
    return None


def check_external(url: str, timeout: float) -> tuple[str, str]:
    """返回 (状态, 说明)，状态为 ok / warn / fail。"""
    req = urllib.request.Request(url, method="GET", headers={
        "User-Agent": "yi-docs-check/1.0 (+https://github.com/IAmKings/Yi)",
        "Accept": "text/html,application/xhtml+xml,*/*",
    })
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return "ok", f"{resp.status}"
    except urllib.error.HTTPError as e:
        if e.code in (403, 429):
            return "warn", f"{e.code}（对方拒绝自动请求，人工确认）"
        return "fail", f"HTTP {e.code}"
    except urllib.error.URLError as e:
        return "fail", f"连接失败：{e.reason}"
    except Exception as e:                      # noqa: BLE001
        return "fail", f"{type(e).__name__}: {e}"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--external", action="store_true", help="同时校验 http(s) 外链")
    ap.add_argument("--strict-external", action="store_true", help="外链失败也返回非 0")
    ap.add_argument("--timeout", type=float, default=15.0)
    args = ap.parse_args()

    failures: list[str] = []
    warnings: list[str] = []
    externals: dict[str, str] = {}
    checked_local = 0

    for md in md_files():
        raw = md.read_text(encoding="utf-8")
        text = strip_noise(raw)
        items = [(m.group(2), "图片", m.group(1)) for m in IMAGE.finditer(text)]
        items += [(m.group(2), "链接", m.group(1)) for m in LINK.finditer(text)]

        # 引用式链接：先建 ref -> url 表，再把用法接上
        defs = {m.group(1).lower(): m.group(2) for m in REF_DEF.finditer(text)}
        used_short: set[str] = set()
        for m in REF_USE.finditer(text):
            text_, ref = m.group(1), (m.group(2) or m.group(1)).lower()
            if ref in defs:
                items.append((defs[ref], "链接", text_))
                used_short.add(text_.lower())
            else:
                failures.append(f"{md.relative_to(ROOT)}: 引用式链接「{text_}」找不到定义 [{ref}]")
        for m in REF_USE_SHORT.finditer(text):
            ref = m.group(1).lower()
            if ref in defs and ref not in used_short:
                items.append((defs[ref], "链接", m.group(1)))
        # 没被任何地方引用的定义本身也算坏味道，但不至于让构建失败
        for ref, url in defs.items():
            if ref not in used_short and not any(i[0] == url for i in items):
                warnings.append(f"{md.relative_to(ROOT)}: 链接定义 [{ref}] 未被引用")

        for m in HTML_SRC.finditer(text):
            items.append((m.group(1), "图片", "<img src>"))
        for m in HTML_HREF.finditer(text):
            items.append((m.group(1), "链接", "<a href>"))

        for target, kind, label in items:
            target = clean(target)
            if is_external(target):
                if args.external:
                    externals.setdefault(target, "")
                continue
            if target.startswith(("tel:", "mailto:", "sms:")):
                continue
            checked_local += 1
            err = check_local(md, target)
            if err:
                rel = md.relative_to(ROOT)
                failures.append(f"{rel}: {kind}「{label}」{err}")

    if args.external and externals:
        print(f"检查 {len(externals)} 个外链…")
        for url in externals:
            status, detail = check_external(url, args.timeout)
            line = f"  [{status:4s}] {detail:32s} {url}"
            print(line)
            if status == "fail":
                (failures if args.strict_external else warnings).append(f"外链失败 {url}：{detail}")
            elif status == "warn":
                warnings.append(f"外链存疑 {url}：{detail}")

    print()
    print(f"本地链接 {checked_local} 条" + (f"，外链 {len(externals)} 条" if args.external else ""))
    for w in warnings:
        print(f"  ⚠️  {w}")
    for f in failures:
        print(f"  ❌ {f}")

    if failures:
        print(f"\n失败 {len(failures)} 项")
        return 1
    print("\n全部通过" + ("（含外链）" if args.external else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
