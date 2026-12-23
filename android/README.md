# MotoNZ for Android · 0.2.0

Native Kotlin app for stationary evaluation on Android 8 or newer. The web version in the repository root is independent.

## First run

Allow roughly 150 MB free after installation. The app unpacks the bundled New Zealand roads and terrain into private storage on first launch, verifies the archive and opens the index. No additional download is required. Select **Try a sample ride** and then **Preview ride** to explore Pukekohe to Hamilton without location access. Scrub the route, play it, jump ahead to a turn or switch between the 2D view and five 3D motorcycle markers. Simulation does not start the location service or feed positions into real guidance.

For live testing, enable precise location and choose **Use GPS**. Offline town search and NZ coordinates use the installed map. Online address search uses Android’s geocoder. Selecting online routing sends the start, destination and any stops to the public Valhalla demo service. Use this only for light testing. Arrange suitable service hosting before distribution.

## Planning

- Choose Direct, Scenic, Twisty or Technical. Avoiding highways is a preference. The sealed setting excludes known unpaved roads offline, but unknown surfaces may still be returned.
- Add up to 15 stops or set a local home location. Round trips start at the current fix and use their own offline waypoints. Their length and direction are approximate. Routes can overlap or fail when the local road network or search budget is insufficient.
- Save motorcycle profiles with a preferred petrol grade and reserve. Enter the estimated range left before planning refills. Station search only offers mapped matches for that grade. Selecting a stop recalculates the detour and checks the distance to the stop. A full refill is assumed at each matching stop. Verify actual grade, access, opening hours and range independently.
- The optional forecast sends rounded points to Open-Meteo. Times assume immediate departure without breaks. The NZTA button downloads a national events feed and matches nearby active reports. Results can be incomplete or relate to adjacent roads. Nearby event prompts expire after 15 minutes or at the event end. They do not block roads in the router.
- GPX import accepts one NZ track segment or route up to 5 MB and 60,000 points. Imported tracks provide a line without inferred turns or rerouting.

## Riding and recovery

The foreground location service handles GPS and speech while the phone is locked. Use an installed English voice for offline speech. Elevated GPS uncertainty or a significant deviation pauses guidance. Optional rerouting uses the selected routing mode and remaining stops. Online rerouting can transmit location in the background. Recheck fuel after changes. End the ride from the screen or notification.

Glance dims the screen and hides the moving map between manoeuvres. **Ride display** selects the default marker or 2D mode. The 3D scene uses projected geometry, simplified building heights and coarse relief. Roads and the navigation overlay are drawn above terrain. The map and matcher are experimental. In particular, crossings, divided roads, conditional access, turn restrictions and speed changes may be missing or misinterpreted. Follow posted signs and do not rely on this build for riding.

Rides are stored locally with a recovery point updated about every 20 seconds during valid guidance. Reopening checks the stored route checksum. Resuming needs a fresh nearby fix. Removing a route does not delete exported GPX copies.

## Rebuild

From this directory, install Python 3, osmium 4.4 and Pillow, plus unzip and sha256sum. Use a New Zealand OSM PBF extract from [Geofabrik](https://download.geofabrik.de/australia-oceania/new-zealand.html). Run the following in a Bash shell.

```sh
bash tools/make_map.sh /path/to/new-zealand.osm.pbf
gradle :app:testDebugUnitTest :app:assembleDebug
```

The map generator needs several GB of memory and network access for Mapzen terrain tiles. Check the terrain log for missing tiles. The archive and digest are generated assets excluded from Git. Generate them before packaging. Gradle uses JDK 17, Gradle 8.11.1 and Android SDK 35. The build output is app/build/outputs/apk/debug/app-debug.apk. Keep signing material outside Git.

Unit tests cover routing, GPS quality, recovery, GPX, station matching, weather and event filtering, archive installation and motorcycle geometry. Before use on the road, verify permission denial and recovery, screen-off GPS, speech, power consumption, offline restart, deviation and tunnel recovery on a physical device. Test while stationary with simulated location input first.

## Credits

Map data and fixture © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) via Geofabrik, available under ODbL 1.0. The derived map database is distributed as assets/nz.zip inside the APK, including attribution and data date. Terrain from [Mapzen Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) includes NASA JPL and NOAA data. See [terrain credits](https://github.com/tilezen/joerd/blob/master/docs/attribution.md). Online routing by Valhalla. Weather by [Open-Meteo](https://open-meteo.com/) under CC BY 4.0. Highway information by NZTA.
