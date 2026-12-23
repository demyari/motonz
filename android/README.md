# MotoNZ for Android

The native Kotlin app lives in this directory. The web files at the repository root are independent.

## Build

Open this directory as a project in Android Studio. Use JDK 17, Gradle 8.11.1, Android SDK 35 and Build Tools 35.0.0. With Gradle installed, run `gradle :app:testDebugUnitTest :app:assembleDebug` here. The output is `app/build/outputs/apk/debug/app-debug.apk`. Keep signing material outside the project.

## Current scope

This development build is for stationary testing. The app requests precise GPS when you choose Use GPS. Enter mainland New Zealand coordinates or select a match from Android's geocoder. Find route sends endpoints and route preferences to the [public Valhalla service](https://github.com/valhalla/valhalla#demo-server). It uses motorcycle costing with optional curvature and highway preferences. Road surface coverage varies. The public service is for light development use. Arrange hosting or coordinate with its operators before distribution.

The ride screen shows a north-up route trace, upcoming manoeuvre, distance and speed when available. Glance hides the trace. Android text to speech requires an English voice. GPS and guidance stop in the background. A poor fix or a significant deviation suspends instructions. The matcher is experimental and cannot disambiguate all parallel roads or crossings.

## Saved routes and recovery

Choose Save offline or start a ride to store the route and its title in app-private storage. Reopening checks the checksum and decodes geometry and instructions again. Saved directions and the route trace remain available without a connection. A basemap, new calculations and an offline voice pack are separate capabilities. No basemap is included in this build.

A progress checkpoint is written every 20 seconds during guidance and when leaving the foreground. Open Saved routes & recovery and choose the interrupted ride. Resumption requires a fresh nearby GPS fix. Ending the ride clears its checkpoint. Deleting a saved route removes its local data. Export GPX track writes coordinates and the route name to a document you choose. Copies you export remain after deletion in MotoNZ.

## Remaining work

No background navigation, automatic rerouting, offline map packs, 3D terrain, fuel planning, or speed-limit data yet. Network calls, GPS, audio and power use still require device verification.

## Regression checks

The Thames to Coromandel route is a JVM test fixture only. Tests cover geometry, cue changes, off-route checks, fix quality and request settings. Persistence tests cover recovery after reopening, corruption, deletion, isolation between saved routes and GPX export. On a device, check permission denial and restoration, GPS loss, destination lookup, failed requests, screen rotation, backgrounding and voice availability before evaluating ride behaviour.

Route and fixture data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) under the ODbL. Routing by Valhalla.
