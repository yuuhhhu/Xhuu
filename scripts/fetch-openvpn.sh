#!/usr/bin/env bash
# يجلب ics-openvpn بإصدار متوافق مع AGP 8.7 / Gradle 8.9 ويحوّل وحدة main (تطبيق) إلى مكتبة داخل openvpn/
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
git clone --filter=blob:none --no-checkout https://github.com/schwabe/ics-openvpn.git "$TMP/ics"
cd "$TMP/ics"
SHA="$(git rev-list -1 --before='2025-01-15' HEAD)"
echo "ics-openvpn commit: $SHA"
git checkout -q "$SHA"
git submodule update --init --recursive --depth 1 --jobs 4 || git submodule update --init --recursive
rm -rf "$ROOT/openvpn"
cp -r main "$ROOT/openvpn"
mkdir -p "$ROOT/gradle"
if [ -f gradle/libs.versions.toml ]; then cp gradle/libs.versions.toml "$ROOT/gradle/libs.versions.toml"; fi
python3 "$ROOT/scripts/patch-openvpn.py" "$ROOT/openvpn"
echo "openvpn/ جاهز: $(ls "$ROOT/openvpn" | tr '\n' ' ')"
bash "$ROOT/scripts/fetch-xray.sh" || true
