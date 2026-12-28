#!/usr/bin/env bash
set -euo pipefail

REPO_OWNER="JohnTan-vibe"
REPO_NAME="bdu-jwxt-autologin"
REPO_SLUG="${REPO_OWNER}/${REPO_NAME}"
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
APK_URL="https://github.com/${REPO_SLUG}/releases/download/${TAG_NAME}/${APK_ASSET_NAME}"
RELEASE_URL="https://github.com/${REPO_SLUG}/releases/tag/${TAG_NAME}"

python3 - "$TMP_DIR/$MANIFEST_NAME" "$VERSION_CODE" "$VERSION_NAME" "$APK_ASSET_NAME" "$APK_URL" "$APK_SHA256" "$APK_SIZE" "$CHANGELOG" "$PUBLISHED_AT" "$RELEASE_URL" <<'PY'
import json, sys
out_path, vcode, vname, apk_name, apk_url, sha, size, changelog, published_at, release_url = sys.argv[1:]
payload = {
    "versionCode": int(vcode),
    "versionName": vname,
    "apkFileName": apk_name,
    "apkUrl": apk_url,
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

echo "==> Publishing GitHub Release ${TAG_NAME} to ${REPO_SLUG}"
if gh release view "$TAG_NAME" -R "$REPO_SLUG" >/dev/null 2>&1; then
  gh release upload "$TAG_NAME" -R "$REPO_SLUG" --clobber \
    "${TMP_DIR}/${APK_ASSET_NAME}" "${TMP_DIR}/${MANIFEST_NAME}"
  gh release edit "$TAG_NAME" -R "$REPO_SLUG" \
    --title "保院教务系统 ${TAG_NAME}" --notes "$CHANGELOG"
else
  gh release create "$TAG_NAME" -R "$REPO_SLUG" \
    "${TMP_DIR}/${APK_ASSET_NAME}" "${TMP_DIR}/${MANIFEST_NAME}" \
    --title "保院教务系统 ${TAG_NAME}" \
    --notes "$CHANGELOG" \
    --latest
fi

LATEST_MANIFEST_URL="https://github.com/${REPO_SLUG}/releases/latest/download/${MANIFEST_NAME}"
echo "==> Verifying live unauthenticated manifest: ${LATEST_MANIFEST_URL}"
FETCHED_OK=0
for attempt in 1 2 3 4 5; do
  if FETCHED="$(curl -fsSL "$LATEST_MANIFEST_URL" 2>/dev/null)"; then
    FETCHED_SHA="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["sha256"])' <<<"$FETCHED")"
    if [[ "$FETCHED_SHA" == "$APK_SHA256" ]]; then
      FETCHED_OK=1
      break
    fi
  fi
  sleep 2
done

if [[ "$FETCHED_OK" -ne 1 ]]; then
  echo "Warning: latest manifest verification did not match expected SHA-256 yet." >&2
  exit 1
fi

echo "==> Release ${TAG_NAME} verified successfully!"
echo "    Release URL:  ${RELEASE_URL}"
echo "    Manifest URL: ${LATEST_MANIFEST_URL}"
echo "    APK SHA-256:  ${APK_SHA256}"
echo "    APK Size:     ${APK_SIZE} bytes"
