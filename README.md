# Sentrek

Sentrek is a hiking map app for Android. You download the areas you're going to, so the map works without signal. You can plan a route on the trails, follow it, and record your walks.

It's in English and Italian, free and open source. It has no ads and no account, and it doesn't need Google Play Services.

Sentrek is heavily inspired by [Trekarta](https://github.com/andreynovikov/trekarta), one of the best open source hiking apps out there. Trekarta is sadly no longer maintained, so think of Sentrek as its spiritual successor.

The name comes from *sentiero*, Italian for trail, and *trek*.

<table>
  <tr>
    <td align="center"><img src="docs/media/map.gif" width="200" alt="Moving around the map"><br>The map</td>
    <td align="center"><img src="docs/media/plan.gif" width="200" alt="Planning a route on the trails, saving it and opening it in Routes"><br>Planning a route</td>
    <td align="center"><img src="docs/media/download.gif" width="200" alt="Downloading an area for offline use"><br>Downloading an area</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/trail.gif" width="200" alt="Long-pressing a trail to see its route, difficulty and the weather"><br>Trail info and weather</td>
    <td align="center"><img src="docs/media/follow.gif" width="200" alt="Following a route: what's left, the places ahead and the elevation profile"><br>Following a route</td>
    <td align="center"><img src="docs/media/sos.gif" width="200" alt="The SOS screen: position in big text, call 112, send it by SMS"><br>SOS</td>
  </tr>
</table>

## Features

### Maps
- The map shows trails, marked routes with their signs, huts, springs, peaks and viewpoints. Contour lines and hill shading can be turned on in Settings › Map, and the map points turned off.
- Satellite, in the map button's sheet, puts photos under the trails: aerial photos in Italy, detailed enough to see single trees, and satellite photos with 10 m detail elsewhere.
- To use it offline, download squares from a grid. A square is about 55 × 55 km and takes around 30 MB. You can add the photos to a square when you download it or later. In Italy you choose their detail: low (about 7 m per pixel, 15 MB more), medium (4 m, 55 MB) or high (2 m, 180 MB), and you can change it later. Elsewhere they take about 5 MB.
- Downloads carry on when you leave the app, with the progress on the map and in a notification. They wait for a connection and try again by themselves. An area is kept only once it has its map and all its details; Stop removes the ones not finished yet.
- When an area's trail details are more than a week old, a map update first asks whether anything changed there, and downloads them again only if it did. Every 90 days they're downloaded again anyway.
- Map and app updates wait for Wi-Fi, and a download you start on mobile data asks first. Settings › Advanced › Use mobile data turns this off.
- Parks and nature reserves are outlined and named. Long-press inside one to see which protected areas you're in.
- You can colour steep slopes like an avalanche map, and colour trails by difficulty (SAC scale).
- Via ferratas are drawn as on paper maps, with their grade (A to F) along the line. Long-press one to see its name and difficulty. The planner only routes over a via ferrata when there's no walking way round.
- Long-press a trail to see its difficulty, its surface and the marked routes that use it, with length, climb, walking time and who looks after them. From there you can get the weather forecast for that spot, day by day or hour by hour.
- With the weather forecast comes the avalanche bulletin, where one is published for that spot: the danger level, by height or elevation band, the avalanche problems with the slopes they're on, tomorrow's level once it's out, and the full text. Bulletins come from the European warning services (EAWS, through avalanche.report), Avalanche Canada (Parks Canada included) and the US avalanche centers (avalanche.org), in the app's language when the service publishes in it. A bulletin you looked up is kept, so you still have it without signal while it's valid.
- The map button's sheet has a legend: what the trail colours and lines, the slope colours, the contour spacing and the icons mean, for the map you're on.
- A coordinate grid can go over the map: UTM in kilometres, as on paper maps, or latitude and longitude. The numbers run along the top and left edges of the screen.
- Your altitude can show next to the scale bar (Settings › Map): from the barometer if the phone has one, otherwise from the map's terrain, otherwise from the GPS.
- You can also open your own `.mbtiles` and `.pmtiles` files.
- Besides hiking, there's a cycling map (waymarked cycle and mountain bike routes, cycleways) and a winter map (pistes by difficulty, cross-country and ski touring runs, lift names, in winter colours). The button under the compass switches between them and turns the map layers on and off. When you download an area you choose which of these maps it gets.

### Planning
- Tap the map to add points and the route follows the paths between them. This works offline too, in downloaded areas.
- You see distance, climb, descent, walking time and the elevation profile while you plan.
- Drag a point to move it, or drag the middle of a segment to add one. Undo and redo are there. One button turns the route around. Hold the start point to walk back to it: the route becomes a loop.
- Each route picks its way the shortest, the easiest (lower SAC grades, gentler slopes) or with the least climb, and can avoid via ferratas or roads. The choice is saved with the route.
- "Other ways" offers up to three different ways for the selected or last leg, each with its distance, climb and time. Tap one to see it on the map and keep it.
- Long-press a path while planning to close it (a washed-out bridge, a closed path): the route goes round it.
- Split a long route into sections (days, stages) with the flag button: each one gets its own distance, climb, time and the heights it starts and ends at, and a mark on the map and on the profile. Saved routes show them too, in the routes list and on the map. Section ends are saved as waypoints, so they show among the places ahead when you follow the route.
- Save the route, or export it as GPX or KML.

### Routes and tracks
- Your walks and your routes are kept apart. Walks are what you recorded; routes are what you planned or imported. An imported track with times can count as a walk, and a walk can be copied to Routes to follow it again.
- Add a note and photos to any route or track, as for places: water on the way, the last bus, a photo of a timetable or a junction. The note goes in the GPX file when you export it, and imported GPX files bring theirs.
- Duplicate a route to change a copy and keep the original, or make a reversed copy to walk it the other way.
- A route's sheet lists the named paths and marked routes it goes along, in order, with their lengths. Tap one to see that stretch on the map.
- Slide a finger along any elevation profile (in the planner, a route's sheet or while following) and a dot shows that spot on the map.
- Routes shown on the map mark where they start and end, with small arrows the way they go. Where two overlap, only the top one has arrows.

### Following a route
- A card at the top shows distance left, climb left and time left. After a while the time is based on how fast you actually walk.
- Tap the card for the places coming up (huts, springs, peaks), your note on the route and the elevation profile with your position on it.
- The phone vibrates when you go off the route, and again when you're back on it.
- The map shows over the lock screen while you follow a route: press the power button to look at it. Nothing can be changed from there; Unlock asks for your phone's unlock and the map stays.
- You can switch to walking the route the other way without stopping.
- You can import GPX, KML and KMZ files, or open them from another app.

### Recording
- It keeps recording with the screen off, and shows your stats in a notification on the lock screen.
- You can pause, and add places and photos as you go.
- It reminds you to stop when you're back where you started, or after a few minutes at car speed. This can be turned off in Settings › Alerts on the trail.
- Your walks add up to stats for any year or all time: distance, climb, moving time, average speed, climb per hour, your longest walks, and how you compare with signpost times. Charts show the year against the one before and your speed on each walk.

### Warnings
The app warns you about these things, only when they apply:
- you'd finish the route after sunset
- the battery won't last to the end (one tap turns on stamina mode)
- rain, snow or storms where you're going to be
- the last spring before a long stretch with no water
- long stretches in full sun
- you've lost signal (it remembers where you last had it, so you can go back)

You can also set a turnaround alarm.

### Gloves, rain and cold
- Glove mode makes the buttons as big as they go and lets you zoom with the volume keys.
- The lock button stops rain or your pocket from pressing things.
- There's large text, dark and black themes, a night map and a full screen mode.
- Battery saver and stamina mode make the battery last longer on long days. Both can turn themselves on at a battery level you pick, and off when you plug the phone in.
- Even without them, the map only draws at full speed while you touch it, and the GPS slows down while you're only looking at the map.

### Safety
- A red SOS button on the map opens a screen with your position in big text (coordinates, UTM and Plus Code), with buttons to call for help and to send your position by SMS to your emergency contact. It asks first, then sends the text itself.
- The SOS screen also finds the nearest huts and shelters on foot, along the paths, with distance, climb and time. Tap one to see the way there.
- It can send your position by SMS to someone every 30 or 60 minutes while you record, with the time you started and finished. SMS works without mobile data. In airplane mode it doesn't try, and tells you.
- "Peaks around" tells you the names of the mountains you can see.
- When your position is on the map, a compass strip at the top shows where the phone points and the peaks in sight, huts and water that way, with the name and distance of the one nearest straight ahead. It can be turned off in Settings › Map.

### Search
- One search box for your places and tracks, and the towns, peaks, lakes, huts, springs, paths, marked routes (by name or number) and via ferratas of the downloaded areas. It works offline.
- Paste coordinates (from a text message, say) and the map shows that spot.
- "Take me there" on a result, on a place's card on the map, or to the last place with signal, shows the shortest way along the paths from where you are, with its distance, climb and time. Follow it if you want; it isn't saved as a route.

### Your own servers
Sentrek gets its data from free public services, so it doesn't depend on a server of mine. If one of them shuts down or changes its rules, you can host your own copy and point the app to it in Settings › Advanced › Servers. This works for:
- map tiles (any server in the OpenFreeMap format)
- satellite photos (an address such as `https://example.org/{z}/{x}/{y}.jpg`; yours replaces the Italian aerial photos too)
- terrain (Terrarium elevation tiles)
- trail details (any Overpass API server)

## Privacy

Everything you save (tracks, routes, places, photos) stays on your phone. You can back it up to a file from the settings.

The app only goes online to:
- load map and terrain tiles, and photos if you turn on Satellite or download an area with them
- get trail details (and pistes or cycle routes, if you pick those maps) for the areas you download
- get the weather forecast and the avalanche bulletin, when you ask for the forecast
- look for a new version of the app on GitHub, if you installed it from the Releases page (you can turn this off in Settings › About)

There's no tracking or analytics of any kind.

## Install

You need Android 7.0 or newer.

Download the APK from the [Releases](../../releases) page. The `arm64` file is the right one for nearly every phone, and `armv7` is for older 32-bit phones. If neither installs, use the `universal` one, which is bigger but works on any device.

The app from the Releases page tells you when there's a new version. It looks on GitHub at most twice a day, on Wi-Fi, and shows a notification. Nothing is downloaded until you tap Update: then it downloads the new version, checks that it's signed with the same key, and hands it to Android's installer, which asks you to confirm and lets you open Sentrek again when it's done. It never updates during a recording or a followed route. The first time, Android asks you to allow updates from Sentrek. You can turn the notifications off in Settings › About, where Check for updates looks for a new version right away. Turn on Beta versions there to also get test versions before they're finished; you still get every regular version too.

After any update, from the app, F-Droid or a file you installed yourself, Sentrek shows once what's new in that version, in the app's language.

> **Google Play Protect may block this version.** Play Protect flags apps that can both send text messages (Sentrek's SOS and position messages) and install apps (the updater), and it may block installing or updating Sentrek, saying it may be harmful. If you'd rather avoid that, install one of the `fdroid` files from the same Releases page instead: it's the same app without the updater, so Play Protect doesn't flag it. You update it by downloading the new `fdroid` file yourself. Both versions are signed with the same key, so you can switch from one to the other without losing your data.

## Building

See [BUILDING.md](BUILDING.md). You need JDK 17 or newer and the Android SDK. Then:

```sh
git clone https://github.com/Fef0/Sentrek.git
cd Sentrek
./gradlew assembleDebug
```

## Data sources

- Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, under the Open Database License
- Vector tiles: [OpenFreeMap](https://openfreemap.org/), [OpenMapTiles](https://openmaptiles.org/) schema
- Terrain: Mapzen terrain tiles on [AWS Open Data](https://registry.opendata.aws/terrain-tiles/)
- Satellite photos: [EOxCloudless](https://cloudless.eox.at) by EOX IT Services GmbH (contains modified Copernicus Sentinel data 2016), CC BY 4.0
- Aerial photos of Italy: © [AGEA](https://geoportale.agea.gov.it/), 2022–2024, CC BY 4.0, combined with the satellite photos along the borders
- Trail details: [Overpass API](https://overpass-api.de/) (FOSSGIS, VK Maps, private.coffee)
- Weather: [Open-Meteo](https://open-meteo.com/)
- Avalanche bulletins: the [European avalanche warning services](https://www.avalanches.org/) through [avalanche.report](https://avalanche.report/), [Avalanche Canada](https://avalanche.ca/) and the US avalanche centers through [avalanche.org](https://avalanche.org/). Each bulletin names the service that wrote it.
- Map icons: [OpenStreetMap Carto](https://github.com/gravitystorm/openstreetmap-carto) (CC0)
- Map rendering: [MapLibre Native](https://github.com/maplibre/maplibre-native)

## Contributing

Bug reports and ideas are welcome in the issues. Translations too: [TRANSLATING.md](TRANSLATING.md) explains how to add a language, no code needed. Please say which phone and Android version you have, and which Sentrek version (Settings › About). If you want to work on something big, open an issue first so we can talk about it.

## License

[GNU GPL v3.0](LICENSE)
