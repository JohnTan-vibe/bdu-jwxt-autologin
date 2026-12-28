#!/usr/bin/env bash
set -euo pipefail

REPO_OWNER="JohnTan-vibe"
REPO_NAME="bdu-jwxt-autologin"
REPO_SLUG="${REPO_OWNER}/${REPO_NAME}"
REPO_URL="https://github.com/${REPO_SLUG}.git"
UPDATES_BRANCH="updates"
EXPECTED_CERT_SHA256="ef4ec54959ad9cec6e94414415125c3c368018b8dc17f0f48679f680d924b449"

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$PROJECT_ROOT"

export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"

CHANGELOG="${1:-更新保院教务系统并优化使用体验}"

VERSION_CODE="$(sed -nE 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*([0-9]+).*/\1/p' app/build.gradle.kts | head -n1)"
VERSION_NAME="$(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' app/build.gradle.kts | head -n1)"

if [[ -z "$VERSION_CODE" || -z "$VERSION_NAME" ]]; then
  echo "Failed to parse versionCode/versionName from app/build.gradle.kts" >&2
  exit 1
fi

TAG_NAME="v${VERSION_NAME}"
APK_ASSET_NAME="BduJwxt-${VERSION_NAME}.apk"
APK_SOURCE="app/build/outputs/apk/debug/app-debug.apk"
MANIFEST_NAME="update-manifest.json"

echo "==> Verifying GitHub CLI auth"
gh auth status >/dev/null

echo "==> Building and verifying ${TAG_NAME} (Build ${VERSION_CODE})"
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon

if [[ ! -f "$APK_SOURCE" ]]; then
  echo "APK not found at $APK_SOURCE" >&2
  exit 1
fi

ACTUAL_CERT_SHA256="$("${ANDROID_HOME}/build-tools/35.0.0/apksigner" verify --print-certs "$APK_SOURCE" \
  | sed -nE 's/^Signer #1 certificate SHA-256 digest:[[:space:]]*([0-9a-fA-F]+).*/\1/p' \
  | tr '[:upper:]' '[:lower:]' | head -n1)"

if [[ "$ACTUAL_CERT_SHA256" != "$EXPECTED_CERT_SHA256" ]]; then
  echo "Signing certificate mismatch! Refusing to release so existing user cookies are not lost." >&2
  echo "  expected: $EXPECTED_CERT_SHA256" >&2
  echo "  actual:   $ACTUAL_CERT_SHA256" >&2
  exit 1
fi
echo "==> Signing certificate verified: ${ACTUAL_CERT_SHA256}"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

cp "$APK_SOURCE" "${TMP_DIR}/${APK_ASSET_NAME}"
APK_SHA256="$(sha256sum "${TMP_DIR}/${APK_ASSET_NAME}" | awk '{print $1}')"
APK_SIZE="$(stat -c%s "${TMP_DIR}/${APK_ASSET_NAME}")"
PUBLISHED_AT="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"

echo "==> Preparing branch '${UPDATES_BRANCH}' and committing ${APK_ASSET_NAME}"
UPDATES_REPO="${TMP_DIR}/updates-repo"
if git ls-remote --heads "$REPO_URL" "$UPDATES_BRANCH" | grep -q "refs/heads/${UPDATES_BRANCH}"; then
  git clone --depth 1 --branch "$UPDATES_BRANCH" "$REPO_URL" "$UPDATES_REPO"
else
  mkdir -p "$UPDATES_REPO"
  git -C "$UPDATES_REPO" init -b "$UPDATES_BRANCH"
  git -C "$UPDATES_REPO" remote add origin "$REPO_URL"
fi

GIT_USER_NAME="$(git config --get user.name || git config --global --get user.name || true)"
GIT_USER_EMAIL="$(git config --get user.email || git config --global --get user.email || true)"
if [[ -n "$GIT_USER_NAME" ]]; then
  git -C "$UPDATES_REPO" config user.name "$GIT_USER_NAME"
fi
if [[ -n "$GIT_USER_EMAIL" ]]; then
  git -C "$UPDATES_REPO" config user.email "$GIT_USER_EMAIL"
fi

rm -f "${UPDATES_REPO}"/BduJwxt-*.apk
cp "${TMP_DIR}/${APK_ASSET_NAME}" "${UPDATES_REPO}/${APK_ASSET_NAME}"
git -C "$UPDATES_REPO" add -A
if ! git -C "$UPDATES_REPO" diff --cached --quiet; then
  git -C "$UPDATES_REPO" commit -m "release: apk ${TAG_NAME} (Build ${VERSION_CODE})"
fi
APK_COMMIT_SHA="$(git -C "$UPDATES_REPO" rev-parse HEAD)"

APK_URL="https://raw.githubusercontent.com/${REPO_SLUG}/${APK_COMMIT_SHA}/${APK_ASSET_NAME}"
MIRROR_JSDMIRROR_APK="https://cdn.jsdmirror.com/gh/${REPO_SLUG}@${APK_COMMIT_SHA}/${APK_ASSET_NAME}"
MIRROR_FASTLY_APK="https://fastly.jsdelivr.net/gh/${REPO_SLUG}@${APK_COMMIT_SHA}/${APK_ASSET_NAME}"
MIRROR_GH_PROXY_APK="https://gh-proxy.com/${APK_URL}"
MIRROR_GHPROXY_NET_APK="https://ghproxy.net/${APK_URL}"
MIRROR_CF_APK="https://testingcf.jsdelivr.net/gh/${REPO_SLUG}@${APK_COMMIT_SHA}/${APK_ASSET_NAME}"

LATEST_MANIFEST_URL="https://raw.githubusercontent.com/${REPO_SLUG}/${UPDATES_BRANCH}/${MANIFEST_NAME}"
MIRROR_GH_PROXY_MANIFEST="https://gh-proxy.com/${LATEST_MANIFEST_URL}"
MIRROR_JSDMIRROR_MANIFEST="https://cdn.jsdmirror.com/gh/${REPO_SLUG}@${UPDATES_BRANCH}/${MANIFEST_NAME}"
RELEASE_URL="https://github.com/${REPO_SLUG}/releases/tag/${TAG_NAME}"

python3 - "$TMP_DIR/$MANIFEST_NAME" "$VERSION_CODE" "$VERSION_NAME" "$APK_ASSET_NAME" "$APK_URL" "$APK_SHA256" "$APK_SIZE" "$CHANGELOG" "$PUBLISHED_AT" "$RELEASE_URL" \
  "$MIRROR_JSDMIRROR_APK" "$MIRROR_FASTLY_APK" "$MIRROR_GH_PROXY_APK" "$MIRROR_GHPROXY_NET_APK" "$MIRROR_CF_APK" <<'PY'
import json, sys
(
    out_path,
    vcode,
    vname,
    apk_name,
    apk_url,
    sha,
    size,
    changelog,
    published_at,
    release_url,
    *mirrors,
) = sys.argv[1:]
payload = {
    "versionCode": int(vcode),
    "versionName": vname,
    "apkFileName": apk_name,
    "apkUrl": apk_url,
    "apkMirrors": mirrors,
    "sha256": sha,
    "sizeBytes": int(size),
    "changelog": changelog,
    "publishedAt": published_at,
    "releaseUrl": release_url,
}
with open(out_path, "w", encoding="utf-8") as f:
    json.dump(payload, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY

echo "==> Publishing ${MANIFEST_NAME} to branch '${UPDATES_BRANCH}' (APK commit ${APK_COMMIT_SHA})"
cp "${TMP_DIR}/${MANIFEST_NAME}" "${UPDATES_REPO}/${MANIFEST_NAME}"
git -C "$UPDATES_REPO" add -A
if git -C "$UPDATES_REPO" diff --cached --quiet; then
  echo "==> Branch '${UPDATES_BRANCH}' already up to date."
else
  git -C "$UPDATES_REPO" commit -m "release: 保院教务系统 ${TAG_NAME} (Build ${VERSION_CODE})"
fi
git -C "$UPDATES_REPO" push -u origin "$UPDATES_BRANCH"

echo "==> Purging jsDelivr cache for ${MANIFEST_NAME}"
curl -fsS --max-time 10 "https://purge.jsdelivr.net/gh/${REPO_SLUG}@${UPDATES_BRANCH}/${MANIFEST_NAME}" >/dev/null || true

RELEASE_NOTES="$(cat <<EOF
${CHANGELOG}

下载：[${APK_ASSET_NAME}](${MIRROR_JSDMIRROR_APK})（覆盖安装保留登录状态）
EOF
)"

echo "==> Publishing GitHub Release notes ${TAG_NAME} (no binary upload)"
if gh release view "$TAG_NAME" -R "$REPO_SLUG" >/dev/null 2>&1; then
  gh release edit "$TAG_NAME" -R "$REPO_SLUG" \
    --title "保院教务系统 ${TAG_NAME}" \
    --notes "$RELEASE_NOTES" \
    --latest
else
  gh release create "$TAG_NAME" -R "$REPO_SLUG" \
    --target main \
    --title "保院教务系统 ${TAG_NAME}" \
    --notes "$RELEASE_NOTES" \
    --latest
fi

verify_manifest() {
  local label="$1"
  local url="$2"
  local ok=0
  for attempt in 1 2 3 4 5; do
    if FETCHED="$(curl -fsSL -H "Cache-Control: no-cache" "${url}?t=$(date +%s)" 2>/dev/null)"; then
      FETCHED_SHA="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["sha256"])' <<<"$FETCHED" 2>/dev/null || true)"
      if [[ "$FETCHED_SHA" == "$APK_SHA256" ]]; then
        ok=1
        break
      fi
    fi
    sleep 2
  done
  if [[ "$ok" -eq 1 ]]; then
    echo "    [OK]   ${label}: ${url}"
    return 0
  else
    echo "    [WARN] ${label}: manifest not yet matched at ${url}" >&2
    return 1
  fi
}

echo "==> Verifying live unauthenticated manifests"
verify_manifest "GitHub 直连" "$LATEST_MANIFEST_URL"
verify_manifest "gh-proxy" "$MIRROR_GH_PROXY_MANIFEST" || true
verify_manifest "jsdmirror" "$MIRROR_JSDMIRROR_MANIFEST" || true

echo "==> Verifying commit-pinned APK Range probe on jsdmirror"
PROBE_STATUS="000"
for attempt in 1 2 3 4 5; do
  PROBE_STATUS="$(curl -fsSL -r 0-3 -o /dev/null -w "%{http_code}" --max-time 10 "$MIRROR_JSDMIRROR_APK" 2>/dev/null || echo "000")"
  if [[ "$PROBE_STATUS" == "206" ]]; then
    break
  fi
  sleep 2
done
if [[ "$PROBE_STATUS" != "206" ]]; then
  echo "    [FAIL] jsdmirror commit-pinned probe returned HTTP ${PROBE_STATUS}: ${MIRROR_JSDMIRROR_APK}" >&2
  exit 1
fi
echo "    [OK]   jsdmirror Range 0-3 -> HTTP ${PROBE_STATUS}: ${MIRROR_JSDMIRROR_APK}"

echo "==> Release ${TAG_NAME} verified successfully!"
echo "    Release URL:    ${RELEASE_URL}"
echo "    APK URL:        ${MIRROR_JSDMIRROR_APK}"
echo "    APK Commit:     ${APK_COMMIT_SHA}"
echo "    APK SHA-256:    ${APK_SHA256}"
echo "    APK Size:       ${APK_SIZE} bytes"
