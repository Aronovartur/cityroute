# CityRoute

Snowplow route planner: covers every street on a beat with as little repeat driving as possible.

## Use
1. **New beat from a picture** - pick an image where your streets are highlighted.
2. Drag the corners to crop to the map, leaving the legend out. Then tap a highlighted street to teach the app the color.
3. Tap the same intersection on the picture and on the map, at least twice, far apart (4+ for a tilted photo).
4. Check the selected streets and set passes (default: one each direction).
5. Tap the starting intersection, then **Plan route**.
6. **Start driving.** Driven passes turn green.

Needs internet to set up a beat and to show the map. GPS tracking itself works offline.

## Saved beats
Every beat is saved automatically. From the list you can open it where you left off, restart it, rename or delete it.

To find a corner on the map, type it in the search box, such as `Main and First`, then press **Use it**.

## Vehicle
Choose on the home screen. Each vehicle keeps its own street list and progress for a beat.
- **Tractor (sidewalks):** two passes per street (one for one-side sidewalks); one-way traffic is ignored.
- **Car (roads):** one-way streets are obeyed; the route is ordered to turn around less, and the
  efficiency score allows 25% extra driving for looping back.

## Progress colors
Orange: not passed. Green: passed, needs another pass. Purple: done (two passes on two-way streets, one on
one-way streets, or whatever pass count you set for the street).

## Free drive
Leaves a line behind the truck with no route planning. From a beat's **More** menu it also colors that
beat's streets and shows the percentage done and left. Progress is shared with the planned route.

## Finish
**Finish** shows the results and an efficiency score: the planned distance for the share of the beat you
completed, divided by the distance you drove, out of 100. You can save or share a picture of the map.

## Limits
- Turn restrictions, height or weight limits and median breaks are not considered. Obey posted signs.
- Single-pass plans and beats in separate pieces are near-shortest, not guaranteed shortest.
- No voice guidance.

## Build
Open in Android Studio, or run `./gradlew assembleDebug`. Tests: `./gradlew testDebugUnitTest`.
If Gradle reports that Google libraries are not found, disconnect Cloudflare WARP and sync again.

Map data (c) OpenStreetMap contributors; tiles by OpenFreeMap.

## License
Apache License 2.0. See [LICENSE](LICENSE).
