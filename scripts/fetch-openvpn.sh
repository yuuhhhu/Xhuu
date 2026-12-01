#!/usr/bin/env bash
# يجلب مكتبة ics-openvpn (OpenVPN for Android) ويضع مجلد main في openvpn/ بجذر المشروع.
# شغّله قبل خطوة gradle في GitHub Actions:   - run: bash scripts/fetch-openvpn.sh
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
git clone --depth 1 --recurse-submodules --shallow-submodules https://github.com/schwabe/ics-openvpn.git "$TMP/ics"
rm -rf "$ROOT/openvpn"
cp -r "$TMP/ics/main" "$ROOT/openvpn"
# كتالوج النسخ (libs) الذي تعتمد عليه مكتبة main
mkdir -p "$ROOT/gradle"
[ -f "$ROOT/gradle/libs.versions.toml" ] || cp "$TMP/ics/gradle/libs.versions.toml" "$ROOT/gradle/" 2>/dev/null || true
echo "openvpn/ جاهز: $(ls "$ROOT/openvpn" | tr '\n' ' ')"
