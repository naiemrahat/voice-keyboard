package com.naiem.voicekb

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

// অদৃশ্য সূচনা-স্ক্রিন: শুধু মাইক সার্ভিস চালু করে সাথে সাথে বন্ধ হয়।
// (Android শুধু সামনে থাকা অ্যাপকে মাইক সার্ভিস চালু করতে দেয়।)
class RecordActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setGravity(Gravity.TOP or Gravity.START)
        window.setLayout(1, 1)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        )
        // নোটিফিকেশন/টাইল থেকে দ্বিতীয়বার চাপলে: থামিয়ে লিখে দাও
        MicService.current?.let { it.stop(true); finish(); return }
        VoiceService.instance?.captureTarget()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            BubbleService.instance?.setState(BubbleService.ERROR, "মাইক পারমিশন নেই — অ্যাপ খুলে দাও")
            startActivity(Intent(this, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            try {
                startForegroundService(Intent(this, MicService::class.java))
            } catch (e: Exception) {
                BubbleService.instance?.setState(BubbleService.ERROR, "রেকর্ডিং চালু করা যায়নি")
            }
        }
        finish()
    }
}

// মাইক সার্ভিস: নোটিফিকেশনে "শুনছি" দেখিয়ে রেকর্ড করে, তাই Android মাঝপথে মাইক কাটে না।
class MicService : Service() {

    companion object {
        @Volatile var current: MicService? = null
    }

    @Volatile private var recording = false
    @Volatile private var send = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (current != null) return START_NOT_STICKY
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("mic", "রেকর্ডিং", NotificationManager.IMPORTANCE_LOW))
            val n = Notification.Builder(this, "mic")
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("🎤 শুনছি…")
                .setContentText("শেষ হলে ভাসমান বাটন আবার চাপো, বা নিচের ⏹ চাপো")
                .addAction(Notification.Action.Builder(null, "⏹ থামাও, লিখে দাও",
                    android.app.PendingIntent.getActivity(this, 3,
                        Intent(this, RecordActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        android.app.PendingIntent.FLAG_IMMUTABLE)).build())
                .setOngoing(true)
                .build()
            startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            BubbleService.instance?.setState(BubbleService.ERROR, "মাইক চালু করা যায়নি")
            stopSelf()
            return START_NOT_STICKY
        }
        current = this
        startRecording()
        return START_NOT_STICKY
    }

    private fun startRecording() {
        val minBuf = AudioRecord.getMinBufferSize(Stt.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Stt.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4)
        } catch (e: Exception) {
            BubbleService.instance?.setState(BubbleService.ERROR, "মাইক চালু করা যায়নি")
            finishService(); return
        }
        // পাখা/গাড়ি/টিভির মতো পেছনের আওয়াজ কমানো (থাকলে)
        try {
            if (android.media.audiofx.NoiseSuppressor.isAvailable())
                android.media.audiofx.NoiseSuppressor.create(rec.audioSessionId)?.enabled = true
        } catch (_: Exception) {}
        recording = true
        BubbleService.instance?.setState(BubbleService.LISTENING, "শুনছি… শেষ হলে আবার চাপো")
        val app = applicationContext

        thread { Stt.warmUp(app) }
        thread {
            val pcm = ByteArrayOutputStream()
            val buf = ByteArray(minBuf)
            val max = Stt.SAMPLE_RATE * 2 * 600   // সর্বোচ্চ ১০ মিনিট (তারপর নিজেই লিখে দেয়)
            try {
                rec.startRecording()
                var quietSince = System.currentTimeMillis()
                var lastUi = 0L
                var noise = 0.0          // ঘরের স্বাভাবিক আওয়াজ (নিজে থেকে শেখে)
                var frames = 0
                while (recording && pcm.size() < max) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    pcm.write(buf, 0, n)
                    // আওয়াজের মাত্রা মেপে বাটনে দেখাই
                    var sum = 0.0
                    var allZero = true
                    var i = 0
                    while (i + 1 < n) {
                        val v = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 255)).toShort().toInt()
                        if (v != 0) allZero = false
                        sum += (v * v).toDouble(); i += 2
                    }
                    val rms = Math.sqrt(sum / (n / 2))
                    val now = System.currentTimeMillis()
                    frames++
                    noise = if (frames < 5) rms else if (rms < noise) noise * 0.7 + rms * 0.3 else noise * 0.995 + rms * 0.005
                    val thr = maxOf(noise * 2.0, 90.0)   // এক বিঘত দূরের আস্তে কথাও যেন বাটনে দেখা যায়
                    val level = ((rms - thr) / maxOf(thr * 8, 400.0)).coerceIn(0.0, 1.0)
                    if (rms > thr) quietSince = now
                    if (now - lastUi > 80) {
                        lastUi = now
                        BubbleService.instance?.setLevel(if (rms > thr) 0.05 + level else 0.0, now - quietSince, allZero)
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
            }
            if (pcm.size() >= max) send = true
            val audio = pcm.toByteArray()
            Prefs.putString(app, "last_audio", Stt.describe(audio))
            finishService()
            if (send) Dictation.process(app, audio)
            else BubbleService.instance?.setState(BubbleService.IDLE, null)
        }
    }

    fun stop(sendIt: Boolean) {
        send = sendIt
        recording = false
    }

    private fun finishService() {
        current = null
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        stopSelf()
    }

    override fun onDestroy() {
        if (recording) { send = true; recording = false }
        if (current === this) current = null
        super.onDestroy()
    }
}
