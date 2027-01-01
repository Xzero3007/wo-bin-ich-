package app.handy.hub.karte;

import android.os.ParcelFileDescriptor;
import app.handy.hub.karte.IHubKarteAntwort;

/**
 * For "Wo bin ich?" only, the hub checks its seal. New methods only at the end.
 * Each call answers at once and then writes into [ziel], the write end of a pipe the app made. The hub always
 * closes it; whether all of it came says [antwort]. One map job and one train job at a time, others wait.
 */
interface IHubKarte {
    /** 1 */
    int version();

    /** The map server's manifest.json as it came, proven to be from MN's server. [nachts]: nobody tapped for it. */
    void pakete(String auftrag, boolean nachts, in ParcelFileDescriptor ziel, IHubKarteAntwort antwort);

    /** One file from byte [ab] on. The app counts and compares the SHA-256 from the manifest itself. */
    void datei(String auftrag, boolean nachts, String region, String datei, long ab, in ParcelFileDescriptor ziel, IHubKarteAntwort antwort);

    /** Bus and train, only api.transitous.org. [art]: "plan" or "stoptimes"; [anfrage]: a query string of the known keys. */
    void bahn(String auftrag, String art, String anfrage, in ParcelFileDescriptor ziel, IHubKarteAntwort antwort);

    void abbrechen(String auftrag);
}
