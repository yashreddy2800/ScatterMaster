#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
MAC_DIR="$ROOT_DIR/ScatterMasterMac"
VERSION="$(tr -d '[:space:]' < "$ROOT_DIR/VERSION")"
BUNDLE_VERSION="${VERSION%%-*}"
DIST_DIR="$ROOT_DIR/dist"
APP_BUNDLE="$DIST_DIR/ScatterMasterMac.app"

echo "Building ScatterMasterMac v$VERSION (release)..."
cd "$MAC_DIR"
swift build -c release

BIN_PATH="$(swift build -c release --show-bin-path)/ScatterMasterMac"
if [[ ! -f "$BIN_PATH" ]]; then
  echo "Error: compiled binary not found at $BIN_PATH" >&2
  exit 1
fi

rm -rf "$APP_BUNDLE"
mkdir -p "$APP_BUNDLE/Contents/MacOS" "$APP_BUNDLE/Contents/Resources"
cp "$BIN_PATH" "$APP_BUNDLE/Contents/MacOS/ScatterMasterMac"
chmod +x "$APP_BUNDLE/Contents/MacOS/ScatterMasterMac"

cat > "$APP_BUNDLE/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleDevelopmentRegion</key>
    <string>en</string>
    <key>CFBundleExecutable</key>
    <string>ScatterMasterMac</string>
    <key>CFBundleIdentifier</key>
    <string>com.scattermaster.mac</string>
    <key>CFBundleInfoDictionaryVersion</key>
    <string>6.0</string>
    <key>CFBundleName</key>
    <string>ScatterMaster</string>
    <key>CFBundlePackageType</key>
    <string>APPL</string>
    <key>CFBundleShortVersionString</key>
    <string>$BUNDLE_VERSION</string>
    <key>CFBundleVersion</key>
    <string>3</string>
    <key>LSMinimumSystemVersion</key>
    <string>14.0</string>
    <key>NSHighResolutionCapable</key>
    <true/>
</dict>
</plist>
PLIST

mkdir -p "$DIST_DIR"
cd "$DIST_DIR"
rm -f "ScatterMasterMac-v$VERSION-macos.zip"
zip -rq "ScatterMasterMac-v$VERSION-macos.zip" "ScatterMasterMac.app"

echo "Packaged:"
echo "  App bundle: $APP_BUNDLE"
echo "  Archive:    $DIST_DIR/ScatterMasterMac-v$VERSION-macos.zip"
