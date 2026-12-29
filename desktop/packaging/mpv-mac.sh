#!/bin/sh
# Fetches mpv for Macs with Apple's own processors into the folder given.
set -eu
name=libmpv-libs_v0.7.3_macos-arm64-video-full.tar.gz
mkdir -p "$1" mpv-mac
gh release download v0.7.3 -R media-kit/libmpv-darwin-build -p "$name" -D mpv-mac --clobber
shasum -a 256 "mpv-mac/$name"
tar -xzf "mpv-mac/$name" -C mpv-mac
find mpv-mac -name '*.dylib' -exec cp {} "$1/" \;
ls -l "$1"
otool -L "$1"/libmpv*.dylib
test -f "$1/libmpv.dylib"
