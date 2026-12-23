#!/bin/bash
# Phase 8: assemble a distributable PortfolioManager.app from the SPM release build.
# Usage: scripts/build_app.sh [--with-venv] [--no-codesign] [--dmg] [--zip]
#   --dmg  产出 DMG（自 0.6-beta.4 起，DMG 是**唯一发布产物**；不再随发布提供 zip）
#   --zip  仅本地调试：额外产出 PortfolioManager-<version>.zip（不随发布上传）
set -euo pipefail

cd "$(dirname "$0")/.."   # repo root
ROOT="$(pwd)"
APP_NAME="PortfolioManager"
BUILD_DIR=".build/release"
DIST="dist"
BUNDLE="${DIST}/${APP_NAME}.app"

WITH_VENV=0
CODESIGN=1
MAKE_DMG=0
MAKE_ZIP=0
for a in "$@"; do
  case "$a" in
    --with-venv) WITH_VENV=1 ;;
    --no-codesign) CODESIGN=0 ;;
    --dmg) MAKE_DMG=1 ;;               # DMG 是唯一发布产物（不再隐含 zip）
    --zip) MAKE_ZIP=1 ;;
  esac
done

verify_notices() {
  local dir="$1"
  local label="$2"
  local name
  for name in LICENSE CLAUDE.md; do
    if [ ! -f "${dir}/${name}" ] || ! cmp -s "${ROOT}/${name}" "${dir}/${name}"; then
      echo "    FAIL: ${label} 缺少 ${name} 或与根目录副本不一致" >&2
      return 1
    fi
  done
}

verify_app_bundle() {
  local app="$1"
  local license_id
  verify_notices "${app}/Contents/Resources" "${app}/Contents/Resources" || return 1
  license_id="$(/usr/libexec/PlistBuddy -c 'Print :MITNCLicenseIdentifier' "${app}/Contents/Info.plist" 2>/dev/null || true)"
  if [ "${license_id}" != "LicenseRef-MITNC-1.0" ]; then
    echo "    FAIL: ${app}/Contents/Info.plist 未声明 LicenseRef-MITNC-1.0" >&2
    return 1
  fi
  echo "    OK: ${app} 随附 LICENSE、CLAUDE.md 并声明 LicenseRef-MITNC-1.0"
}

verify_dmg() {
  local dmg="$1"
  local mount app
  local status=0
  mount="$(mktemp -d /tmp/pm-dmg-verify.XXXXXX)"
  if ! hdiutil attach "${dmg}" -nobrowse -readonly -mountpoint "${mount}" >/dev/null; then
    rmdir "${mount}" 2>/dev/null || true
    echo "    FAIL: 无法挂载 DMG 进行声明校验: ${dmg}" >&2
    return 1
  fi
  verify_notices "${mount}" "DMG 根目录" || status=1
  app="$(find "${mount}" -maxdepth 1 -type d -name '*.app' -print -quit)"
  if [ -z "${app}" ]; then
    echo "    FAIL: DMG 内未找到 .app bundle" >&2
    status=1
  elif ! verify_app_bundle "${app}"; then
    status=1
  fi
  if ! hdiutil detach "${mount}" -quiet >/dev/null 2>&1; then
    echo "    FAIL: 无法卸载 DMG 校验挂载点: ${mount}" >&2
    status=1
  else
    rmdir "${mount}" 2>/dev/null || true
  fi
  [ "${status}" -eq 0 ] && echo "    OK: DMG 根目录与 App 内均随附声明"
  return "${status}"
}

echo "==> swift build -c release"
# 必须显式传 -platform_version: SwiftPM 会把 deployment target 当成 SDK 版本写进
# LC_BUILD_VERSION (实测 minos/sdk 都是 14.0)。macOS 会据此把 app 当成"用旧 SDK 构建"
# 而启用兼容外观 —— TabView 标签栏落到标题下方、窗口标题常显, 与 0.3-beta2 (其 sdk 记录
# 为 26.5) 的观感完全不同。显式指定真实 SDK 版本后即与 beta2 一致 (minos 仍为 14.0,
# 与 Package.swift 的 .macOS(.v14) 对齐)。
MACOS_DEPLOY="14.0"
SDK_VERSION="$(xcrun --sdk macosx --show-sdk-version 2>/dev/null || true)"
if [ -z "${SDK_VERSION}" ]; then
  echo "    (warning: xcrun 取不到 SDK 版本, 退回 deployment target ${MACOS_DEPLOY})"
  SDK_VERSION="${MACOS_DEPLOY}"
fi
echo "    linking with -platform_version macos ${MACOS_DEPLOY} ${SDK_VERSION}"
# --disable-sandbox flags make it work inside nested sandboxes (e.g. DSH); harmless elsewhere.
swift build -c release --disable-sandbox \
  -Xswiftc -Xfrontend -Xswiftc -disable-sandbox \
  -Xlinker -platform_version -Xlinker macos -Xlinker "${MACOS_DEPLOY}" -Xlinker "${SDK_VERSION}"

echo "==> assembling bundle at ${BUNDLE}"
rm -rf "${BUNDLE}"
mkdir -p "${BUNDLE}/Contents/MacOS" "${BUNDLE}/Contents/Resources"

cp "${BUILD_DIR}/${APP_NAME}" "${BUNDLE}/Contents/MacOS/${APP_NAME}"
cp "scripts/Info.plist" "${BUNDLE}/Contents/Info.plist"
cp "LICENSE" "${BUNDLE}/Contents/Resources/LICENSE"
cp "CLAUDE.md" "${BUNDLE}/Contents/Resources/CLAUDE.md"
printf 'APPL????' > "${BUNDLE}/Contents/PkgInfo"

# 隐私: release 二进制里会带上构建机绝对路径 (/Users/<user>/Documents/Github/... 与
# .build/out/... 的 debug info 记录)。发布出去等于公开用户名与目录结构; -file-prefix-map
# 只能覆盖一部分(还会干扰 pcm 查找), 所以这里做**等长**中性替换: 只改调试元数据里的字节,
# 不动 Mach-O 任何偏移/大小, 且必须在 codesign 之前执行(改完再签名)。
echo "==> scrubbing build-machine paths inside binary"
python3 - "${BUNDLE}/Contents/MacOS/${APP_NAME}" "${HOME}" <<'PY'
import sys
binary, home = sys.argv[1], sys.argv[2].encode()
neutral = b'/tmp/pmbuild'          # 与 /Users/<user> 等长(12 字节)
data = open(binary, 'rb').read()
if len(neutral) != len(home):
    print(f'    skipped: home prefix is {len(home)} bytes, neutral is {len(neutral)}')
    sys.exit(0)
n = data.count(home)
if n:
    open(binary, 'wb').write(data.replace(home, neutral))
print(f'    replaced {n} occurrences of the build-machine home path')
PY

# Optimizer scripts (small, pure python) always bundled.
mkdir -p "${BUNDLE}/Contents/Resources/Optimizer"
cp -R "Optimizer/scripts" "${BUNDLE}/Contents/Resources/Optimizer/scripts"
# 必须**递归**清 __pycache__: ADR 0003 起 Optimizer/scripts 下有了子包 (portfolio_system/),
# 只删顶层那一层会漏掉嵌套缓存, 而 .pyc 头部会原样写入源码**绝对路径**
# (实测 strings 出 /Users/<user>/Documents/Github/.../portfolio_system/core/linalg.py) ——
# 那就是 AGENTS §1 的构建机绝对路径红线, 会随 DMG 一起发布出去。
find "${BUNDLE}/Contents/Resources/Optimizer/scripts" -name __pycache__ -type d -prune -exec rm -rf {} + 2>/dev/null || true
# P4（2026-10-17）：Python 包已上提到 Optimizer/portfolio_system（scripts 的兄弟目录）——
# bundle 内保持同构，脚本里 dirname(dirname(__file__)) 正好是包根。
cp -R "Optimizer/portfolio_system" "${BUNDLE}/Contents/Resources/Optimizer/portfolio_system"
find "${BUNDLE}/Contents/Resources/Optimizer/portfolio_system" -name __pycache__ -type d -prune -exec rm -rf {} + 2>/dev/null || true

# Optimizer static data (calibrated_params.json etc.) as bundle fallback for
# params._resolve_data_file (env DSH_FINANCE_DIR -> dev Finance/tmp -> here).
if [ -d "Optimizer/data" ]; then
  cp -R "Optimizer/data" "${BUNDLE}/Contents/Resources/Optimizer/data"
fi

# One-time purge marker: if present in bundle, app purges all previously imported
# assets on first launch (only once per install, gated by .purge_done in App Support).
cp "Resources/purge_request.txt" "${BUNDLE}/Contents/Resources/purge_request.txt"

# Icon: generate PNG + icns.
echo "==> generating icon"
swift "scripts/make_icon.swift" "${DIST}/AppIcon.png"
ICONSET="${DIST}/AppIcon.iconset"
rm -rf "${ICONSET}"; mkdir -p "${ICONSET}"
for s in 16 32 64 128 256 512; do
  sips -z ${s} ${s} "${DIST}/AppIcon.png" --out "${ICONSET}/icon_${s}x${s}.png" >/dev/null
  sips -z $((s*2)) $((s*2)) "${DIST}/AppIcon.png" --out "${ICONSET}/icon_${s}x${s}@2x.png" >/dev/null
done
iconutil -c icns "${ICONSET}" -o "${BUNDLE}/Contents/Resources/AppIcon.icns"

# Optionally bundle the Python venv (relocatable only on this machine: symlinks
# point at /opt/miniconda3 which must exist).
if [ "${WITH_VENV}" = "1" ]; then
  echo "==> bundling venv (this-machine relocatable)"
  rm -rf "${BUNDLE}/Contents/Resources/Optimizer/.venv"
  cp -R "Optimizer/.venv" "${BUNDLE}/Contents/Resources/Optimizer/.venv"

  # 隐私: 拷进来的 venv 里到处是构建机绝对路径（bin/activate、pyvenv.cfg 的 command 行、
  # __pycache__ 里 .pyc 嵌的源码路径）。统一重写成 /build 并删掉字节码缓存 —— 运行时只直接
  # 执行 bin/python3（真正的二进制），不依赖这些文本里的路径，删缓存只会让首跑重新编译。
  echo "==> scrubbing build-machine paths inside venv"
  VENV="${BUNDLE}/Contents/Resources/Optimizer/.venv"
  find "${VENV}" -name '__pycache__' -type d -prune -exec rm -rf {} + 2>/dev/null || true
  # 注意: 不要写成 `grep ... | while ... done` —— venv 里已经没有 /Users 引用时 grep 返回 1,
  # 配合脚本开头的 set -o pipefail 会把整个打包脚本在这里中止（实测踩过：无 DMG/未签名）。
  # 先把命中列表落盘再处理, 列表为空就跳过。
  SCRUB_LIST="${DIST}/.venv-scrub-list"
  if grep -rlI -E '/Users/[A-Za-z0-9_.-]+/' "${VENV}" >"${SCRUB_LIST}" 2>/dev/null; then
    while IFS= read -r f; do
      perl -pi -e 's#/Users/[A-Za-z0-9_.-]+/#/build/#g' "$f"
    done <"${SCRUB_LIST}"
  fi
  rm -f "${SCRUB_LIST}"
  echo "    remaining /Users references: $(grep -rlI -E '/Users/[A-Za-z0-9_.-]+/' "${VENV}" 2>/dev/null | wc -l | tr -d ' ')"
fi

# 隐私硬门（放在 codesign 之前, 任何一条不过就让打包失败 —— 别只靠人眼）:
#   ① 包内不得残留 __pycache__/*.pyc: .pyc 头部会写入源码绝对路径;
#   ② bundle 内不得出现**本机 HOME 前缀**: 这是发布红线 (二进制里的 HOME 已在上面等长替换);
#   ③ 第三方 wheel 的 .so 里可能带**上游 builder** 的 /Users/<name>/ (实测 2 个 cargo registry
#      路径, 不含本人任何信息) —— 只统计打印, 不阻断; 想清零得改二进制字符串表, 代价另计。
echo "==> privacy self-check inside bundle"
PYC_LIST="$(find "${BUNDLE}" -name __pycache__ -o -name '*.pyc' | head -20)"
if [ -n "${PYC_LIST}" ]; then
  echo "    FAIL: 残留字节码缓存（.pyc 会带出源码绝对路径）:"
  printf '%s\n' "${PYC_LIST}" | sed 's/^/      /'
  exit 1
fi
HOME_HITS="${DIST}/.home-path-hits"
: >"${HOME_HITS}"
grep -rlaF "${HOME}" "${BUNDLE}" >>"${HOME_HITS}" 2>/dev/null || true
HOME_N="$(wc -l <"${HOME_HITS}" | tr -d ' ')"
if [ "${HOME_N}" != "0" ]; then
  echo "    FAIL: bundle 内出现构建机 HOME 前缀 (${HOME_N} 个文件):"
  sed 's/^/      /' "${HOME_HITS}"
  rm -f "${HOME_HITS}"
  exit 1
fi
rm -f "${HOME_HITS}"
THIRD_HITS="${DIST}/.thirdparty-path-hits"
: >"${THIRD_HITS}"
grep -rlaE '/Users/[A-Za-z0-9_.-]+/' "${BUNDLE}" >>"${THIRD_HITS}" 2>/dev/null || true
echo "    third-party /Users refs (upstream wheel builder, expected): $(wc -l <"${THIRD_HITS}" | tr -d ' ')"
sed 's/^/      /' "${THIRD_HITS}"
rm -f "${THIRD_HITS}"

if [ "${CODESIGN}" = "1" ]; then
  echo "==> ad-hoc codesign"
  codesign --force --deep --sign - "${BUNDLE}"
  echo "==> verify"
  codesign --verify --verbose=2 "${BUNDLE}"
fi

echo "==> verifying app notices after build"
if ! verify_app_bundle "${BUNDLE}"; then
  exit 1
fi

# 发布产物: DMG（拖拽安装, 带 /Applications 快捷方式）是唯一发布产物。
# 自 0.6-beta.4 起不再随发布提供 zip；--zip 仅保留给本地调试（不生成发布附件）。
if [ "${MAKE_DMG}" = "1" ] || [ "${MAKE_ZIP}" = "1" ]; then
  VERSION="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "${BUNDLE}/Contents/Info.plist")"
fi

if [ "${MAKE_DMG}" = "1" ]; then
  echo "==> creating dmg"
  DMG="${DIST}/PortfolioManager-${VERSION}.dmg"
  STAGE="${DIST}/dmg-staging"
  rm -rf "${STAGE}" "${DMG}"
  mkdir -p "${STAGE}"
  cp -R "${BUNDLE}" "${STAGE}/"
  cp "LICENSE" "${STAGE}/LICENSE"
  cp "CLAUDE.md" "${STAGE}/CLAUDE.md"
  ln -s /Applications "${STAGE}/Applications"
  # 不再放「一键安装.command」: 它自身同样带隔离标记、双击第一次仍会被 Gatekeeper 拦,
  # 收益为零却多一个要维护的脚本 —— 镜像里只留 app + /Applications 快捷方式, 拖进去即可。
  VOLNAME="投资组合管家 ${VERSION}"
  # 必须显式 -fs HFS+: 新版 macOS 下 hdiutil create 默认生成 APFS 镜像, 同样内容
  # 压缩后比 HFS+ 大约 50% (实测 261MB bundle: APFS 130MB vs HFS+ 86MB)。以前在
  # DSH 沙箱里 hdiutil create 会失败并走下面的 makehybrid 回退 (产出 HFS+/ISO),
  # 所以旧版反而更小; 一旦 create 成功就会得到臃肿的 APFS 镜像 —— 故在此固定 HFS+。
  # Preferred: compressed UDZO in one step. Fails in some sandboxes
  # (newfs_apfs: Operation not permitted) -> fall back to makehybrid
  # (HFS+/ISO hybrid) then convert to compressed UDZO.
  if ! hdiutil create -volname "${VOLNAME}" -srcfolder "${STAGE}" -ov -format UDZO -fs HFS+ "${DMG}" 2>/dev/null; then
    echo "==> hdiutil create blocked, falling back to makehybrid + convert"
    rm -f "${DMG}"
    # hdiutil convert recognizes images by extension -> keep .dmg.
    RAW="${DIST}/hybrid-${VERSION}.dmg"
    rm -f "${RAW}" "${RAW}.iso"
    hdiutil makehybrid -o "${RAW}" -hfs -iso -joliet \
      -default-volume-name "${VOLNAME}" -hfs-volume-name "${VOLNAME}" "${STAGE}"
    # makehybrid may append .iso to the output name
    if [ -f "${RAW}.iso" ]; then mv "${RAW}.iso" "${RAW}"; fi
    hdiutil convert "${RAW}" -format UDZO -ov -o "${DMG}"
    rm -f "${RAW}"
  fi
  if ! verify_dmg "${DMG}"; then
    rm -rf "${STAGE}"
    echo "    FAIL: DMG 产物校验失败: ${DMG}" >&2
    exit 1
  fi
  rm -rf "${STAGE}"
  hdiutil verify "${DMG}" >/dev/null 2>&1 || echo "    (verify skipped: hybrid-derived image has no checksum)"
  echo "==> dmg: ${DMG} ($(du -h "${DMG}" | cut -f1))"
fi

if [ "${MAKE_ZIP}" = "1" ]; then
  echo "==> creating zip (only the .app)"
  ZIP="${DIST}/PortfolioManager-${VERSION}.zip"
  rm -f "${ZIP}"
  # 用 ditto 而不是 zip: 它是 macOS 上打 app 包的正解 —— 保留符号链接
  # (venv/bin/python3)、可执行位与扩展属性, 解压回来签名封条仍然完整。
  # --keepParent 保证 zip 顶层是 PortfolioManager.app 本身（而不是它里面的内容）。
  # 不加 --sequesterRsrc: 它会额外产出顶层 __MACOSX/（AppleDouble 元数据）,
  # 与"zip 里只有 .app"的约定不符; 实测去掉后符号链接/可执行位/封条全部完好。
  ditto -c -k --keepParent "${BUNDLE}" "${ZIP}"
  echo "==> zip: ${ZIP} ($(du -h "${ZIP}" | cut -f1))"
fi

echo "==> done: ${BUNDLE}"
du -sh "${BUNDLE}"
