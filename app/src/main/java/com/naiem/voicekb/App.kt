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

// ফোন চালু হলে বা অ্যাপ আপডেট হলে ভাসমান বাটন আবার চালু করে (সুইচ চালু থাকলে)
class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (Prefs.getString(ctx, "bubble_on", "1") == "1") BubbleService.start(ctx)
    }
}
