# Cuttle Cinema

Cuttle Cinema is an Android app for films and shows from sources you add yourself. It comes with nothing to watch built in.
It's one of the [Cuttle Apps](https://shoalapps.github.io), and shares its layout and Material You style with
[CuttleTube](https://github.com/ShoalApps/cuttletube).

It's at an early stage and this repository is private. Releases go to phones that have been given a code: see [Releases](#releases).

## What it does

- Takes Stremio add-on links, which Nuvio uses too. Paste one, or press Install on an add-on's page
- Puts every source's categories on Home, each in its own row that loads by itself, so a slow source doesn't hold up the rest
- Merges the same film or episode by its IMDb id and lists every source's versions on its page
- Lets you reorder sources and hide categories
- Carries on where you left off, whichever source you used
- Plays with [mpv](https://mpv.io), with background play, a mini player, speed control, and a choice of sound and subtitles

It doesn't play torrents. It doesn't run Nuvio plugins either: they're code from other people, where an add-on only
answers questions over the web.

An add-on sees what you look up and play with it. Its link can contain your own keys, so the app leaves links out of
Android's cloud backup and shows only the site's name.

## Working on it

You need JDK 17 and the Android SDK.

- `./gradlew testDebugUnitTest` runs the unit tests on your computer.
- `./gradlew connectedDebugAndroidTest` uses the app on a phone or emulator, with two small add-ons running on the device.
  One is slow and partly broken on purpose.

Everything that can offer films and shows is a [`Source`](app/src/main/java/io/github/shoalapps/cuttlecinema/data/Source.kt):
it has categories, search, details and versions. `AddonSource` is the only one so far. Another kind of source needs its own
`Source`, somewhere to add it in the Sources tab, and storage in `Store`. The rest of the app doesn't need to know.

## Releases

Every push to `main` builds the app, signs it with the Cuttle Apps release key, publishes it as `build-<n>` and puts an encrypted
description of it on the `channel` branch. [Cuttle Apps](https://github.com/ShoalApps/cuttleapps) reads that every hour on phones
where the app's code has been added, and its public code doesn't name this app. Without the signing secrets, the workflow only
builds and tests.

`tools/enrol.sh` makes the code. It asks for a GitHub token that can only read this repository, and a passphrase. Then in
Cuttle Apps, go to Settings > Add a private app. The token is in the code, so treat the code and passphrase like a password and
send them separately.

The workflow needs these repository secrets: `CHANNEL_KEY`, and CuttleTube's `SHOAL_KEYSTORE_BASE64`, `SHOAL_KEYSTORE_PASSWORD` and
`SHOAL_KEY_ALIAS`.

### Why mpv

CuttleTube uses Media3, which mostly relies on the formats a phone supports. Films often use ones that phones lack, such as
Dolby Digital Plus and TrueHD. mpv has FFmpeg's decoders built in, so there are no codecs to download. It adds about 12 MB to the
app, which comes to about 15 MB on most phones.

## Next

1. A test of BBC iPlayer
2. Jellyfin, Emby and Silo
3. Trakt, with comments under the description
4. Plex, playlists and network shares

## AI disclosure

This app was mostly made by AI. Claude, from Anthropic, wrote most of the code, the tests and this README. Parts of the layout and
player were adapted from CuttleTube.

## Licence

[GPL-3.0](LICENSE). The app includes [libmpv-android](https://github.com/jarnedemeulemeester/libmpv-android), mpv and FFmpeg,
which have their own licences.
