#!/bin/sh
# Makes one file that runs on most Linux systems: appimage.sh <the app's folder> <appimagetool> <result>
set -eu
here=$(dirname "$0")
dir=$(mktemp -d)/CuttleCinema.AppDir
mkdir -p "$dir"
cp -r "$1" "$dir/app"
cp "$here/../icon.png" "$dir/cuttlecinema.png"
cp "$here/../icon.png" "$dir/.DirIcon"
cp "$here/cuttlecinema.desktop" "$dir/"
cat > "$dir/AppRun" <<'RUN'
#!/bin/sh
exec "$(dirname "$(readlink -f "$0")")/app/bin/CuttleCinema" "$@"
RUN
chmod +x "$dir/AppRun"
# The tool is an AppImage too, and the builder has no FUSE.
ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$2" --no-appstream "$dir" "$3"
