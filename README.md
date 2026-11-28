# Wo bin ich?

An open-source map app for Android: offline map, address search, nearby
places and routing on the phone; public transport (connections,
departures, real-time delays) asked online only when you need it.

Status: planning. Nothing to install yet.

## Goals

- **Offline first:** map, address search, nearby places (bars, gyms,
  supermarkets, …) and walking, bike and car routing run on the phone.
- **Public transport online, on demand:** only the trip or stop you ask
  for, through the free [Transitous](https://transitous.org/) API (MOTIS).
- **Location only when asked:** the app locates you once when you plan a
  route or look nearby; always-on location is a setting, off by default.
- **Fast and light:** the map is a local file and opens at the last view;
  no Google services, little battery and data.
- **Voice navigation:** can be switched on and off.

Regions: Cologne first, then Berlin, later all of Germany and beyond.
Target: Android 17.

## How it fits together

| Part | Where | Built with |
| --- | --- | --- |
| Map | phone, offline | MapLibre Native + PMTiles (Protomaps, OpenStreetMap) |
| Address and place search | phone, offline | SQLite index built from OpenStreetMap |
| Walking, bike, car routing | phone, offline | Valhalla ([valhalla-mobile](https://github.com/Rallista/valhalla-mobile)) |
| Turn-by-turn and voice | phone | [Ferrostar](https://github.com/stadiamaps/ferrostar) (Android text-to-speech) |
| Public transport | online | Transitous API (MOTIS) |
| Offline packages | built monthly on a home server, fetched over home Wi-Fi | [packager](packager/) |

See [docs/PLAN.md](docs/PLAN.md) for the phases.

## Data and credits

- Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright)
  contributors, ODbL.
- Public transport routing by [Transitous](https://transitous.org/sources/).

## Licence

GPL-3.0, see [LICENSE](LICENSE).
