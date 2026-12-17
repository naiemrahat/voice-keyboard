package com.naiem.voicekb

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// অ্যাপ ক্র্যাশ করলে কারণটা সেভ করে রাখে (সেটআপ স্ক্রিনে দেখা যাবে)
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                val time = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date())
                getSharedPreferences("voicekb", Context.MODE_PRIVATE).edit()
                    .putString("crash", "$time\n" + sw.toString().take(1500)).commit()
            } catch (_: Exception) {
            }
            prev?.uncaughtException(t, e)
        }
    }
}

// স্থায়ী নোটিফিকেশনসহ চালু থাকে, যাতে ফোনের ব্যাটারি সেভার অ্যাপটা বন্ধ না করে
class KeepAliveService : Service() {

    companion object {
        fun start(ctx: Context) {
            try {
                ctx.startForegroundService(Intent(ctx, KeepAliveService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("alive", "Voice Type চালু", NotificationManager.IMPORTANCE_MIN))
            val open = PendingIntent.getActivity(
                this, 0, Intent(this, SetupActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(this, "alive")
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("🎤 Voice Type চালু আছে")
                .setContentText("ভাসমান বাটন চেপে কথা বলুন · Built by Naiem")
                .setContentIntent(open)
                .setOngoing(true)
                .build()
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (_: Exception) {
            stopSelf()
        }
        return START_STICKY
    }
}
