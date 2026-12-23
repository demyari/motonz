# MotoNZ for Android

The native Kotlin app lives in this directory. The web files at the repository root are independent.

## Build

Open this directory as a project in Android Studio. Use JDK 17, Gradle 8.11.1, Android SDK 35 and Build Tools 35.0.0. With Gradle installed, run `gradle :app:testDebugUnitTest :app:assembleDebug` here. The output is `app/build/outputs/apk/debug/app-debug.apk`. Keep signing material outside the project.

## Current scope

This development build is for stationary testing. The app requests precise GPS when you choose Use GPS. Enter mainland New Zealand coordinates or select a match from Android's geocoder. Find route sends endpoints and route preferences to the [public Valhalla service](https://github.com/valhalla/valhalla#demo-server). It uses motorcycle costing with optional curvature and highway preferences. Road surface coverage varies. The public service is for light development use. Arrange hosting or coordinate with its operators before distribution.

The ride screen shows a north-up route trace, upcoming manoeuvre, distance and speed when available. Glance hides the trace. Android text to speech requires an English voice. Starting a ride hands GPS and speech to a location foreground service. The service runs independently of the display until End ride. The notification can reopen MotoNZ or end the ride. Enabling notifications is optional. If notifications are disabled, use the in-app End ride control. The app does not request always-on location permission. A poor fix or a significant deviation suspends instructions. The matcher is experimental and cannot disambiguate all parallel roads or crossings.

## Motorcycle profiles and pre-ride fuel check

Choose motorcycle to save a name, full-tank range, reserve distance, preferred petrol grade and road settings locally. A new route uses the selected preferences. A saved route keeps its existing geometry and the options used to calculate it.

In Route overview, enter the current estimated range in kilometres, including the reserve. This value is deliberately blank each time. MotoNZ deducts the chosen reserve before estimating the first refuel distance. The minimum number of stops assumes a full refill each time and ideal station spacing. For interrupted rides the screen shows separate figures for resuming and starting again. Actual consumption, detours and station availability can change the result. No station or fuel grade availability is implied.

## Rerouting

Automatic rerouting is an opt-in setting for each ride. When enabled, an off-route event can send the current location and destination to Valhalla while the screen is off. The app requires at least three reliable off-route fixes spanning five seconds. It waits at least 45 seconds between requests. It discards late replies after signal loss or rejoining, and checks the new route against the latest position and original destination. A valid replacement keeps road preferences and gets a separate saved entry. The original ride remains available. Without a usable replacement, guidance stays paused until a reliable match.

## Saved routes and recovery

Choose Save offline or start a ride to store the route and its title in app-private storage. Reopening checks the checksum and decodes geometry and instructions again. Saved directions and the route trace remain available without a connection. A basemap, new calculations and an offline voice pack are separate capabilities. No basemap is included in this build.

A progress checkpoint is written every 20 seconds during active guidance. Open Saved routes & recovery and choose the interrupted ride. Resumption requires a fresh nearby GPS fix. Ending the ride clears its checkpoint. Deleting a saved route removes its local data. Export GPX track writes coordinates and the route name to a document you choose. Copies you export remain after deletion in MotoNZ.

## Remaining work

No offline map packs, 3D terrain, automatic station selection, or speed-limit data yet. Network calls, GPS, audio and power use still require device verification.

## Regression checks

The Thames to Coromandel route is a JVM test fixture only. Tests cover geometry, cue changes, off-route checks, fix quality and request settings. Persistence tests cover recovery after reopening, corruption, deletion, isolation between saved routes and GPX export. Guidance tests simulate delayed network replies, rejoining, stale fixes, speech timing and reroute limits.

### Android device checks

- Begin a ride with notifications enabled. Lock the screen and verify voice prompts with an injected GPS track. Reopen from the notification and confirm progress. End the ride and confirm GPS stops.
- Repeat with notifications denied. End the ride in the app.
- Test a tunnel, a parallel road and a detour with network loss. Verify no automatic location requests go to the routing server when rerouting is off.
- Check permission denial and restoration, GPS loss, destination lookup, failed requests, screen rotation, backgrounding and voice availability before evaluating ride behaviour.

Route and fixture data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) under the ODbL. Routing by Valhalla.
