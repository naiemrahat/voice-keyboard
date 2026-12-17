package com.naiem.voicekb

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

// অদৃশ্য রেকর্ডার: কোনো প্যানেল দেখায় না, লেখার ঘর থেকে ফোকাসও কাড়ে না।
// (Android-এ মাইক ব্যবহারের জন্য একটা চালু Activity লাগে, তাই এটা ১ পিক্সেলের।)
// ভাসমান বাটন আবার চাপলে থামে।
class RecordActivity : Activity() {

    companion object {
        @Volatile var current: RecordActivity? = null
    }

    @Volatile private var recording = false
    @Volatile private var send = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setGravity(Gravity.TOP or Gravity.START)
        window.setLayout(1, 1)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        )

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            VoiceService.instance?.setState(VoiceService.ERROR, "মাইক পারমিশন নেই — অ্যাপ খুলে দাও")
            startActivity(Intent(this, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        current = this
        startRecording()
    }

    private fun startRecording() {
        val minBuf = AudioRecord.getMinBufferSize(Stt.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Stt.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4)
        } catch (e: Exception) {
            VoiceService.instance?.setState(VoiceService.ERROR, "মাইক চালু করা যায়নি")
            finish(); return
        }
        recording = true
        VoiceService.instance?.setState(VoiceService.LISTENING, "শুনছি… শেষ হলে আবার চাপো")
        val app = applicationContext

        thread {
            val pcm = ByteArrayOutputStream()
            val buf = ByteArray(minBuf)
            val max = Stt.SAMPLE_RATE * 2 * 180   // সর্বোচ্চ ৩ মিনিট
            try {
                rec.startRecording()
                while (recording && pcm.size() < max) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) pcm.write(buf, 0, n)
                }
            } catch (_: Exception) {
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
            }
            if (pcm.size() >= max) send = true   // সময় শেষ হলে নিজেই লিখে দেবে
            runOnUiThread { finish() }
            if (send) Dictation.process(app, pcm.toByteArray())
            else VoiceService.instance?.setState(VoiceService.IDLE, null)
        }
    }

    // ভাসমান বাটন আবার চাপলে
    fun stop(sendIt: Boolean) {
        send = sendIt
        recording = false
    }

    override fun onDestroy() {
        if (current === this) current = null
        if (recording) { send = true; recording = false }
        super.onDestroy()
    }
}
