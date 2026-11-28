# Plan

1. **Packager (home server):** a container that builds the offline
   packages for a region once a month (map as PMTiles, routing graph,
   address and place index) and serves them on the home network.
2. **Map offline:** MapLibre with the PMTiles file, opens at the last view,
   packages synced over home Wi-Fi.
3. **Search and places offline:** address search and nearby categories.
4. **Street routing offline:** walking, bike, car with Valhalla (valhalla-mobile) and Ferrostar for turn-by-turn,
   location only on request, voice navigation switchable.
5. **Public transport online:** connections, departures and real-time
   through Transitous.
6. **More regions:** one more package per region.
7. **Only if needed:** public download storage for packages on the road,
   or an own MOTIS server if Transitous is not enough.

Regions: Cologne (Regierungsbezirk Köln extract), then Berlin.

GraphHopper was the first idea for offline routing; it dropped official
Android support after 1.0, so the app uses Valhalla instead.
