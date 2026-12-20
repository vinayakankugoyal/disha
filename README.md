# Disha

An ad-free Android app for getting around New York City by **subway**, **Citi Bike** and **on foot**, on a 3D map.

- **3D city map**: real building heights from OpenStreetMap, light and night themes (follows your phone), the subway network drawn in official MTA colours, and a tilted camera lined up with the Manhattan grid.
- **Search on the map**: results drop onto the map as colourful pins while you type, and the map narrows in as the list gets shorter. Pick one and the camera swoops down to it in 3D. Prefer a plain list? One tap in the search bar switches, and it remembers.
- **Subway directions**: computed on your phone from the MTA schedule, using **live train times** when you're leaving now. It shows where to board, which lines also work, the next few trains, transfers, and a leave-by time. You get up to 10 options, covering the lines within a 15-minute walk of the start and of the destination, not just the fastest.
- **Train tuner**: decide how options are ranked. Watch them race as bars along a clock while you set how much a transfer or a walk costs you, or how far you'll walk to a station.
- **Citi Bike**: walks you to the nearest dock with bikes, routes the ride on bike-friendly streets, and picks a drop-off dock with free spaces (live availability). It warns when a ride goes past the 30-minute limit.
- **Walking**: turn-by-turn steps.
- **Navigation mode**: follows you at street level in 3D, with the next instruction at the top.
- **Saved places**: star any place or address and give it a nickname like Home or Work. Saved places sit one tap away under the search bar, come up first when you type their nickname, and show as gold stars on the map.

No accounts, no ads, no Google services, no tracking. Everything it uses is free and public:

| What | Source |
|---|---|
| Map tiles and 3D buildings | [OpenFreeMap](https://openfreemap.org) (OpenStreetMap data) |
| Place search (shops, landmarks, neighbourhoods) | [Photon](https://photon.komoot.io) (OpenStreetMap) |
| Address search (anything starting with a house number) | [NYC GeoSearch](https://geosearch.planninglabs.nyc) (NYC Planning's official address list) |
| Station search | The MTA schedule below, searched on the phone |
| Walking and cycling routes | [Valhalla](https://valhalla1.openstreetmap.de) public server (FOSSGIS) |
| Subway schedule | MTA GTFS, downloaded on first launch and refreshed weekly |
| Live subway times | MTA GTFS-realtime feeds |
| Citi Bike docks | Citi Bike GBFS feed |

## Install

Needs Android 8 or newer.

1. On your phone, open the [latest release](https://github.com/vinayakankugoyal/disha/releases/latest) and download `Disha-v….apk`.
2. Open the downloaded file. Android asks you to allow installing apps from your browser ("Install unknown apps"). Allow it, then tap **Install**.
3. If Play Protect says it doesn't recognise the app, choose to install anyway.

New versions show up on the releases page; install them over the old one and your settings are kept. For automatic updates, add `https://github.com/vinayakankugoyal/disha` in [Obtainium](https://github.com/ImranR98/Obtainium).

## Build

Requires Nix. `shell.nix` provides JDK 17 and the Android SDK:

```sh
nix-shell --run './gradlew assembleRelease'
# -> app/build/outputs/apk/release/app-release.apk  (~24 MB, ARM phones)
```

For a debug build that also runs on x86 emulators: `./gradlew assembleDebug`. The version comes from git: the version code is the commit count and the name is the latest tag.

## Releasing

Tag a commit with a `vX.Y.Z` version and push the tag. GitHub Actions builds the signed APK and publishes it as a release:

```sh
git tag v0.2.0 && git push origin v0.2.0
```

Releases are signed with the Disha key. GitHub has it in the `DISHA_KEYSTORE_B64` and `DISHA_KEYSTORE_PASSWORD` secrets, and local builds read it from `~/.android/disha-release.properties` (`storeFile=…`, `password=…`). Without that file, local release builds use the debug key and can't install over a released version without uninstalling first.

## Limitations

- Public routing and search servers have fair-use limits, which are fine for personal use and a few friends.
- Subway lines in a route are drawn station-to-station rather than along the exact track.
- Fares shown: subway $3.00 (2026). Citi Bike single ride from $4.99, plus a per-minute rate for e-bikes. Check Citi Bike for current pricing.

## Code map

- `app/src/main/assets/map/style.json`: the map style (3D buildings, lighting, route layers). Colours are filled in from `map/MapStyle.kt`.
- `data/`: MTA GTFS import (`GtfsImporter`), live trains (`Realtime`), search (`Geocoder`).
- `routing/`: subway planner (`SubwayRouter`, RAPTOR algorithm), how its options are ranked (`TrainPrefs`), `CitiBike`, `StreetRouter` (Valhalla).
- `ui/`: Compose screens: map, map search (`MapSearch`), directions sheet, Train tuner, navigation.

## License

[MIT](LICENSE). Map data © OpenStreetMap contributors.
