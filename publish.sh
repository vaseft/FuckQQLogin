#!/usr/bin/env bash
# 打 tag + 建 GitHub Release + 上传 APK
# 用法：GITHUB_TOKEN=<有 repo 权限的 PAT> ./publish.sh [tag]
set -euo pipefail

REPO="${REPO:-vaseft/FuckQQLogin}"
TAG="${1:-v1.1}"
APK="${APK:-FuckQQLogin-v1.1.apk}"
: "${GITHUB_TOKEN:?请先设置 GITHUB_TOKEN}"

[ -f "$APK" ] || { echo "找不到 $APK，先跑 ./build.sh" >&2; exit 1; }

API="https://api.github.com"
AUTH=(-H "Authorization: Bearer $GITHUB_TOKEN" -H "Accept: application/vnd.github+json")

BODY='TIM 代 QQ 登录（无需安装 QQ）

- 作用：让腾讯系游戏以为 QQ 已安装，并把 QQ OpenSDK 的 SSO 请求改道到 TIM
- 适配：TIM 4.1.0 / versionCode 4050（模块只依赖类名，其它版本理论通用）
- 伪装版本：QQ 9.3.90 / versionCode 17090
- 已声明 LSPosed 建议作用域，装完勾选游戏即可
- 环境：LSPosed + Android 8.1+'

echo "== 1. 创建/更新 release $TAG =="
RESP=$(curl -sS -X POST "$API/repos/$REPO/releases" "${AUTH[@]}" \
  -d "$(python3 - "$TAG" "$BODY" <<'PY'
import json,sys
print(json.dumps({"tag_name":sys.argv[1],"name":sys.argv[1],"body":sys.argv[2],"draft":False,"prerelease":False}))
PY
)")

UPLOAD=$(printf '%s' "$RESP" | python3 -c "import sys,json;d=json.load(sys.stdin);print((d.get('upload_url') or '').split('{')[0])" 2>/dev/null || true)
if [ -z "$UPLOAD" ]; then
  echo "创建失败，返回：$RESP" >&2
  exit 1
fi
echo "release: $UPLOAD"

echo "== 2. 上传资产 $APK =="
curl -sS -X POST "${UPLOAD}?name=$APK" "${AUTH[@]}" \
  -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary "@$APK" \
  | python3 -c "import sys,json;d=json.load(sys.stdin);print('asset:', d.get('name'), d.get('size'), 'bytes', d.get('browser_download_url'))"
