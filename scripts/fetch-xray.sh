#!/usr/bin/env bash
# يحمّل ملف Xray التنفيذي لأندرويد arm64 ويضعه كمكتبة أصلية libxray.so (يُشغَّل كعملية من nativeLibraryDir)
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
D="$ROOT/app/src/main/jniLibs/arm64-v8a"
TMP="$(mktemp -d)"
mkdir -p "$D"
if curl -fsSL -o "$TMP/x.zip" "https://github.com/XTLS/Xray-core/releases/latest/download/Xray-android-arm64-v8a.zip" \
   && unzip -q -o "$TMP/x.zip" xray -d "$TMP" && [ -f "$TMP/xray" ]; then
  cp "$TMP/xray" "$D/libxray.so" && chmod 755 "$D/libxray.so"
  echo "xray جاهز: $(ls -l "$D/libxray.so")"
else
  echo "تحذير: تعذّر تحميل Xray — سيُبنى التطبيق بدون محرك V2Ray"
fi
exit 0
