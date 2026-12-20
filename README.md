# Juno

An Android client for the [MiNERVA Archive](https://minerva-archive.org) — the community mirror of the
Myrient collection. Search the archive, pull **one file** out of the swarm, and save it wherever you
keep your games.

The archive distributes huge collection torrents (a single PlayStation torrent holds 3,400+ files and
half a terabyte). Juno doesn't download collections: it reads the archive's catalogue, opens the
collection torrent, marks every file **except yours** as ignore, and streams just the pieces that
cover it. Then it verifies the dump and copies it to a folder you picked.

```
search ──▶ /v1/api/rom/search ──▶ file id + collection infohash + file index
                                    │
                    /assets/*.torrent (the collection) ──▶ libtorrent, 1 file wanted
                                    │
                          staged in app storage ──▶ MD5 vs the archive record
                                    │
                          copy to your folder (SAF) ──▶ done, staging cleaned
```

<p align="center">
  <img src="docs/home.png" width="32%" alt="Discover" />
  <img src="docs/search.png" width="32%" alt="Search" />
  <img src="docs/detail.png" width="32%" alt="Record" />
</p>

## Features

- **Discover** — a streaming-style home screen: hero record plus shelves for Mario, Sonic, Pokémon,
  Zelda, Final Fantasy and Street Fighter, cached on disk so it opens instantly.
- **Search** — game-first archive search with per-system size filtering (hides tiny stubs,
  soundtracks, videos, manuals, and DLC by default), collection / console / region filters, and
  poster-grid results.
- **Record page** — size, region, maker, CRC32/MD5/SHA-1, "more like this", and a one-tap download.
- **Transfers** — live progress, rate, peer count, pause / resume / retry / cancel, and the
  destination each file went to.
- **Verified dumps** — every completed file is compared against the archive's MD5 before it is
  copied. If the record page is unreachable, Juno falls back to the torrent's own piece hashes and
  says so.
- **Destination of your choice** — built-in folder browser for internal storage and SD cards
  (with folder creation), plus optional auto-sorting into Rocknix/JELOS/ArkOS/Batocera console
  folders.
- **Built-in OTA updates** — checks [GitHub Releases](https://github.com/cloudwithax/juno/releases/latest)
  for new versions, verifies the APK's SHA-256 digest, and launches Android's package installer in-app.
- **Polite by default** — Wi-Fi only (toggleable), optional speed cap, shelf cache with a 6-hour
  freshness window, and 429 back-off so the archive isn't hammered.

## Install

Download `juno-release.apk` from [GitHub Releases](https://github.com/cloudwithax/juno/releases/latest)
and install it on your device (or `adb install juno-release.apk`).
Android 8.0+ / arm64-v8a or x86_64.

## Using it

1. Open **Settings → Save Folder** to browse internal storage or your SD card and pick or create
   a destination folder (grant All-files access when prompted).
2. Find a game (**Home** shelves or **Search**) and open its details page.
3. Tap **Download**. Juno fetches the collection torrent, pulls your single file, verifies its MD5,
   and copies it to your folder (extracting archives automatically where appropriate). Keep the app
   running — a notification shows progress.
4. Rescan your frontend (EmulationStation, ES-DE, Daijisho, Taizi…) to see the new game.

`juno://rom/<id>` opens a record directly, and `magnet:` links are accepted too (Juno then asks the
swarm for metadata instead of using the archive's torrent file).

## Building

```bash
ANDROID_HOME=~/Android/Sdk ./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/
./build_release.sh                                          # signed release, needs keystore.properties
```

Kotlin + Jetpack Compose (Material 3) on top of [libtorrent4j](https://github.com/aldenml/libtorrent4j)
2.1.0-35 (libtorrent 2.0 with the `MkBrr`-built Minerva torrents). Minimum SDK 26, target 35.

### Layout

| Path | What lives there |
|---|---|
| `data/MinervaApi.kt`, `data/GameFilter.kt` | archive client, game-first ranking, per-system size floors, 429 back-off |
| `data/AppUpdater.kt` | GitHub Releases OTA checker, streaming APK download, SHA-256 verification, installer handoff |
| `data/Models.kt`, `data/Store.kt` | records, task journal (`tasks.json`), shelf cache, settings |
| `torrent/TorrentEngine.kt` | one libtorrent session, single-file priorities, resume data |
| `service/DownloadService.kt` | foreground transfer orchestration, verification, direct/SAF copy, archive extraction |
| `ui/DiscoverScreen.kt` | hero + poster shelves |
| `ui/SearchScreen.kt`, `ui/DetailScreen.kt`, `ui/DownloadsScreen.kt` | search grid, title page, queue |
| `ui/SettingsScreen.kt`, `ui/FolderPickerDialog.kt` | settings, SD card auto-sort, built-in folder browser |
| `ui/Poster.kt` | libretro box art / screenshots with monogram fallback covers |

## Verified on device

Tested on a Retroid Pocket 5 (Android 13, arm64) against the live archive:

| Test | Result |
|---|---|
| 65 KB TOSEC file, torrent-file path | downloaded, MD5 matched the record exactly |
| 519 MB PS1 disc (FF VII Disc 1) from a 3,446-file collection torrent | downloaded, MD5 matched |
| 531 MB disc via `magnet:` link (metadata from the swarm, no tracker list in the link) | downloaded, torrent hashes verified |
| Pause → resume mid-transfer | resumed from the byte it stopped at |
| Process killed mid-transfer, app reopened | task restored as *Paused · Interrupted*, resumed to completion |
| Staging cleanup | staging tree and `.parts` caches removed after each save |
| FinalBurn Neo file (`./FinalBurn Neo/msx/galaga.zip`) | collection is named `… - FinalBurn Neo.torrent`, not `… - FinalBurn Neo - msx.torrent`; the second candidate resolved it, MD5 matched |
| Partial record (record endpoint forced down) → download | torrent path derived from the search hit, file saved and hash-verified |
| Leaving a screen mid-load (×3, then reopening) | no stray error text; cancellation no longer surfaces as a failure |

## Bugs found while testing

Each of these was reproduced on the device, fixed, and re-tested:

| Symptom | Cause |
|---|---|
| `.torrent` downloads failed with a bencode error | the response was round-tripped through a UTF-8 string; now fetched as raw bytes |
| Deep link `juno://rom/<id>` hammered the archive and got HTTP 429 | the navigation effect re-ran on every recomposition; now guarded and fired once |
| A paused task vanished from the list | background progress writes and UI writes clobbered each other; the task journal is now updated atomically |
| Magnet links for big collections never resolved | libtorrent4j's default 2 MB metadata cap is too small for ~5 MB collection torrents; raised to 24 MB |
| Progress bar showed 553 MB for a 531 MB file | progress used the torrent-wide wanted byte count; now per-file |
| **"The coroutine scope left the composition" shown as an error** | `runCatching` swallowed the cancellation Compose throws when a screen is disposed, and the UI printed its message. Replaced with `catching`, which rethrows cancellation |
| Partial-record fallback never kicked in | the search-hit index was capped at 256 entries and the home shelves pushed fresh hits out; raised to 4096 |
| Some collections 404'd on the derived torrent path | collections are named either `Group - Shelf.torrent` or `Group.torrent`; both are now tried, with swarm metadata as a last resort |

## Known limitations

- The archive's `/rom` record endpoint is sometimes very slow (and occasionally unreachable). Juno
  times out after 40 s, offers *Try again*, and still downloads via the derived torrent path.
- Cold archive searches can take 30–120 seconds; results are cached per query for the session.
- Collection torrents can be enormous, so the app needs the same free space again while staging.
- No seeding (yet) — Juno stops the torrent when your file is saved.
- If the record page is unreachable but you arrived from search, Juno shows a partial record and
  still downloads — verified by torrent hashes instead of MD5.

## Legal

Juno is a client. It downloads what you ask it to download from a public archive. Dumps are
copyrighted; assume you own what you're fetching. The archive stays alive because people seed —
consider keeping a torrent client running for the collections you take from.
