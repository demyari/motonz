# MotoNZ Ride for Android · 0.4.0

Native Kotlin app for stationary evaluation on Android 8 or newer. The web version in the repository root is independent.

The test build installs as **MotoNZ Ride** (nz.motonz.ride) alongside 0.3.x. The previous signing key was unavailable. Keep the older installation to retain its private data. GPX export and import can transfer a track, without turn instructions or saved profiles.

## First run

On first launch, choose **Precise** and **While using the app** for live location. The GPS button at the lower right shows permission, device location and signal status. Tap it to centre on your position, retry permission or open settings. Search and manual planning still work if you decline. With permission, MotoNZ listens for GPS while the app is visible. Only an active ride continues tracking in the background. The map and live guidance require fixes within 25 metres and no more than six seconds old.

Allow roughly 200 MB free after installation. The app unpacks the bundled New Zealand roads and terrain into private storage on first launch, verifies the archive and opens the index. No additional download is required. Open **Explore → View ride → Preview** to try Hūnua backroads, or select another featured route using the arrows. The original Pukekohe to Hamilton simulation is in Ride settings. Scrub the route, play it, jump ahead to a turn or switch between the 2D view and five 3D motorcycle markers. Simulation does not start the location service or feed positions into real guidance.

Tap **Search places or addresses** to find streets, house numbers, towns and mapped businesses offline. Try “296A Dominion Road”, “BP Bombay” or “Hunua”. Shortcuts list nearby fuel, cafés and lookouts. Distances use GPS if available or the map centre. Area labels may be estimated from the nearest mapped settlement. Tap a result to show its pin, bookmark it or choose Directions. Press and hold the map to drop a pin. Regional map detail varies with zoom level. Coverage is limited to mapped features in the NZ extract.

In **Plan**, tap the start row to choose a location without GPS. Select a destination, add any stops and choose **Find route**. A destination may snap to a nearby road. Check the endpoint before riding. For a stationary test, grant precise location, then choose **Start ride**. The ride display opens while the phone acquires a fix. Instructions stay paused until a fresh position matches the route. If the start is elsewhere, **Route to start** uses offline roads to add a connecting leg. Check the extra distance and your fuel. For a resumed ride away from the checkpoint, **Replan remaining stops** calculates a new route to the remaining stops. An imported track has no automatic connector. If you are too far from mapped roads, wait near the start instead. The optional **Search online** action sends the query to Android’s geocoder. Selecting online routing sends the start, destination and any stops to the public Valhalla demo service. Use this only for light testing. Arrange suitable service hosting before distribution.

## Planning

- Choose Direct, Scenic, Twisty or Technical. Avoiding highways is a preference. The sealed setting excludes known unpaved roads offline, but unknown surfaces may still be returned.
- Add up to 15 stops or set a local home location. Round trips start at the selected place or GPS fix and use their own offline waypoints. Their length and direction are approximate. Routes can overlap or fail when the local road network or search budget is insufficient.
- Save motorcycle profiles with a preferred petrol grade and reserve. Enter the estimated range left before planning refills. The ride fuel planner only offers mapped matches for that grade. Selecting a stop recalculates the detour and checks the distance to the stop. A full refill is assumed at each matching stop. Verify actual grade, access, opening hours and range independently.
- Enable **Include forecast, wind and NZTA reports** once on the overview to include these in future route summaries and guidance. Switch it off on an overview to disable future requests. While enabled, Open-Meteo receives rounded route samples even when the active ride runs in the background. Forecast times estimate travel without breaks. The live panel shows the nearest sample. GPX tracks use a single forecast point. Forecast gusts from 60 km/h or rain chances from 70% trigger advisory prompts. These app thresholds are not official warnings. Forecasts normally refresh every 15 minutes and expire after 30 minutes.
- The same option loads NZTA highway events every 10 minutes while riding. Reports near the route can relate to adjacent roads and expire after 15 minutes or at the reported end. They never block roads in the router.
- Offline camera alerts use 111 mapped OpenStreetMap speed camera points in the bundled 22 December 2026 extract. Sites within 40 m of the route can trigger a prompt up to 550 m ahead. Direction and lane are unknown. This list is incomplete. Spoken alerts defer to turn instructions.
- GPX import accepts one NZ track segment or route up to 5 MB and 60,000 points. Imported tracks provide a line without inferred turns or rerouting.

## Riding and recovery

The foreground location service handles GPS and speech while the phone is locked. Use an installed English voice for offline speech. Elevated GPS uncertainty or a significant deviation pauses guidance. Optional rerouting uses the selected routing mode and remaining stops. Online rerouting can transmit location in the background. Recheck fuel after changes. End the ride from the screen or notification.

Auto dim waits for 18 seconds of movement with the next manoeuvre at least 850 metres away. The screen brightens by 650 metres, when slowing to a stop, when guidance pauses or when an advisory appears. Tap the dimmed map to stay lit, or toggle the display control. The panel shows GPS speed, mapped limit when available, the next manoeuvre, remaining distance and estimated arrival. Switch between 2D and 3D during guidance. **Ride display** selects the default marker or 2D mode. The 3D scene uses projected geometry, simplified building heights and coarse relief. Roads and the navigation overlay are drawn above terrain. The map and matcher are experimental. In particular, crossings, divided roads, conditional access, turn restrictions and speed changes may be missing or misinterpreted. Follow posted signs and do not rely on this build for riding.

Rides are stored locally with a recovery point updated about every 20 seconds during valid guidance. Reopening checks the stored route checksum. Resuming needs a fresh nearby fix. Removing a route does not delete exported GPX copies.

## Rebuild

From this directory, install Python 3, osmium 4.4, Pillow, SciPy and Shapely 2, plus unzip and sha256sum. Use a New Zealand OSM PBF extract from [Geofabrik](https://download.geofabrik.de/australia-oceania/new-zealand.html). Run the following in a Bash shell.

```sh
bash tools/make_map.sh /path/to/new-zealand.osm.pbf
gradle :app:testDebugUnitTest :app:assembleDebug
```

The map generator needs several GB of memory and network access for Mapzen terrain tiles. Check the terrain log for missing tiles. The regional geometry and indexed search data are generated by the scripts under tools. The bundled featured route fixtures under tools/rides are derived from the NZ OSM extract under ODbL 1.0. The archive and digest are generated assets excluded from Git. Generate them before packaging. Gradle uses JDK 17, Gradle 8.11.1 and Android SDK 35. The build output is app/build/outputs/apk/debug/app-debug.apk. Keep signing material outside Git.

The Android workflow also installs the package into an Android 15 emulator and checks a featured ride with simulated Pukekohe coordinates. The GPS tests use Robolectric with simulated locations and require the generated NZ map archive. Unit tests cover routing, GPS quality, recovery, GPX, station matching, weather and event filtering, archive installation and motorcycle geometry. Before use on the road, verify permission denial and recovery, screen-off GPS, speech, power consumption, offline restart, deviation and tunnel recovery on a physical device. Test while stationary with simulated location input first.

## Credits

Map data and fixture © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) via Geofabrik, available under ODbL 1.0. The derived map database is distributed as assets/nz.zip inside the APK, including attribution and data date. Terrain from [Mapzen Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) includes NASA JPL and NOAA data. See [terrain credits](https://github.com/tilezen/joerd/blob/master/docs/attribution.md). Online routing by Valhalla. Weather by [Open-Meteo](https://open-meteo.com/) under CC BY 4.0. Highway information by NZTA.
