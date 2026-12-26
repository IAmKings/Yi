#!/usr/bin/env bash
# 监测 AngelSlim / tencent 是否发布 Hy-MT3-1.8B 的极限量化（1.25bit / 2bit）。
#
# 背景见 .trellis/tasks/01-hy-mt3-upgrade-research/report.md
#   · 官方 2026-11-26 承诺「AngelSlim 预计下周发布 Hy-MT3-1.8B 2bit 与 1.25bit gguf」
#   · 发布方是 AngelSlim 组织，不是 tencent 组织 → 两个都要查
#
# 判定规则（HF API）：
#   HTTP 200 → 仓库存在
#   HTTP 401 → 仓库不存在（HF 对未知仓库统一返回 401，不泄漏存在性）
#   必须带 -L：hf-mirror 对 /api/models/... 先返回 308 重定向，
#             不跟随的话永远只看到 308，探测会完全失效。
#
# 退出码：0 = 尚未发布（正常）／10 = 已发布／1 = 所有数据源不可达
#
# 用法：
#   bash scripts/watch-hy-mt3-release.sh
#   YI_WATCH_DIR=/tmp/x bash scripts/watch-hy-mt3-release.sh   # 自定义状态目录

set -uo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
STATE_DIR="${YI_WATCH_DIR:-$REPO_ROOT/.dsh/hy-mt3-watch}"
mkdir -p "$STATE_DIR/notified" 2>/dev/null || true

HOSTS=("hf-mirror.com" "huggingface.co")

# 显式候选（含大小写两种命名习惯，HF 仓库名大小写敏感）
CANDIDATES=(
  "AngelSlim/Hy-MT3-1.8B-1.25Bit-GGUF"
  "AngelSlim/Hy-MT3-1.8B-2Bit-GGUF"
  "AngelSlim/Hy-MT3-1.8B-1.25bit-GGUF"
  "AngelSlim/Hy-MT3-1.8B-2bit-GGUF"
  "tencent/Hy-MT3-1.8B-1.25Bit-GGUF"
  "tencent/Hy-MT3-1.8B-2Bit-GGUF"
)

# 用来探测「本机能不能连上 HF」的已知存在仓库
PROBE_REPO="AngelSlim/Hy-MT2-1.8B-1.25Bit-GGUF"

log() { printf '%s\n' "$*"; }

http_code() { # $1=host $2=path → 打印状态码
  curl -sL --max-time 20 -o /dev/null -w '%{http_code}' "https://$1$2" 2>/dev/null || echo 000
}

# ---------- 0. 选一个可达的 host ----------
HOST=""
for h in "${HOSTS[@]}"; do
  code="$(http_code "$h" "/api/models/$PROBE_REPO")"
  if [ "$code" = "200" ]; then HOST="$h"; break; fi
done

if [ -z "$HOST" ]; then
  log "RESULT: ERROR 无法连接 HuggingFace（hf-mirror.com / huggingface.co 均不可用）"
  exit 1
fi

log "== Hy-MT3 极限量化发布监测 =="
log "时间: $(date '+%Y-%m-%d %H:%M:%S %z')"
log "数据源: $HOST"
log ""

# ---------- 1. 显式候选探测 ----------
FOUND=()

for repo in "${CANDIDATES[@]}"; do
  code="$(http_code "$HOST" "/api/models/$repo")"
  if [ "$code" = "200" ]; then
    log "  ✅ 已发布: $repo"
    FOUND+=("$repo")
  else
    log "  ·  未发布: $repo (http=$code)"
  fi
done

# ---------- 2. 列表扫描（兜住命名变体，如 -v2 / -GGUF 后缀变化） ----------
log ""
log "-- 组织列表扫描（捕捉命名变体）--"
for org in AngelSlim tencent; do
  list="$(curl -sL --max-time 25 "https://$HOST/api/models?author=$org&limit=200" 2>/dev/null || true)"
  hits="$(printf '%s' "$list" | grep -oE "\"id\":\"${org}/[^\"]*Hy-MT3[^\"]*\"" \
          | sed -E 's/^"id":"//; s/"$//' | sort -u)"
  if [ -n "$hits" ]; then
    total=0; extreme=0
    while IFS= read -r cand; do
      [ -z "$cand" ] && continue
      total=$((total + 1))
      case "$cand" in
        *1.25*|*2Bit*|*2bit*|*STQ*)
          log "  🎯 列表命中: ${cand}"
          FOUND+=("$cand")
          extreme=$((extreme + 1))
          ;;
      esac
    done <<< "$hits"
    if [ "$extreme" -eq 0 ]; then
      log "  ·  ${org} 组织下 ${total} 个 Hy-MT3 仓库，均非极限量化"
    fi
  else
    log "  ·  ${org} 组织下暂无 Hy-MT3 仓库"
  fi
done

# 去重
if [ "${#FOUND[@]}" -gt 0 ]; then
  mapfile -t FOUND < <(printf '%s\n' "${FOUND[@]}" | sort -u)
fi

# ---------- 3. 未发布 ----------
if [ "${#FOUND[@]}" -eq 0 ]; then
  log ""
  log "RESULT: NOT_RELEASED"
  exit 0
fi

# ---------- 4. 已发布：拉详情 ----------
log ""
log "==================== 已发布 ===================="

DETAIL_FILE="$STATE_DIR/released-$(date +%Y%m%d-%H%M%S).md"
{
  echo "# Hy-MT3 极限量化发布快照"
  echo
  echo "- 检测时间：$(date '+%Y-%m-%d %H:%M:%S %z')"
  echo "- 数据源：$HOST"
  echo
} > "$DETAIL_FILE"

for repo in "${FOUND[@]}"; do
  log ""
  log "▶ $repo"
  echo "## $repo" >> "$DETAIL_FILE"
  echo "" >> "$DETAIL_FILE"

  meta="$(curl -sL --max-time 25 "https://$HOST/api/models/$repo" 2>/dev/null || true)"
  tree="$(curl -sL --max-time 25 "https://$HOST/api/models/$repo/tree/main" 2>/dev/null || true)"

  # 基本信息 + 文件清单 + LFS sha256
  printf '%s' "$meta" > "$STATE_DIR/.meta.json"
  printf '%s' "$tree" > "$STATE_DIR/.tree.json"

  python3 - "$STATE_DIR/.meta.json" "$STATE_DIR/.tree.json" <<'PY' 2>/dev/null | tee -a "$DETAIL_FILE"
import json, sys

meta_path, tree_path = sys.argv[1], sys.argv[2]

def load(p):
    try:
        with open(p) as f:
            return json.load(f)
    except Exception:
        return None

m = load(meta_path) or {}
t = load(tree_path) or []

print(f"- 创建时间：{m.get('createdAt', '?')}")
print(f"- 最近更新：{m.get('lastModified', '?')}")
print(f"- 下载量：{m.get('downloads', '?')}")
print(f"- 许可：{', '.join(x for x in m.get('tags', []) if x.startswith('license:')) or '?'}")
print("")
print("| 文件 | 体积 | LFS sha256 |")
print("| --- | --- | --- |")

for f in t:
    if f.get("type") != "file":
        continue
    name = f.get("path", "?")
    size = f.get("size") or 0
    lfs = (f.get("lfs") or {}).get("oid") or ""
    if not name.endswith(".gguf"):
        continue
    print(f"| `{name}` | {size/1048576:.1f} MB ({size:,} bytes) | `{lfs[:16]}…` |" if lfs
          else f"| `{name}` | {size/1048576:.1f} MB | — |")
PY

  log "  （详情已写入 ${DETAIL_FILE:-}）"
  echo "" >> "$DETAIL_FILE"
done

# ---------- 5. 通知（同一仓库只通知一次） ----------
notified_any=0
for repo in "${FOUND[@]}"; do
  slug="$(printf '%s' "$repo" | tr '/' '_')"
  if [ -f "$STATE_DIR/notified/$slug" ]; then
    log "  （$repo 此前已通知过，跳过弹窗）"
    continue
  fi

  msg="Hy-MT3-1.8B 极限量化已发布：$repo"
  if command -v osascript >/dev/null 2>&1; then
    osascript -e "display notification \"$msg\" with title \"譯 · 模型可以升级了\" sound name \"Glass\"" \
      >/dev/null 2>&1 || true
  fi
  date '+%Y-%m-%d %H:%M:%S' > "$STATE_DIR/notified/$slug"
  notified_any=1
  log "  🔔 已发送系统通知: $msg"
done

log ""
log "报告文件: $DETAIL_FILE"
log "RESULT: RELEASED ${FOUND[*]}"
exit 10
