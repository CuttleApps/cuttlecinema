#!/bin/bash
# Makes the code that adds Cuttle Cinema to Cuttle Apps. Nothing you type is shown, saved or sent.
set -euo pipefail
cd "$(dirname "$0")"
repo=ShoalApps/cuttlecinema
key=${CHANNEL_KEY_FILE:-$HOME/.local/share/cuttlecinema/channel.key}
[ -f "$key" ] || { echo "The channel key isn't at $key"; exit 1; }
command -v java >/dev/null || . "$HOME/.local/share/android-dev/env.sh"
manifest="https://api.github.com/repos/$repo/contents/latest.bin?ref=channel"

echo "Make a token at https://github.com/settings/personal-access-tokens/new"
echo "Resource owner: ShoalApps. Only select repositories: cuttlecinema. Permissions: Contents, read-only."
read -rsp "Token: " ENROL_TOKEN; echo
status=$(curl -s -o /dev/null -w '%{http_code}' -K - "https://api.github.com/repos/$repo" <<< "header = \"Authorization: Bearer $ENROL_TOKEN\"")
[ "$status" = 200 ] || { echo "GitHub answered $status, so that token can't read $repo"; exit 1; }
read -rsp "Passphrase, at least 12 characters: " ENROL_PASSPHRASE; echo
read -rsp "The same again: " again; echo
[ "$ENROL_PASSPHRASE" = "$again" ] || { echo "Those don't match"; exit 1; }
export ENROL_TOKEN ENROL_PASSPHRASE
code=$(java PrivateRelease.java enrol --name "Cuttle Cinema" --package io.github.shoalapps.cuttlecinema --manifest-url "$manifest" --key-file "$key")
echo; echo "$code"; echo
if command -v qrencode >/dev/null; then qrencode -t ANSIUTF8 "$code"; echo "Scan that with your phone's camera and copy the text, or send yourself the line above."; fi
echo "In Cuttle Apps: Settings > Add a private app."
