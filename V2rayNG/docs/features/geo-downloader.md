# Geo Downloader

## Current Model

`UserAssetActivity` is a geo-only screen and is opened directly from the main drawer menu.

The UI is intentionally minimal:

- centered status text
- centered action button
- toolbar progress bar while download is running

The screen no longer exposes:

- generic asset list
- manual asset add/edit flows
- source selector

Geo source selection is backend-driven and stored internally via `pref_geo_files_sources`.

## Menu Entry

The drawer contains a dedicated `Geo files` item.

The item shows current status as a subtitle:

- `Geo files loaded`
- `Geo files missing`

The previous nested access through advanced settings is no longer used.

## Status Semantics

Geo files are considered present only when every required file exists in the user asset directory.

Current status rules:

- `Geo files loaded`: all required files exist
- `Geo files missing`: at least one required file is absent

The screen action button changes with status:

- `Download geo files`: files are missing
- `Refresh geo files`: files already exist

There is no separate concept of built-in or default geo files anymore.

The APK does not ship bundled geo files, and geo status is not derived from any APK asset fallback.

## Required Files

Default required files:

- `geoip.dat`
- `geosite.dat`
- `geoip-only-cn-private.dat`

The backend may override the required file list through backend geo selection state.

## Download Policy

Download flow is implemented by `GeoDownloaderRepository`.

Behavior:

1. Resolve the effective geo source.
2. Build URLs for required files.
3. If core is running, try download through the local proxy first.
4. If proxy download fails, retry direct.
5. If core is not running, use direct download.
6. Replace target files atomically through a temp file.

This is the current policy:

- `proxy first + direct fallback`

## Download Triggers

Geo download is no longer tied to the geo screen.

Current triggers:

1. Manual trigger from `UserAssetActivity`
2. Automatic trigger on app launch when required files are missing
3. Automatic trigger when the user selects a routing mode that requires geo files

The shared entry points live in `GeoDownloaderCoordinator`:

- `ensureGeoFiles(...)`
- `refreshGeoFiles(...)`
- `ensureGeoFilesInBackground(...)`

This keeps startup, routing and manual refresh on the same flow.

## Timeout

Geo file download timeout is `3 minutes` (`180000 ms`) per file.

This timeout applies to the actual network download, not only to UI state.

## Storage

Downloaded geo files are stored in the user asset directory returned by `Utils.userAssetPath(context)`.

Downloader state is stored separately in `GeoDownloaderStateStore`:

- selected source
- last update time
- last status
- last error
- bootstrap completion flag

## Legacy Cleanup

The old APK asset bootstrap path for geo files has been removed from the runtime flow.

Removed behavior:

- copying `geoip.dat` / `geosite.dat` / `geoip-only-cn-private.dat` from `app/src/main/assets`
- using `UserAssetActivity` as a generic asset management screen
- selecting geo source from the screen UI
- requiring the geo screen to be open in order to start download

Remaining source selection is internal and used by backend/scheduler logic only.

## Main Code Paths

- `app/src/main/java/com/v2ray/ang/ui/MainActivity.kt`
- `app/src/main/java/com/v2ray/ang/ui/UserAssetActivity.kt`
- `app/src/main/java/com/v2ray/ang/viewmodel/UserAssetViewModel.kt`
- `app/src/main/java/com/v2ray/ang/geodownloader/GeoDownloaderCoordinator.kt`
- `app/src/main/java/com/v2ray/ang/geodownloader/GeoFilesManager.kt`
- `app/src/main/java/com/v2ray/ang/geodownloader/GeoDownloaderRepository.kt`
- `app/src/main/java/com/v2ray/ang/geodownloader/GeoDownloaderScheduler.kt`
