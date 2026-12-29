#!/bin/sh
# Fetches mpv for Macs with Apple's own processors into the folder given.
set -eu
name=libmpv-libs_v0.7.3_macos-arm64-video-full.tar.gz
mkdir -p "$1" mpv-mac
gh release download v0.7.3 -R media-kit/libmpv-darwin-build -p "$name" -D mpv-mac --clobber
echo "9bb168ec908b4801f4231f411e3278a0aea644a2b03ce375c880d2813ab7f949  mpv-mac/$name" | shasum -a 256 -c -
tar -xzf "mpv-mac/$name" -C mpv-mac
find mpv-mac -name '*.dylib' -exec cp {} "$1/" \;
# They look for each other beside themselves. A changed file has to be signed again to load at all.
for file in "$1"/*.dylib; do
  chmod u+w "$file"
  install_name_tool -add_rpath @loader_path "$file"
  codesign --force --sign - "$file"
done
test -f "$1/libmpv.dylib"
