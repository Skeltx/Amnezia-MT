#!/usr/bin/env bash
# Downloads the pinned sing-box-lx libbox AAR (AmneziaWG 1.x/2.0/3.x).
# Built from Leadaxe/sing-box-lx v1.14.4-lx.37 with `with_clash_api` so the app can read
# per-tunnel traffic and latency from the local Clash API.
# The AAR is intentionally not stored in git (it is ~120 MB).
set -euo pipefail

VERSION="1.14.4-lx.37"
SHA256="66ce858975ca2273f6be4f8629b1c5388d061cb813ffed2873808d862052e0b0"
URL="https://github.com/Skeltx/Amnezia-MT/releases/download/libbox-${VERSION}-clash/libbox.aar"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEST="$ROOT/ui/libs/libbox.aar"
mkdir -p "$(dirname "$DEST")"

if [ -f "$DEST" ] && echo "$SHA256  $DEST" | sha256sum -c - >/dev/null 2>&1; then
    echo "libbox ${VERSION} already present"
    exit 0
fi

echo "Downloading libbox ${VERSION}..."
curl -L --retry 3 --fail -o "$DEST.tmp" "$URL"
echo "$SHA256  $DEST.tmp" | sha256sum -c -
mv "$DEST.tmp" "$DEST"
echo "libbox ${VERSION} ready at $DEST"
