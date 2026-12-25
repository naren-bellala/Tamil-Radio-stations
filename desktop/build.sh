#!/bin/bash
# Builds the Mac app for Apple chips (arm64) and Intel (x64) into dist/, on a Mac or Linux.
# RCODESIGN: path to rcodesign (github.com/indygreg/apple-platform-rs), needed off a Mac: Apple
# chips only run signed apps. This signature is "ad hoc": it has no Apple Developer ID.
set -euo pipefail
cd "$(dirname "$0")"
node lib.test.js
rm -rf ./dist ./player
mkdir -p player dist
(cd ../docs && cp -r index.html privacy.html *.js *.css icons logos radio ../desktop/player/)
build() {
  npx electron-packager . Vaanoli --platform=darwin --arch="$1" --out=dist --asar --overwrite --quiet \
    --app-bundle-id=com.chennaivanoli.radio --app-category-type=public.app-category.music \
    --icon=icons/Vaanoli.icns --extend-info=Info.plist --ignore='^/dist' --ignore='test\.js$' --ignore='build\.sh$' --ignore='Info\.plist$' --ignore='README' \
    --app-copyright="Station names and logos belong to their owners"
  local app="dist/Vaanoli-darwin-$1/Vaanoli.app"
  if command -v codesign >/dev/null; then codesign --force --deep --sign - "$app"; else "${RCODESIGN:-rcodesign}" sign "$app" >"dist/sign-$1.log" 2>&1 || { tail "dist/sign-$1.log"; exit 1; }; fi
  (cd "dist/Vaanoli-darwin-$1" && zip -qry "../Vaanoli-mac-$2.zip" Vaanoli.app)      # -y keeps the links inside the app
}
build arm64 apple-chip & a=$!
build x64 intel & b=$!
wait $a; wait $b
ls -la dist/*.zip
