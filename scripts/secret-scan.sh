#!/usr/bin/env bash
# 简易密钥扫描：只检查 Git 跟踪的文本文件，命中即返回非 0。
# 本地提交前也可以跑：bash scripts/secret-scan.sh
# 规则写在 scripts/secret-patterns.txt（每行一个扩展正则），方便以后增补。
# 排除测试目录：测试里的 sk-... 是假数据，留着会一直误报。
set -uo pipefail

cd "$(git rev-parse --show-toplevel)" || exit 2

patterns_file="scripts/secret-patterns.txt"
if [ ! -f "$patterns_file" ]; then
  echo "找不到 $patterns_file" >&2
  exit 2
fi

# 规则文件本身含模式串，扫描时排除，避免自我命中
tmp_patterns="$(mktemp)"
trap 'rm -f "$tmp_patterns"' EXIT
grep -v '^[[:space:]]*#' "$patterns_file" | grep -v '^[[:space:]]*$' > "$tmp_patterns"

if [ ! -s "$tmp_patterns" ]; then
  echo "规则文件里没有有效规则" >&2
  exit 2
fi

hits="$(git grep -nIE -f "$tmp_patterns" -- . \
  ':(exclude)scripts/secret-patterns.txt' \
  ':(exclude)scripts/secret-scan.sh' \
  ':(exclude)**/src/test/**' \
  ':(exclude)web/src/**/__tests__/**' 2>/dev/null || true)"

if [ -n "$hits" ]; then
  echo "发现疑似密钥："
  echo "$hits"
  echo ""
  echo "请把凭据移出仓库，改用环境变量或本地配置文件；确认是误报就调整 scripts/secret-patterns.txt。" >&2
  exit 1
fi

echo "未发现疑似密钥。"
