package app.handy.ki;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;

// Only for the hub: it can put things in and see how busy the AI app is, it never gets content out. A second service of its own,
// so the hub has no way to reach IKiDienst. All calls block; the hub calls them off the main thread.
interface IKiAblage {
    int version();
    // modelle: ArrayList<Bundle> with id, sha256, bytes. Nothing about chats, requests or other apps.
    Bundle bestand();
    // 0 taken, 1 unknown model, 2 checksum or size wrong, 3 not enough space, 4 busy, 5 other
    int modellAnnehmen(String id, in ParcelFileDescriptor datei);
    boolean modellLoeschen(String id);
    // angaben: adresse, titel. text: UTF-8, at most 1 000 000 bytes since version 4, 200 000 before. Same codes; 2 = too long or not UTF-8.
    int textAnnehmen(in Bundle angaben, in ParcelFileDescriptor text);
    // Since version 5, for the hub's page "KI gerade". Only facts about the work, never its content.
    Bundle lage();
    // nr from lage(). true: it was waiting or running and ends now.
    boolean auftragAbbrechen(String nr);
    // Everything that runs or waits, of all apps. Returns how many.
    int allesAbbrechen();
    // true: background work waits until false, or 12 hours at most.
    void hintergrundAnhalten(boolean an);
}
