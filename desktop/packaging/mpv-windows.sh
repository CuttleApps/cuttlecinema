#!/bin/sh
# Fetches mpv for Windows into the folder given. Its builders are linked from mpv.io and keep only
# recent versions, so this takes the newest and checks it against what GitHub says it received.
set -eu
from=shinchiro/mpv-winbuild-cmake
mkdir -p "$1" mpv-windows
gh api "repos/$from/releases/latest" --jq '.assets[] | select(.name | test("^mpv-dev-x86_64-[0-9].*7z$")) | [.name, .digest] | @tsv' | tr -d '\r' > mpv-windows/newest
name=$(cut -f1 mpv-windows/newest); sum=$(cut -f2 mpv-windows/newest)
echo "$name $sum"
gh release download -R "$from" -p "$name" -D mpv-windows --clobber
echo "${sum#sha256:}  mpv-windows/$name" | sha256sum -c -
7z e -y "-o$1" "mpv-windows/$name" libmpv-2.dll
test -f "$1/libmpv-2.dll"
