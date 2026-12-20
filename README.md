# Disha

An ad-free Android app for getting around New York City by **subway**, **Citi Bike** and **on foot**, on a 3D map.

- **3D city map**: real building heights from OpenStreetMap, light and night themes (follows your phone), the subway network drawn in official MTA colours, and a tilted camera lined up with the Manhattan grid.
- **Subway directions**: computed on your phone from the MTA schedule, using **live train times** when you're leaving now. It shows where to board, which lines also work, the next few trains, transfers, and a leave-by time.
- **Citi Bike**: walks you to the nearest dock with bikes, routes the ride on bike-friendly streets, and picks a drop-off dock with free spaces (live availability). It warns when a ride goes past the 30-minute limit.
- **Walking**: turn-by-turn steps.
- **Navigation mode**: follows you at street level in 3D, with the next instruction at the top.

No accounts, no ads, no Google services, no tracking. Everything it uses is free and public:

| What | Source |
|---|---|
| Map tiles and 3D buildings | [OpenFreeMap](https://openfreemap.org) (OpenStreetMap data) |
| Place search | [Photon](https://photon.komoot.io) (OpenStreetMap) |
| Walking and cycling routes | [Valhalla](https://valhalla1.openstreetmap.de) public server (FOSSGIS) |
| Subway schedule | MTA GTFS, downloaded on first launch and refreshed weekly |
| Live subway times | MTA GTFS-realtime feeds |
| Citi Bike docks | Citi Bike GBFS feed |

## Build

Requires Nix. `shell.nix` provides JDK 17 and the Android SDK:

```sh
nix-shell --run './gradlew assembleRelease'
# -> app/build/outputs/apk/release/app-release.apk  (~24 MB, ARM phones)
```

For a debug build that also runs on x86 emulators: `./gradlew assembleDebug`.

## Install on your phone

Either:

- **USB**: turn on Developer options and USB debugging on the phone, then run `adb install app/build/outputs/apk/release/app-release.apk`.
- **Copy the file**: send `app-release.apk` to the phone, open it, and allow "Install unknown apps" for the app you opened it with.

The release APK is signed with the local debug key. That's fine for personal use, but if you reinstall from a different machine you'll have to uninstall first.

## Limitations

- Public routing and search servers have fair-use limits, which are fine for one person's use.
- Subway lines in a route are drawn station-to-station rather than along the exact track.
- Fares shown: subway $3.00 (2026). Citi Bike single ride from $4.99, plus a per-minute rate for e-bikes. Check Citi Bike for current pricing.

## Code map

- `app/src/main/assets/map/style.json`: the map style (3D buildings, lighting, route layers). Colours are filled in from `map/MapStyle.kt`.
- `data/`: MTA GTFS import (`GtfsImporter`), live trains (`Realtime`), search (`Geocoder`).
- `routing/`: subway planner (`SubwayRouter`, RAPTOR algorithm), `CitiBike`, `StreetRouter` (Valhalla).
- `ui/`: Compose screens: map, search, directions sheet, navigation.
