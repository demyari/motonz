# MotoNZ Rider for Android · 0.7.0

Native Kotlin app for stationary evaluation on Android 8 or newer. The web version in the repository root is independent.

The test build installs as **MotoNZ Rider** (nz.motonz.rider) alongside earlier test builds. The previous signing key was unavailable. Keep the older installation to retain its private data. GPX export and import can transfer a track, without turn instructions or saved profiles.

## First run

On first launch, choose **Precise** and **While using the app** for live location. The GPS button at the lower right shows permission, device location and signal status. Tap it to centre on your position, retry permission or open settings. Search and manual planning still work if you decline. With permission, MotoNZ listens for GPS while the app is visible. Only an active ride continues tracking in the background. The map and live guidance require fixes within 25 metres and no more than six seconds old.

Allow roughly 200 MB free after installation. The app unpacks the bundled New Zealand roads and terrain into private storage on first launch, verifies the archive and opens the index. No additional download is required. Open **Explore → View ride → Preview** to try Hūnua backroads, or select another featured route using the arrows. The original Pukekohe to Hamilton simulation is in Ride settings. Scrub the route, play it, jump ahead to a turn or switch between the 2D view and five articulated 3D motorcycles. Simulation does not start the location service or feed positions into real guidance.

Tap **Search places or addresses** to find streets, house numbers, towns and mapped businesses offline. Try “296A Dominion Road”, “BP Bombay” or “Hunua”. Shortcuts list nearby fuel, cafés and lookouts. Distances use GPS if available or the map centre. Area labels may be estimated from the nearest mapped settlement. Tap a result to show its pin, bookmark it or choose Directions. Press and hold the map to drop a pin. Regional map detail varies with zoom level. Coverage is limited to mapped features in the NZ extract.

In **Plan**, tap the start row to choose a location without GPS. Select a destination, add any stops and choose **Find route**. A destination may snap to a nearby road. Check the endpoint before riding. For a stationary test, grant precise location, then choose **Start ride**. The ride display opens while the phone acquires a fix. Instructions stay paused until a fresh position matches the route. If the start is elsewhere, **Route to start** uses offline roads to add a connecting leg. Check the extra distance and your fuel. For a resumed ride away from the checkpoint, **Replan remaining stops** calculates a new route to the remaining stops. An imported track has no automatic connector. If you are too far from mapped roads, wait near the start instead. The optional **Search online** action sends the query to Android’s geocoder. Selecting online routing sends the start, destination and any stops to the public Valhalla demo service. Use this only for light testing. Arrange suitable service hosting before distribution.

## Compare rides

Open **View ride → Compare rides**. The profile links terrain samples and a bend strip to a moving marker on the offline map. Drag to inspect distance, elevation, mapped speed and approaching turns or advisories. Use **Preview here** or **Most bends** to view a stretch in 3D. The latter chooses a roughly two-kilometre window with pronounced changes in direction away from junctions. Elevation is coarse and climb is an estimate.

On offline road routes the app also tries up to three additional searches, retaining ordered stops and road restrictions. It shows up to two distinct alternatives. Percentage differences estimate how much of a candidate falls outside the original road corridor. Times use map estimates without live traffic. **Use this ride** opens the selected result for review. A displayed fuel comparison assumes a full tank. Enter your actual range, select **Plan all fuel stops**, check every station, then accept or cancel. The planner uses your selected motorcycle’s grade and reserve, assuming a full refill each time. It can miss viable combinations. Rerouting can change reserve margins.

## Guidance and last ride

Turn prompts use current speed to give earlier notice at higher speeds. A second nearby manoeuvre appears below the current instruction. Choose **Map and ride settings → Spoken guidance** to set individual voice categories without hiding visual warnings. After ending navigation open **Last ride** to see GPS coverage and gaps, estimated movement, battery change, route changes and time in black-screen mode. Only the latest summary is retained on the device. It contains no coordinates. Clearing the summary does not delete saved routes.

## Road alerts and average speed

From **Map and ride settings → Average speed demo → Play**, watch the simulated Glenbrook Road ride cross the first detection point. It uses simulation time and leaves GPS guidance alone. From a route overview tap **View cameras and signs** to preview an approach. Alerts apply to a selected route. There is no general free-ride detector.

The app recognises 21 published pairs in either direction, including sites that may be under construction or testing. It does not know enforcement status. A full section needs two matched points and a plausible route length. An isolated point only produces a warning. Planned route variants, parallel roads and changes to site layouts can cause missing or inaccurate matches.

Inside a section, the estimated average is distance divided by elapsed time since entry, including stops. Crossing times are interpolated from consecutive matched GPS samples. The first reading requires 25 m and three seconds. Joining mid-section, losing GPS, going off route, restarting or rerouting can leave the average unavailable. Do not use this estimate to infer an enforcement outcome. Mixed limits require checking each posted sign. The app never computes a target speed. On Kaitaia–Awaroa Road and SH8 Tekapo–Twizel the two published lengths in each area appear reversed against the road geometry. The app uses the mapped length for those four pairs.

School-zone approaches use Auckland Transport’s 2025 variable-zone map for a subset of roads. The separate “School nearby” warning uses the proximity of mapped school grounds nationwide. Neither predicts school hours, sign activation or a legal speed. Advisory speeds come from mapped advisory tags. Sharp bends can also be inferred from route geometry without assigning a speed. Stop, give-way, rail crossing and upcoming limit alerts depend on mapped features. Direction is filtered where available. Spoken alerts are rate limited and turn instructions have priority.

## Explore the 3D view

Open **Explore → View ride → Preview → Play**. In preview, drag horizontally to orbit, pinch to zoom and tap the scene to reset the camera. Use **Chase** to switch to **Aerial**, **Bike** to try other models, and the speed control to change playback between half speed, normal and double speed. Route curvature and mapped limits shape simulated speed. It does not predict safe cornering speeds.

Live guidance uses the same OpenGL ES renderer with fixed camera controls. Use the middle display button to cycle through chase, aerial and 2D. The 3D renderer interpolates between confirmed position reports. The bike can trail live guidance by roughly one fix interval. It stops advancing without new positions. The numerical instructions, speed, speech and alerts still use the latest matched GPS fix. Lean, head motion and braking are visual estimates based on the route and speed. They are independent of the phone's physical orientation.

The renderer caches local meshes in GPU buffers and prepares nearby scenery on a worker. The NZ map contains roads, many building outlines and low-resolution terrain. Building heights can be approximations. The facades, lighting and route markings are illustrative. OpenGL failures fall back to the 2D display.

## Planning

- Choose Direct, Scenic, Twisty or Technical. Avoiding highways is a preference. The sealed setting excludes known unpaved roads offline, but unknown surfaces may still be returned.
- Add up to 15 stops or set a local home location. Round trips start at the selected place or GPS fix and use their own offline waypoints. Their length and direction are approximate. Routes can overlap or fail when the local road network or search budget is insufficient.
- Save motorcycle profiles with a preferred petrol grade and reserve. Enter the estimated range left before planning refills. The ride fuel planner only offers mapped matches for that grade. Selecting a stop recalculates the detour and checks the distance to the stop. A full refill is assumed at each matching stop. Verify actual grade, access, opening hours and range independently.
- Enable **Include forecast, wind and NZTA reports** once on the overview to include these in future route summaries and guidance. Switch it off on an overview to disable future requests. While enabled, Open-Meteo receives rounded route samples even when the active ride runs in the background. Forecast times estimate travel without breaks. The live panel shows the nearest sample. GPX tracks use a single forecast point. Forecast gusts from 60 km/h or rain chances from 70% trigger advisory prompts. These app thresholds are not official warnings. Forecasts normally refresh every 15 minutes and expire after 30 minutes.
- The same option loads NZTA highway events every 10 minutes while riding. Reports near the route can relate to adjacent roads and expire after 15 minutes or at the reported end. They never block roads in the router.
- Offline camera alerts combine 61 NZTA spot speed and 36 red light camera coordinates with OpenStreetMap points. Duplicate matches are suppressed along the route. Sites within 40 m of the route can trigger a prompt up to 550 m ahead. Direction and lane are unknown. This list is incomplete. Spoken alerts defer to turn instructions.
- GPX import accepts one NZ track segment or route up to 5 MB and 60,000 points. Imported tracks provide a line without inferred turns or rerouting.

## Riding and recovery

The foreground location service handles GPS and speech while the phone is locked. Use an installed English voice for offline speech. Elevated GPS uncertainty or a significant deviation pauses guidance. Optional rerouting uses the selected routing mode and remaining stops. Online rerouting can transmit location in the background. Recheck fuel after changes. End the ride from the screen or notification.

Open **Auto dim → Preview black screen** during stationary testing. Tap anywhere to restore the map. Auto dim hides the map, suspends rendering and uses white text on pure black at 12% window brightness. GPS and guidance remain active. Actual battery savings have not been measured. Automatic dimming waits for 18 seconds of movement with the next manoeuvre at least 850 metres away. The screen brightens by 650 metres, when slowing to a stop, when guidance pauses or when an advisory appears. Tap the black screen to reset the timer. Choose **Stay lit** to disable it. The panel shows GPS speed, mapped limit when available, the next manoeuvre, remaining distance and estimated arrival. Switch between 2D and 3D during guidance. **Ride display** selects the default marker or 2D mode. The highlighted path stays visible through obstructions. The map and matcher are experimental. In particular, crossings, divided roads, conditional access, turn restrictions and speed changes may be missing or misinterpreted. Follow posted signs and do not rely on this build for riding.

Rides are stored locally with a recovery point updated about every 20 seconds during valid guidance. Reopening checks the stored route checksum. Resuming needs a fresh nearby fix. Removing a route does not delete exported GPX copies.

## Rebuild

From this directory, install Python 3, osmium 4.4, Pillow, SciPy and Shapely 2, plus unzip and sha256sum. Use a New Zealand OSM PBF extract from [Geofabrik](https://download.geofabrik.de/australia-oceania/new-zealand.html). Run the following in a Bash shell.

```sh
bash tools/make_map.sh /path/to/new-zealand.osm.pbf
ln -s /path/to/new-zealand.osm.pbf nz.pbf
python3 tools/road_data.py signs
python3 tools/add_notes.py road-data/signs.tsv
gradle :app:testDebugUnitTest :app:assembleDebug
```

The map generator needs several GB of memory and network access for Mapzen terrain tiles. Check the terrain log for missing tiles. The regional geometry and indexed search data are generated by the scripts under tools. The bundled featured route fixtures under tools/rides are derived from the NZ OSM extract under ODbL 1.0. The archive and digest are generated assets excluded from Git. Generate them before packaging. Gradle uses JDK 17, Gradle 8.11.1 and Android SDK 35. The build output is app/build/outputs/apk/debug/app-debug.apk. Keep signing material outside Git.

The Android workflow also installs the package into an Android 15 emulator and checks a featured ride with simulated Pukekohe coordinates. The GPS tests use Robolectric with simulated locations and require the generated NZ map archive. Unit tests cover routing, GPS quality, recovery, GPX, station matching, weather and event filtering, archive installation and motorcycle geometry. Before use on the road, verify permission denial and recovery, screen-off GPS, speech, power consumption, offline restart, deviation and tunnel recovery on a physical device. Test while stationary with simulated location input first.

## Credits

Adapted from [NZTA fixed camera locations](https://www.nzta.govt.nz/travelling-on-our-roads/safety-cameras/about-safety-cameras/fixed-safety-camera-locations) and [NZTA average speed camera information, October 2026](https://nzta.govt.nz/assets/Safety/docs/safety-cameras/average-speed-camera-information-october-2026.pdf), © NZ Transport Agency Waka Kotahi. [SchoolVariableZones](https://services2.arcgis.com/JkPEgZJGxhSjYOo0/ArcGIS/rest/services/VraiableSpeedZones2025/FeatureServer) © Auckland Transport, 2025. Coordinates are adapted for offline use and are incomplete. No endorsement implied.

Map data and fixture © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) via Geofabrik, available under ODbL 1.0. The derived map database is distributed as assets/nz.zip inside the APK, including attribution and data date. Terrain from [Mapzen Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) includes NASA JPL and NOAA data. See [terrain credits](https://github.com/tilezen/joerd/blob/master/docs/attribution.md). Online routing by Valhalla. Weather by [Open-Meteo](https://open-meteo.com/) under CC BY 4.0. Highway information by NZTA.
