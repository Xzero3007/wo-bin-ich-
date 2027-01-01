# Wo bin ich?

An open-source map app for Android: offline map, address search, nearby
places and routing on the phone; public transport (connections,
departures, real-time delays) asked online only when you need it.

Status: 0.1 in progress: offline map from the home server's packages,
one-shot location, offline search (addresses, streets, places) and nearby
places by category around the map's centre. Routing and public transport
come next.

## Install (test builds)

Every change on `main` is built on GitHub and signed on the owner's PC: open
[Releases](https://github.com/Xzero3007/wo-bin-ich-/releases), download the
newest `wo-bin-ich-….apk` on the phone and install it. In the app, open
**Pakete**, enter the home server's address (for example
`http://192.168.1.10:8095`) and load a region over Wi-Fi. Loading runs in
the background with a notification, also when the app is closed; a broken
download continues where it stopped. At night (around 3 am, on Wi-Fi while
charging) the app updates the packages on the phone by itself; this can be
switched off in the settings.

### Signing

The signing key is neither in this repo nor on GitHub. GitHub leaves each
build of `main` as an unsigned pre-release (`unsigniert-v0.1.N`); the owner
signs it on their PC and publishes it as `v0.1.N`. Up to 0.1.61 the builds were
signed with a public test key. Later ones carry a certificate history from
that key to the private one, so they install over the old app and its data
stays; the test key can no longer sign updates for them.

## Search in plain words (local AI)

When the local AI app is on the phone and signed with the one expected
certificate, the search shows "Satz mit KI deuten" when the word list does not know every word. A tap sends only the
typed text and the app's lists of kinds, cuisines and features (art
`ort_suche`); never the position, favourites or past searches. The answer
is checked against those lists (`KiAntwort.kt`) and only steers the
offline search; the AI names no places. Without the AI app nothing
changes: the word list (`Overviews.kt`) reads "italienisch essen" by itself.

## Goals

- **Offline first:** map, address search, nearby places (bars, gyms,
  supermarkets, …) and walking, bike and car routing run on the phone.
- **Public transport online, on demand:** only the trip or stop you ask
  for, through the free [Transitous](https://transitous.org/) API (MOTIS).
- **Bug reports on the phone:** Settings → "Fehler melden" (or a long
  press on the gear on the map, which adds a picture of the app and the map
  view). Drafts stay on the phone; "Teilen" hands text and pictures to an
  app of your choice. The app itself sends nothing.
- **Web only on a tap:** "Im Browser" on a place opens a web search for
  it (DuckDuckGo) in your browser; the app itself sends nothing.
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
- Addresses also from the official house coordinates where they are open:
  Land NRW (Gebäudereferenzen) and Stadt Köln (Adressen Köln), both
  Datenlizenz Deutschland – Zero – Version 2.0. See
  [packager/README.md](packager/README.md#complete-addresses).
- Public transport routing by [Transitous](https://transitous.org/sources/).
- Common German words for the typo mending (`app/src/main/assets/woerter.txt`,
  the 20,000 most frequent, folded): [FrequencyWords](https://github.com/hermitdave/FrequencyWords)
  by Hermit Dave, CC BY-SA 4.0.

## Licence

GPL-3.0, see [LICENSE](LICENSE).
