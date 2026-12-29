#!/bin/sh
# Copies mpv and what it needs from this Ubuntu into the folder given, so the app works on systems without mpv.
# Left out: the C library, graphics drivers and the few others that must be the system's own.
set -eu
into=$1
mkdir -p "$into"
own='^(ld-linux.*|lib(c|m|mvec|dl|rt|pthread|resolv|anl|util|stdc\+\+|gcc_s|GL|EGL|GLX|GLdispatch|OpenGL|GLESv2|drm|gbm|xcb|X11|X11-xcb|asound|fontconfig|freetype|expat|uuid|z))\.so'
mpv=$(ldconfig -p | awk '$1 == "libmpv.so.2" { print $NF; exit }')
[ -n "$mpv" ] || { echo "Install libmpv2 first" >&2; exit 1; }
cp -L "$mpv" "$into/"
ldd "$mpv" | awk '$2 == "=>" && $3 ~ /^\// { print $1, $3 }' | while read -r name file; do
  echo "$name" | grep -Eq "$own" || cp -L "$file" "$into/$name"
done
chmod u+w "$into"/*
# They look for each other beside themselves, wherever the app is.
patchelf --set-rpath '$ORIGIN' "$into"/*
if LD_LIBRARY_PATH= ldd "$into/libmpv.so.2" | grep "not found"; then exit 1; fi
du -sh "$into"
