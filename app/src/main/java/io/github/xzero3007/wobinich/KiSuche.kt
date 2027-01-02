package io.github.xzero3007.wobinich

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import app.handy.ki.IKiAntwort
import app.handy.ki.IKiDienst
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume

/**
 * The search in plain words through the local AI app ("Wo gibt es hier
 * was Italienisches?"). Only when it is installed and signed with exactly
 * the one certificate this build knows (BuildConfig.KI_SIEGEL); the real
 * app and the test build each know only their own. Sent: the typed text and
 * our lists of kinds, cuisines and features. Never where the phone is, the
 * favourites or past searches. What comes back is checked (KiAntwort) and
 * only steers the offline search; the AI names no places itself.
 */
object KiSuche {
    private const val FAEHIGKEIT = "ort_suche"

    sealed class Ergebnis {
        /** [modell]: the AI app's model name, empty when it gave none. */
        data class Verstanden(val suche: OrtSuche, val modell: String) : Ergebnis()
        /** The AI app asks the owner first: open this. */
        data class Freigabe(val intent: PendingIntent) : Ergebnis()
        /** [kiOeffnen]: the owner has to do something in the AI app (choose a model). */
        data class Fehler(val text: String, val kiOeffnen: Boolean = false) : Ergebnis()
    }

    /** True when the AI app is on the phone and its certificate is the expected one. */
    fun verfuegbar(context: Context): Boolean = runCatching { siegelOk(context) }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun siegelOk(context: Context): Boolean {
        val info = context.packageManager.getPackageInfo(BuildConfig.KI_PAKET, PackageManager.GET_SIGNING_CERTIFICATES)
        val signing = info.signingInfo ?: return false
        if (signing.hasMultipleSigners()) return false
        val certs = signing.apkContentsSigners ?: return false
        if (certs.size != 1) return false
        val sha = MessageDigest.getInstance("SHA-256").digest(certs[0].toByteArray()).joinToString("") { "%02x".format(it) }
        return sha == BuildConfig.KI_SIEGEL.lowercase()
    }

    /** Opens the AI app's question whether this app may ask it. */
    fun freigabeOeffnen(context: Context, intent: PendingIntent) {
        val options = if (Build.VERSION.SDK_INT >= 34) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else null
        runCatching { intent.send(context, 0, null, null, null, null, options) }
    }

    /** Opens the AI app itself (to choose a model there). */
    fun kiAppOeffnen(context: Context) {
        runCatching { context.packageManager.getLaunchIntentForPackage(BuildConfig.KI_PAKET)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    /** Asks the AI app what [text] looks for. Takes some seconds (the model loads). */
    suspend fun fragen(context: Context, text: String, kuechenAusPaket: List<String>): Ergebnis {
        val eingabe = text.trim().take(KiAntwort.MAX_TEXT)
        if (eingabe.isBlank()) return Ergebnis.Fehler("Nichts eingegeben.")
        if (!verfuegbar(context)) return Ergebnis.Fehler("Die KI-App ist nicht installiert.")
        val app = context.applicationContext
        var connection: ServiceConnection? = null
        try {
            val dienst = withTimeoutOrNull(10_000) {
                suspendCancellableCoroutine<IKiDienst?> { cont ->
                    val c = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                            // The service must be the checked app's own.
                            val ok = name.packageName == BuildConfig.KI_PAKET && runCatching { siegelOk(app) }.getOrDefault(false)
                            if (cont.isActive) cont.resume(if (ok) IKiDienst.Stub.asInterface(binder) else null)
                        }
                        override fun onServiceDisconnected(name: ComponentName) {}
                        override fun onNullBinding(name: ComponentName) { if (cont.isActive) cont.resume(null) }
                    }
                    connection = c
                    val intent = Intent("app.handy.ki.DIENST").setPackage(BuildConfig.KI_PAKET)
                    // BIND_IMPORTANT: the AI app gets all cores, as the app in front (without it the fastest was missing).
                    val bound = runCatching { app.bindService(intent, c, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT) }.getOrDefault(false)
                    if (!bound && cont.isActive) cont.resume(null)
                }
            } ?: return Ergebnis.Fehler("Die KI-App antwortet nicht.")
            return withContext(Dispatchers.IO) { ask(dienst, eingabe, kuechenAusPaket) }
        } catch (e: Exception) {
            return Ergebnis.Fehler("Die KI-App ist nicht erreichbar.")
        } finally {
            connection?.let { runCatching { app.unbindService(it) } }
        }
    }

    private suspend fun ask(dienst: IKiDienst, eingabe: String, kuechenAusPaket: List<String>): Ergebnis {
        if (dienst.version() < 3) return Ergebnis.Fehler("Die KI-App ist zu alt für die Suche.")
        val status = dienst.status()
        val freigabe = status.getString("freigabe")
        val faehig = status.getStringArray("faehigkeiten")?.toList() ?: status.getStringArrayList("faehigkeiten") ?: emptyList()
        if (freigabe == "nein") return Ergebnis.Fehler("In der KI-App ist die Suche nicht freigegeben.")
        if (freigabe != "ja") {
            val pi = dienst.freigabeAnfragen(arrayOf(FAEHIGKEIT)) ?: return Ergebnis.Fehler("Die KI-App fragt nicht nach der Freigabe.")
            return Ergebnis.Freigabe(pi)
        }
        val waehlen = status.getStringArray("modellWaehlen")?.toList() ?: status.getStringArrayList("modellWaehlen") ?: emptyList()
        if (FAEHIGKEIT in waehlen) return Ergebnis.Fehler("Wähle in der KI-App zuerst ein Modell für die Suche.", kiOeffnen = true)
        val modell = status.getString("modell") ?: ""
        if (FAEHIGKEIT !in faehig) {
            val fehlt = status.getStringArray("fehlendeModelle")?.isNotEmpty() == true || status.getStringArrayList("fehlendeModelle")?.isNotEmpty() == true
            return Ergebnis.Fehler(if (fehlt) "In der KI-App fehlt das Modell." else "Die KI-App kann diese Suche nicht.")
        }
        val kategorien = KiAntwort.kategorien()
        val kuechen = KiAntwort.kuechen(kuechenAusPaket)
        val auftrag = Bundle().apply {
            putString("art", "ort_suche")
            putString("text", eingabe)
            putString("sprache", "de")
            putString("quelle", "eigen")
            putBoolean("eilig", true)
            putStringArray("kategorien", kategorien.toTypedArray())
            putStringArray("kuechen", kuechen.toTypedArray())
            putStringArray("merkmale", KiAntwort.MERKMALE.toTypedArray())
        }
        val id = UUID.randomUUID().toString()
        val antwort = CompletableDeferred<Pair<Bundle?, Int>>()
        // Since version 4 the AI app says why, right before onFehler: grund and a sentence to show.
        var grund = ""
        var satz = ""
        val rueck = object : IKiAntwort.Stub() {
            override fun onFortschritt(anfrageId: String?, prozent: Int, phase: String?) {}
            override fun onTeil(anfrageId: String?, neuerText: String?) {}
            override fun onFertig(anfrageId: String?, ergebnis: Bundle?) { if (anfrageId == id) antwort.complete(ergebnis to 0) }
            override fun onFehler(anfrageId: String?, code: Int, meldung: String?) {
                if (anfrageId == id) { if (satz.isBlank()) satz = meldung ?: ""; antwort.complete(null to code) }
            }
            override fun onProblem(anfrageId: String?, problem: Bundle?) {
                if (anfrageId == id && problem != null) {
                    grund = problem.getString("grund") ?: ""
                    satz = problem.getString("satz") ?: ""
                }
            }
            override fun onPause(anfrageId: String?, grund: String?, wiederInSekunden: Int) { if (anfrageId == id) antwort.complete(null to 4) }
        }
        dienst.text(id, auftrag, rueck)
        val (ergebnis, code) = withTimeoutOrNull(60_000) { antwort.await() } ?: run {
            runCatching { dienst.abbrechen(id) }
            return Ergebnis.Fehler("Die KI braucht zu lange.")
        }
        if (ergebnis == null) {
            if (grund == "modell_waehlen") return Ergebnis.Fehler(satz.ifBlank { "Wähle in der KI-App zuerst ein Modell für die Suche." }, kiOeffnen = true)
            if (satz.isNotBlank() && code != 5) return Ergebnis.Fehler(satz.take(300))
            return Ergebnis.Fehler(
                when (code) {
                    1 -> "In der KI-App ist die Suche nicht freigegeben."
                    2 -> "In der KI-App fehlt das Modell."
                    3 -> "Die KI ist gerade beschäftigt."
                    4 -> "Gerade nicht möglich, später noch mal."
                    7 -> "Die KI hat das nicht verstanden."
                    else -> "Hat nicht geklappt."
                },
            )
        }
        val suche = KiAntwort.pruefen(
            liste = { k -> ergebnis.getStringArray(k)?.toList() ?: ergebnis.getStringArrayList(k) },
            text = { k -> ergebnis.getString(k) },
            kategorien = kategorien,
            kuechen = kuechen,
        ) ?: return Ergebnis.Fehler("Die KI hat das nicht verstanden.")
        return Ergebnis.Verstanden(suche, modell)
    }
}
