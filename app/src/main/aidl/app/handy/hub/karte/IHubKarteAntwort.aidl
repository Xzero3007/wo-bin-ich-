package app.handy.hub.karte;

oneway interface IHubKarteAntwort {
    /** [ab]: where the bytes start; 0 when the server sent the whole file although a later part was asked for. [laenge]: how many come, or -1. */
    void onStart(String auftrag, long ab, long laenge);
    void onFertig(String auftrag);
    /** [satz] is there to be shown as it is. */
    void onFehler(String auftrag, String grund, String satz);
}
