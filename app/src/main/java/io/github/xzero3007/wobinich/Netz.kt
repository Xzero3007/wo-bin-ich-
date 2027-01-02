package io.github.xzero3007.wobinich

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * The one place that decides whether this app may go online by itself.
 * Normally never: maps, bus and train come through the hub (HubKarte).
 * Only the emergency switch (Einstellungen, off by default) lets the app
 * fetch them itself, for at most [DAUER_MS], and then only from the same
 * places as before (the owner's map server, api.transitous.org). Every
 * connection the app makes asks [selbst] first.
 *
 * Android gives the internet right through the manifest, so it has to stay
 * there for the switch to work at all. GrapheneOS can take it away as the
 * right "Netzwerk"; then the system blocks it too, switch or not.
 */
object Netz {
    const val DAUER_MS = 24L * 60 * 60 * 1000

    private fun prefs(context: Context) = context.getSharedPreferences("netz", Context.MODE_PRIVATE)

    /** True while the emergency switch is on (and not yet run out). */
    fun selbst(context: Context, jetzt: Long = System.currentTimeMillis()): Boolean = an(prefs(context).getLong("bis", 0), jetzt)

    /** Pure: the switch, set until [bis], is on at [jetzt]. */
    internal fun an(bis: Long, jetzt: Long) = bis > jetzt && bis - jetzt <= DAUER_MS

    /** Until when it is on (ms), 0 when off. */
    fun bis(context: Context): Long = prefs(context).getLong("bis", 0).takeIf { selbst(context) } ?: 0

    fun setSelbst(context: Context, on: Boolean) {
        prefs(context).edit().putLong("bis", if (on) System.currentTimeMillis() + DAUER_MS else 0).apply()
    }

    /** Throws unless the switch is on: the guard before every connection of the app's own. */
    fun pruefen(context: Context) {
        if (!selbst(context)) throw SecurityException("Wo bin ich geht nicht selbst ins Internet (Notfall-Schalter aus).")
    }

    /** The app's page in the phone's settings, where GrapheneOS shows the right "Netzwerk". */
    fun appInfoOeffnen(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    const val GRAPHENE_HINWEIS = "Kommt trotz Schalter keine Verbindung zustande, sperrt vermutlich GrapheneOS das Netz für diese App: " +
        "Einstellungen → Apps → Wo bin ich? → Berechtigungen → Netzwerk erlauben. Danach dort wieder entziehen."
}
