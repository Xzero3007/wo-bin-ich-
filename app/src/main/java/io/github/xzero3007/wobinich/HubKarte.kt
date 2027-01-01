package io.github.xzero3007.wobinich

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import app.handy.hub.karte.IHubKarte
import app.handy.hub.karte.IHubKarteAntwort
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The way out through the hub: map packages from the owner's server and bus
 * and train from Transitous, fetched by the hub (app.handy.hub), which must
 * be signed with exactly the one certificate this build knows
 * (BuildConfig.HUB_SIEGEL). The hub checks this app the same way. Blocking
 * calls: never on the main thread.
 */
object HubKarte {
    /** [grund]: kein_hub, hub_alt, kein_server, nicht_erlaubt, netz, server, abgebrochen, … */
    class HubFehler(val grund: String, satz: String) : java.io.IOException(satz)

    private const val AKTION = "app.handy.hub.KARTE"

    /** True when the hub is on the phone and its certificate is the expected one. */
    fun verfuegbar(context: Context): Boolean = runCatching { siegelOk(context) }.getOrDefault(false)

    private fun siegelOk(context: Context): Boolean {
        val info = context.packageManager.getPackageInfo(BuildConfig.HUB_PAKET, PackageManager.GET_SIGNING_CERTIFICATES)
        val signing = info.signingInfo ?: return false
        if (signing.hasMultipleSigners()) return false
        val certs = signing.apkContentsSigners ?: return false
        if (certs.size != 1) return false
        val sha = MessageDigest.getInstance("SHA-256").digest(certs[0].toByteArray()).joinToString("") { "%02x".format(it) }
        return sha == BuildConfig.HUB_SIEGEL.lowercase()
    }

    /** Binds the hub's door, runs [block] and lets go again. */
    private fun <T> mit(context: Context, block: (IHubKarte) -> T): T {
        check(Looper.myLooper() != Looper.getMainLooper()) { "HubKarte on the main thread" }
        if (!verfuegbar(context)) throw HubFehler("kein_hub", "Der Hub ist nicht installiert. Karten, Bus und Bahn kommen nur über den Hub.")
        val app = context.applicationContext
        val fertig = CountDownLatch(1)
        var dienst: IHubKarte? = null
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                // The service must be the checked app's own.
                if (name.packageName == BuildConfig.HUB_PAKET && runCatching { siegelOk(app) }.getOrDefault(false)) {
                    dienst = IHubKarte.Stub.asInterface(binder)
                }
                fertig.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName) {}
            override fun onNullBinding(name: ComponentName) { fertig.countDown() }
        }
        val intent = Intent(AKTION).setPackage(BuildConfig.HUB_PAKET)
        val bound = runCatching { app.bindService(intent, c, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        try {
            if (!bound) throw HubFehler("hub_alt", "Der Hub kennt Karten noch nicht. Bitte den Hub aktualisieren.")
            fertig.await(10, TimeUnit.SECONDS)
            val d = dienst ?: throw HubFehler("kein_hub", "Der Hub antwortet nicht.")
            if (d.version() < 1) throw HubFehler("hub_alt", "Der Hub ist zu alt für Karten. Bitte den Hub aktualisieren.")
            return block(d)
        } catch (e: android.os.RemoteException) {
            throw HubFehler("kein_hub", "Die Verbindung zum Hub ist abgerissen.")
        } finally {
            if (bound) runCatching { app.unbindService(c) }
        }
    }

    /** The hub's switches for maps and bus and train (only on a tap). */
    fun einstellungenOeffnen(context: Context) {
        runCatching {
            context.startActivity(Intent("app.handy.hub.KARTE_EINSTELLEN").setPackage(BuildConfig.HUB_PAKET).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** The map server's manifest.json, through the hub (at most 1 MB). [nachts]: nobody tapped for it. */
    fun pakete(context: Context, nachts: Boolean): String = mit(context) { hub ->
        text(hub, 1 shl 20) { id, ziel, a -> hub.pakete(id, nachts, ziel, a) }
    }

    /** A Transitous answer ("plan" or "stoptimes" with today's query), through the hub (at most 8 MB). */
    fun bahn(context: Context, art: String, anfrage: String): String = mit(context) { hub ->
        text(hub, 8 shl 20) { id, ziel, a -> hub.bahn(id, art, anfrage, ziel, a) }
    }

    private fun text(hub: IHubKarte, grenze: Int, rufen: (String, ParcelFileDescriptor, IHubKarteAntwort) -> Unit): String {
        var text = ""
        strom(hub, { false }, rufen, { _, _ -> }) { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > grenze) throw HubFehler("server", "Die Antwort ist zu groß.")
            }
            text = out.toString("UTF-8")
        }
        return text
    }

    /**
     * Streams one package file from byte [ab] on: [start] gets where the
     * bytes start (0: the whole file came) and how many come, [lesen] reads
     * them. [stopped] is asked while waiting; the hub is told to stop then.
     */
    fun datei(
        context: Context, nachts: Boolean, region: String, datei: String, ab: Long,
        stopped: () -> Boolean, start: (Long, Long) -> Unit, lesen: (InputStream) -> Unit,
    ) = mit(context) { hub ->
        strom(hub, stopped, { id, ziel, a -> hub.datei(id, nachts, region, datei, ab, ziel, a) }, start, lesen)
    }

    /**
     * One job through a pipe: done only with onFertig AND the end of the
     * stream (a hub that dies gives only the end: that is an error).
     */
    private fun strom(
        hub: IHubKarte, stopped: () -> Boolean,
        rufen: (String, ParcelFileDescriptor, IHubKarteAntwort) -> Unit,
        start: (Long, Long) -> Unit, lesen: (InputStream) -> Unit,
    ) {
        val id = UUID.randomUUID().toString()
        val begonnen = CountDownLatch(1)
        val ende = CountDownLatch(1)
        var ab = 0L
        var laenge = -1L
        var fertig = false
        var fehler: HubFehler? = null
        val antwort = object : IHubKarteAntwort.Stub() {
            override fun onStart(auftrag: String?, a: Long, l: Long) {
                if (auftrag == id) { ab = a; laenge = l; begonnen.countDown() }
            }
            override fun onFertig(auftrag: String?) { if (auftrag == id) { fertig = true; begonnen.countDown(); ende.countDown() } }
            override fun onFehler(auftrag: String?, grund: String?, satz: String?) {
                if (auftrag == id) {
                    fehler = HubFehler(grund ?: "server", (satz ?: "").take(300).ifBlank { "Der Hub meldet einen Fehler." })
                    begonnen.countDown(); ende.countDown()
                }
            }
        }
        val pipe = ParcelFileDescriptor.createPipe()
        try {
            rufen(id, pipe[1], antwort)
        } finally {
            // The hub has its own copy now; ours must go, or the stream never ends.
            runCatching { pipe[1].close() }
        }
        ParcelFileDescriptor.AutoCloseInputStream(pipe[0]).use { input ->
            var gewartet = 0
            while (!begonnen.await(1, TimeUnit.SECONDS)) {
                if (stopped()) { runCatching { hub.abbrechen(id) }; throw java.io.IOException("angehalten") }
                if (++gewartet >= 90) { runCatching { hub.abbrechen(id) }; throw HubFehler("netz", "Der Hub bekommt keine Antwort.") }
            }
            fehler?.let { throw it }
            if (!fertig) start(ab, laenge)
            try {
                lesen(input)
            } catch (e: java.io.IOException) {
                runCatching { hub.abbrechen(id) }
                throw fehler ?: e
            }
        }
        // The stream has ended: only onFertig says that all of it came.
        ende.await(10, TimeUnit.SECONDS)
        fehler?.let { throw it }
        if (!fertig) throw HubFehler("netz", "Die Übertragung vom Hub brach ab.")
    }

    /** What to offer for a reason: the hub's switches, or nothing. */
    fun zumHub(grund: String) = grund == "ausgeschaltet" || grund == "kein_server"
}
