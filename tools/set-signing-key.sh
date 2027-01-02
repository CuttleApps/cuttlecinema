#!/bin/bash
# Finds the key every Cuttle app is signed with, checks it's the right one, gives it to this repository's
# release workflow and starts a release. Give it a file or folder to look in, or it looks everywhere.
# Nothing is shown or saved. The key only goes to GitHub, as encrypted repository secrets.
set -euo pipefail
repo=CuttleApps/cuttlecinema
# RELEASE_CERT_SHA256 in Cuttle Apps' Catalog.kt
wanted=2BA3700D9C8733489CF865E962E0DAD438C00C62DA9B4A89B44ACB4E6325ACF4
command -v keytool >/dev/null || . "$HOME/.local/share/android-dev/env.sh"
GH_TOKEN=$(gh auth token -u calamityCocoa); export GH_TOKEN

echo "Looking for keystores..."
[ $# -gt 0 ] || set -- "$HOME" /mnt /media /run/media
mapfile -t files < <(find "$@" \( -name .snapshots -o -name node_modules \) -prune -o -type f \
  \( -iname '*.jks' -o -iname '*.keystore' -o -iname '*.p12' -o -iname '*.pfx' \) ! -name debug.keystore ! -name user.keystore -print 2>/dev/null)
[ ${#files[@]} -gt 0 ] || { echo "None found. Plug in the drive or copy over the file that has it, then run this again."; exit 1; }
printf '  %s\n' "${files[@]}"
read -rsp "Keystore password: " STORE_PASSWORD; echo; export STORE_PASSWORD

for file in "${files[@]}"; do
  alias=$(keytool -J-Duser.language=en -list -v -keystore "$file" -storepass:env STORE_PASSWORD 2>/dev/null | tr -d ':' \
    | awk -v want="$wanted" '/^Alias name/ {sub(/^Alias name */, ""); name=$0} /SHA256 / && index($0, want) {print name; exit}') || true
  [ -n "$alias" ] || continue
  echo "Found it: $file"
  base64 -w0 "$file" | gh secret set SHOAL_KEYSTORE_BASE64 -R "$repo"
  printf %s "$STORE_PASSWORD" | gh secret set SHOAL_KEYSTORE_PASSWORD -R "$repo"
  printf %s "$alias" | gh secret set SHOAL_KEY_ALIAS -R "$repo"
  gh workflow run build.yml -R "$repo" --ref main
  echo "Done. The first signed release is building."
  exit 0
done
echo "None of those is the Cuttle Apps key, or the password is wrong."
exit 1
