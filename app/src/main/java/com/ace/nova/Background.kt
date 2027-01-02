package com.ace.nova

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

object BackgroundWork {
    fun start(ctx: Context) {
        try {
            val i = Intent(ctx, NovaBackgroundService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        } catch (e: Exception) { }
    }
    fun stop(ctx: Context) { try { ctx.stopService(Intent(ctx, NovaBackgroundService::class.java)) } catch (e: Exception) { } }
    fun setEnabled(ctx: Context, store: Store, on: Boolean) {
        store.backgroundWork = on
        if (on) {
            start(ctx)
            BackgroundSyncWorker.schedule(ctx)
        } else {
            stop(ctx)
        }
    }
}

class NovaBackgroundService : Service() {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var job: Job? = null
    private var lastSmsSync = 0L

    override fun onCreate() { super.onCreate(); Notify.ensureChannels(this) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val store = Store(applicationContext)
        if (!store.backgroundWork) { stopSelf(); return START_NOT_STICKY }
        val n = buildNotification(store)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(NOTIF_ID, n)
        } catch (e: Exception) { try { startForeground(NOTIF_ID, n) } catch (e2: Exception) { } }
        if (job == null || job?.isActive != true) startLoop()
        return START_STICKY
    }

    private fun startLoop() {
        job = scope.launch {
            while (isActive) {
                val store = Store(applicationContext)
                if (!store.backgroundWork) { stopSelf(); break }
                try {
                    val now = System.currentTimeMillis()
                    if (now - lastSmsSync > 60000L) {
                        lastSmsSync = now
                        MessageCenter.syncSms(applicationContext, store)
                    }
                    DeviceTaskRunner.runQueued(applicationContext)
                } catch (e: Exception) { }
                try {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIF_ID, buildNotification(Store(applicationContext)))
                } catch (e: Exception) { }
                delay(15000)
            }
        }
    }

    private fun buildNotification(store: Store): Notification {
        val parts = ArrayList<String>()
        parts.add(if (store.screenWatch) (if (store.screenWatchPaused) "screen watch paused" else "screen watch on") else "screen watch off")
        parts.add("sms " + MessageCenter.smsCount(store))
        parts.add("wa " + MessageCenter.waCount(store))
        val q = DeviceTaskRunner.queueCount(store)
        if (q > 0) parts.add("$q task queued")
        val pi = PendingIntent.getActivity(this, 7100, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, Notify.CH_BG)
            .setSmallIcon(R.drawable.ic_stat_nova)
            .setContentTitle("Background work on")
            .setContentText(parts.joinToString(" \u00b7 "))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .build()
    }

    override fun onDestroy() { job?.cancel(); scope.cancel(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object { const val NOTIF_ID = 7100 }
}

class BackgroundSyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        if (!store.backgroundWork) return Result.success()
        try { MessageCenter.syncSms(applicationContext, store) } catch (e: Exception) { }
        try { DeviceTaskRunner.runQueued(applicationContext) } catch (e: Exception) { }
        BackgroundWork.start(applicationContext)
        return Result.success()
    }
    companion object {
        fun schedule(ctx: Context) {
            try {
                val req = PeriodicWorkRequestBuilder<BackgroundSyncWorker>(15, TimeUnit.MINUTES).build()
                WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("nova_bg_sync", ExistingPeriodicWorkPolicy.UPDATE, req)
            } catch (e: Exception) { }
        }
    }
}
