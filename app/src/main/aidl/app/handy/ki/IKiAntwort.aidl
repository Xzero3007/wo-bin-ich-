package app.handy.ki;

import android.os.Bundle;

// The order of the methods is part of the contract: only ever add at the end.
oneway interface IKiAntwort {
    void onFortschritt(String anfrageId, int prozent, String phase);
    void onTeil(String anfrageId, String neuerText);
    void onFertig(String anfrageId, in Bundle ergebnis);
    void onFehler(String anfrageId, int code, String meldung);
    void onPause(String anfrageId, String grund, int wiederInSekunden);
    // Since version 4. Always comes right before onFehler; an older app never notices it.
    void onProblem(String anfrageId, in Bundle problem);
}
