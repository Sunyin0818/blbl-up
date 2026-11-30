#!/usr/bin/env bash
# 一键发版：构建 → 更新 update.json → 推送仓库 → CNB Release（主下载源）→ GitHub Release（备份）
#
# 用法：scripts/release.sh <versionName> [versionCode]
#   例：scripts/release.sh 1.0.3        # versionCode 自动按 1.0.3 -> 10003 推导
#   例：scripts/release.sh 1.0.3 12345  # 需要特殊排序时手动指定
#
# 依赖（dev 机）：
#   - Java 17 / Android SDK / Gradle 8.7（见 README）
#   - gh（已登录，用于 GitHub 备份发布）
#   - CNB 令牌：~/.config/cnb/token（600 权限）
#   - 签名：keystore/release.keystore + 环境变量 RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD
set -euo pipefail

VERSION_NAME="${1:?用法: release.sh <versionName> [versionCode]}"
if [[ -n "${2:-}" ]]; then
  VERSION_CODE="$2"
else
  VERSION_CODE="$(python3 - "$VERSION_NAME" <<'PY'
import sys
name = sys.argv[1].removeprefix("v")
parts = []
for seg in name.split("."):
    digits = ""
    for ch in seg:
        if ch.isdigit():
            digits += ch
        else:
            break
    parts.append(int(digits) if digits else 0)
major = parts[0] if len(parts) > 0 else 0
minor = parts[1] if len(parts) > 1 else 0
patch = parts[2] if len(parts) > 2 else 0
print(major * 10000 + minor * 100 + patch)
PY
)"
fi

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

CNB_REPO="sunyin.fun/blbl-tv"
CNB_API="https://api.cnb.cool"
GH_REPO="Sunyin0818/blbl-up"
TAG="v${VERSION_NAME}-${VERSION_CODE}"
CNB_TAG="v${VERSION_NAME}"
APK="app/build/outputs/apk/release/app-release.apk"
APK_NAME="blbl-tv-${VERSION_NAME}.apk"
CNB_TOKEN_FILE="${CNB_TOKEN_FILE:-$HOME/.config/cnb/token}"

export JAVA_HOME="${JAVA_HOME:-$HOME/.sdkman/candidates/java/17.0.21.1+2-tem}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export PATH="$HOME/opt/gradle-8.7/bin:$HOME/.local/bin:$JAVA_HOME/bin:$PATH"

die() { echo "ERROR: $*" >&2; exit 1; }

[[ -f "$CNB_TOKEN_FILE" ]] || die "缺少 CNB 令牌：$CNB_TOKEN_FILE"
CNB_TOKEN="$(cat "$CNB_TOKEN_FILE")"
command -v gh >/dev/null || die "缺少 gh CLI"
[[ -f keystore/release.keystore ]] || die "缺少签名文件 keystore/release.keystore"

echo "== 1/6 构建 v${VERSION_NAME} (${VERSION_CODE})"
gradle assembleRelease -PversionName="$VERSION_NAME" -PversionCode="$VERSION_CODE" --console=plain | tail -3
[[ -f "$APK" ]] || die "构建失败：找不到 $APK"

echo "== 2/6 更新 update.json"
python3 - "$VERSION_NAME" "$VERSION_CODE" "$TAG" "$CNB_TAG" "$APK_NAME" <<'PY'
import json, sys
version_name, version_code, tag, cnb_tag, apk_name = sys.argv[1:6]
p = "update.json"
d = json.load(open(p, encoding="utf-8"))
d["versionName"] = version_name
d["versionCode"] = int(version_code)
d["tag"] = cnb_tag
d["notes"] = f"{version_name}（{version_code}）"
d["apk"]["primary"] = "cnb"
d["apk"]["cnb"] = f"https://cnb.cool/sunyin.fun/blbl-tv/-/releases/download/{cnb_tag}/{apk_name}"
d["apk"]["github"] = f"https://github.com/Sunyin0818/blbl-up/releases/download/{tag}/{apk_name}"
open(p, "w", encoding="utf-8").write(json.dumps(d, ensure_ascii=False, indent=2) + "\n")
PY

echo "== 3/6 提交并推送源码仓"
git add update.json
git commit -m "发布 ${VERSION_NAME}（${VERSION_CODE}）" || echo "（无改动，跳过提交）"
git push

echo "== 4/6 在 CNB 打 tag 并建 Release"
DIST="$(mktemp -d)"
trap 'rm -rf "$DIST"' EXIT
(
  cd "$DIST"
  git init -q
  git config user.name sunyin
  git config user.email sunyin@local
  echo "# blbl-tv" > README.md
  git add -A
  git commit -qm "dist ${CNB_TAG}"
  git tag "$CNB_TAG"
  git remote add cnb "https://cnb:${CNB_TOKEN}@cnb.cool/${CNB_REPO}.git"
  GIT_TERMINAL_PROMPT=0 git push -q cnb "HEAD:refs/heads/${CNB_TAG}-base"
  GIT_TERMINAL_PROMPT=0 git push -q cnb "refs/tags/${CNB_TAG}"
)
RID="$(curl -s -X POST -H "Authorization: Bearer $CNB_TOKEN" -H "accept: application/json" -H "Content-Type: application/json" \
  -d "{\"tag_name\":\"${CNB_TAG}\",\"target_commitish\":\"${CNB_TAG}-base\",\"name\":\"${CNB_TAG}\",\"body\":\"release ${VERSION_NAME}\",\"make_latest\":\"true\"}" \
  "${CNB_API}/${CNB_REPO}/-/releases" | python3 -c 'import json,sys;print(json.load(sys.stdin)["id"])')"
[[ -n "$RID" ]] || die "CNB 创建 Release 失败"

upload_cnb() {
  local name="$1" file="$2" sz resp url verify
  sz="$(stat -c %s "$file")"
  resp="$(curl -s -X POST -H "Authorization: Bearer $CNB_TOKEN" -H "accept: application/json" -H "Content-Type: application/json" \
    -d "{\"asset_name\":\"${name}\",\"size\":${sz},\"overwrite\":true}" \
    "${CNB_API}/${CNB_REPO}/-/releases/${RID}/asset-upload-url")"
  url="$(printf '%s' "$resp" | python3 -c 'import json,sys;print(json.load(sys.stdin)["upload_url"])')"
  verify="$(printf '%s' "$resp" | python3 -c 'import json,sys;print(json.load(sys.stdin)["verify_url"])')"
  curl -sS -X PUT -H "Content-Type: application/octet-stream" --data-binary @"$file" "$url" -o /dev/null
  curl -s -X POST -H "Authorization: Bearer $CNB_TOKEN" -H "accept: application/json" "$verify" -o /dev/null
}

echo "== 5/6 上传 CNB 资产"
upload_cnb "$APK_NAME" "$APK"
upload_cnb update.json update.json
curl -sIL --max-time 30 "https://cnb.cool/${CNB_REPO}/-/releases/download/${CNB_TAG}/${APK_NAME}" | grep -iE "^HTTP" | tail -1

echo "== 6/6 发布 GitHub 备份 Release"
GH_RID="$(gh api -X POST "repos/${GH_REPO}/releases" -f tag_name="$TAG" -f target_commitish=main \
  -f name="$TAG (kid mode)" -f body="备份 Release；用户下载走 CNB。" --jq .id)"
GH_TOKEN_VALUE="$(gh auth token)"
curl -sS -X POST -H "Authorization: token ${GH_TOKEN_VALUE}" -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary @"$APK" "https://uploads.github.com/repos/${GH_REPO}/releases/${GH_RID}/assets?name=${APK_NAME}" -o /dev/null
curl -sS -X POST -H "Authorization: token ${GH_TOKEN_VALUE}" -H "Content-Type: application/json" \
  --data-binary @update.json "https://uploads.github.com/repos/${GH_REPO}/releases/${GH_RID}/assets?name=update.json" -o /dev/null

echo "完成："
echo "  下载（用户可见）：https://cnb.cool/${CNB_REPO}/-/releases/download/${CNB_TAG}/${APK_NAME}"
echo "  清单（App 内部）：https://github.com/${GH_REPO}/releases/latest/download/update.json"
