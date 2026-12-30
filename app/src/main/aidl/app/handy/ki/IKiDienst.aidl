package app.handy.ki;

import android.app.PendingIntent;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import app.handy.ki.IKiAntwort;

// For the apps that ask something. The order of the methods is part of the contract: only ever add at the end.
// anfrageId: a UUID chosen by the caller; the same id again joins the running request.
interface IKiDienst {
    int version();
    Bundle status();
    PendingIntent freigabeAnfragen(in String[] faehigkeiten);
    void text(String anfrageId, in Bundle auftrag, IKiAntwort antwort);
    void transkribieren(String anfrageId, in ParcelFileDescriptor ton, in Bundle optionen, IKiAntwort antwort);
    void sprechen(String anfrageId, String text, String sprache, in ParcelFileDescriptor ziel, IKiAntwort antwort);
    Bundle ergebnis(String anfrageId);
    void abbrechen(String anfrageId);
    void einbetten(String anfrageId, in String[] texte, in Bundle optionen, IKiAntwort antwort);
    void bildtext(String anfrageId, in ParcelFileDescriptor bild, in Bundle optionen, IKiAntwort antwort);
}
