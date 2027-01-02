package io.github.xzero3007.wobinich

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Loads packages in the background with a notification, so it goes on when
 * the app is closed or the screen is off. Runs only on Wi-Fi (unmetered);
 * when the Wi-Fi goes away it waits and continues where it stopped.
 *
 * With no region given it is the nightly update: every region on the phone
 * whose files changed on the server, only on Wi-Fi while charging.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val one = inputData.getString(REGION)
        // With the emergency switch the app goes out itself: only on Wi-Fi at home.
        if (Netz.selbst(ctx) && !Packages.onHomeNetwork(ctx)) {
            return if (one == null) Result.success() else { Packages.report(status = "Wartet auf WLAN …"); Result.retry() }
        }
        val regions = if (one != null) listOf(one) else runCatching { Packages.outdated(ctx) }.getOrElse { e ->
            // A switch that is off in the hub is no reason to try again and again.
            return if (e is HubKarte.HubFehler && e.grund != "netz") Result.success() else Result.retry()

        }
        if (regions.isEmpty()) return Result.success()
        // Android may refuse a foreground service started from the background
        // (the nightly run, a retry): then it runs in shorter turns and
        // continues each time where it stopped.
        runCatching { setForeground(info("Pakete werden geladen", null)) }
        var last = 0L
        return try {
            for (r in regions) {
                Packages.fetch(ctx, r, nachts = one == null, stopped = { isStopped }) { what, part ->
                    Packages.report(status = "Lade $what …", progress = part)
                    val now = System.currentTimeMillis()
                    if (now - last > 1500) {
                        last = now
                        runCatching { notify(ctx, info(what, part)) }
                    }
                }
                Packages.loaded(ctx, r, nachts = one == null)
            }
            Result.success()
        } catch (e: Exception) {
            // Only a broken connection is worth another try, not a switch that is off in the hub.
            // "nicht_zuhause" after a start (the Wi-Fi went away midway) is worth a later try too;
            // at the first tap its sentence is shown and the half file kept for next time.
            val nochmal = e !is HubKarte.HubFehler || e.grund == "netz" || (e.grund == "nicht_zuhause" && runAttemptCount > 0)
            if (nochmal && runAttemptCount < 20 && (e is java.io.IOException || e.message?.contains("neu geladen") == true)) {
                Packages.report(status = "Unterbrochen, geht gleich weiter …")
                Result.retry()
            } else if (one == null && e is HubKarte.HubFehler) {
                // At night: stop quietly (not at home, switched off in the hub).
                Packages.report(busy = false)
                Result.success()
            } else {
                Packages.report(error = e.message ?: e.toString(), busy = false, hub = e is HubKarte.HubFehler && HubKarte.zumHub(e.grund))
                Result.failure()
            }
        }
    }

    override suspend fun getForegroundInfo() = info("Pakete werden geladen", null)

    private fun info(text: String, part: Float?): ForegroundInfo {
        val ctx = applicationContext
        channel(ctx)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Wo bin ich? lädt Karten")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(1000, ((part ?: 0f) * 1000).toInt(), part == null)
            .build()
        return ForegroundInfo(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun notify(ctx: Context, fi: ForegroundInfo) {
        ctx.getSystemService(NotificationManager::class.java)?.notify(NOTE_ID, fi.notification)
    }

    companion object {
        private const val REGION = "region"
        private const val CHANNEL = "downloads"
        private const val NOTE_ID = 7
        private const val NIGHTLY = "nightly-update"

        private fun channel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Karten laden", NotificationManager.IMPORTANCE_LOW))
            }
        }

        /**
         * Loads one region now. Through the hub with no network condition:
         * GrapheneOS may show this app no network at all (its right
         * "Netzwerk" taken away), and the hub checks by itself that it is at
         * home. Only the emergency switch waits for Wi-Fi here.
         */
        fun start(context: Context, regionId: String) {
            val bedingung = Constraints.Builder()
            if (Netz.selbst(context)) bedingung.setRequiredNetworkType(NetworkType.UNMETERED)
            val req = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(REGION to regionId))
                .setConstraints(bedingung.build())
                .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("download-$regionId", ExistingWorkPolicy.KEEP, req)
        }

        /**
         * The nightly update: once a day, first around 3 am, while charging.
         * No network condition (see [start]); the hub says when it is not at
         * home, and with the emergency switch the worker looks for Wi-Fi itself.
         * Off removes it.
         */
        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            if (!Prefs.nightly(context)) {
                wm.cancelUniqueWork(NIGHTLY)
                return
            }
            val now = LocalDateTime.now()
            var at = now.with(LocalTime.of(3, 0))
            if (!at.isAfter(now)) at = at.plusDays(1)
            val req = PeriodicWorkRequestBuilder<DownloadWorker>(24, TimeUnit.HOURS, 3, TimeUnit.HOURS)
                .setInitialDelay(Duration.between(now, at).toMinutes(), TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresCharging(true)
                        .build(),
                )
                .build()
            // UPDATE, not KEEP: a nightly job from an older version still waits for Wi-Fi.
            wm.enqueueUniquePeriodicWork(NIGHTLY, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
