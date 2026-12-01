#!/usr/bin/env bash
# 把 A1ex 打成自带 Java 运行时的 Windows 应用（jpackage app-image），并压成 zip。
# 产物：
#   agent-app/target/dist/A1ex/A1ex.exe        ← 解压后双击启动，不需要装 Java
#   agent-app/target/A1ex-<版本>-win-x64.zip    ← 发给用户的就是这个压缩包
#
# 用法：bash scripts/package-windows.sh [版本号]
# 版本号用于 exe 属性与 zip 文件名，必须是纯数字（如 0.4.0）；默认 0.4.0。

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

VERSION="${1:-0.4.0}"
VERSION="${VERSION#v}"
if ! [[ "$VERSION" =~ ^[0-9]+(\.[0-9]+)*$ ]]; then
  echo "版本号必须是纯数字版本（例如 0.4.0）：$VERSION" >&2
  exit 1
fi

echo "== 1/4 构建可执行 jar =="
bash mvnw -B -q package -DskipTests

JAR="$(ls agent-app/target/agent-app-*.jar 2>/dev/null | grep -v '\.original$' | head -1)"
if [ -z "$JAR" ]; then
  echo "找不到 agent-app 的 jar，构建可能失败" >&2
  exit 1
fi

if command -v jpackage >/dev/null 2>&1; then
  JPACKAGE="$(command -v jpackage)"
else
  JPACKAGE="$(dirname "$(command -v java)")/jpackage"
fi
if [ ! -x "$JPACKAGE" ]; then
  echo "找不到 jpackage；需要带 jpackage 的 JDK 21（设置 JAVA_HOME 或把 JDK bin 放进 PATH）" >&2
  exit 1
fi

echo "== 2/4 准备 jpackage 输入（只放 fat jar）=="
STAGE="agent-app/target/jpackage-input"
rm -rf "$STAGE"
mkdir -p "$STAGE"
cp "$JAR" "$STAGE/"

echo "== 3/4 生成自带运行时的应用目录 =="
DIST="agent-app/target/dist"
rm -rf "$DIST"
mkdir -p "$DIST"
"$JPACKAGE" \
  --type app-image \
  --name A1ex \
  --input "$STAGE" \
  --main-jar "$(basename "$JAR")" \
  --main-class org.springframework.boot.loader.launch.JarLauncher \
  --dest "$DIST" \
  --app-version "$VERSION" \
  --vendor "A1ex" \
  --description "A1ex 本地个人智能体" \
  --win-console

if [ ! -f "$DIST/A1ex/A1ex.exe" ]; then
  echo "jpackage 没有生成 A1ex.exe" >&2
  exit 1
fi

echo "== 4/4 压缩成 zip =="
ZIP="agent-app/target/A1ex-$VERSION-win-x64.zip"
rm -f "$ZIP"
if command -v powershell >/dev/null 2>&1; then
  powershell -NoProfile -Command \
    "Compress-Archive -Path '$(cygpath -w "$DIST/A1ex")' -DestinationPath '$(cygpath -w "$ZIP")' -Force"
else
  (cd "$DIST" && zip -qr - A1ex) > "$ZIP"
fi

echo
echo "完成："
echo "  应用目录：$DIST/A1ex（双击 A1ex.exe 启动，控制台会打印入口链接）"
echo "  发布压缩包：$ZIP"
