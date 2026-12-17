package com.naiem.voicekb

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread
import kotlin.math.sqrt

// ভাসমান বাটন চাপলে নিচে আসা ছোট রেকর্ডিং প্যানেল। খুলেই শোনা শুরু করে।
class RecordActivity : Activity() {

    @Volatile private var recording = false
    @Volatile private var send = false
    private var started = 0L
    private lateinit var status: TextView
    private lateinit var level: View
    private lateinit var levelTrack: FrameLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#55000000"))
        root.setOnClickListener { finishRecording(true) }   // বাইরে চাপলে শেষ

        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(20), dp(20), dp(20), dp(20))
        card.isClickable = true
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#1F2329"))
        bg.cornerRadii = floatArrayOf(dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), 0f, 0f, 0f, 0f)
        card.background = bg

        status = TextView(this)
        status.text = "🔴 বলুন… (বাংলা বা English)"
        status.textSize = 18f
        status.setTextColor(Color.WHITE)
        status.gravity = Gravity.CENTER
        card.addView(status)

        levelTrack = FrameLayout(this)
        val trackBg = GradientDrawable(); trackBg.setColor(Color.parseColor("#33FFFFFF")); trackBg.cornerRadius = dp(4).toFloat()
        levelTrack.background = trackBg
        level = View(this)
        val lvBg = GradientDrawable(); lvBg.setColor(Color.parseColor("#4F7CFF")); lvBg.cornerRadius = dp(4).toFloat()
        level.background = lvBg
        levelTrack.addView(level, FrameLayout.LayoutParams(0, dp(8)))
        card.addView(levelTrack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(8)).apply {
            setMargins(0, dp(16), 0, dp(18))
        })

        val buttons = LinearLayout(this)
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.addView(button("✕  বাতিল", "#3A3F47") { finishRecording(false) },
            LinearLayout.LayoutParams(0, dp(54), 1f).apply { setMargins(0, 0, dp(8), 0) })
        buttons.addView(button("✓  শেষ, লিখে দাও", "#4F7CFF") { finishRecording(true) },
            LinearLayout.LayoutParams(0, dp(54), 1.6f))
        card.addView(buttons)

        root.addView(card, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startRecording()
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
    }

    private fun button(text: String, color: String, onClick: () -> Unit): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = 16f
        t.setTextColor(Color.WHITE)
        t.gravity = Gravity.CENTER
        val g = GradientDrawable(); g.setColor(Color.parseColor(color)); g.cornerRadius = dp(14).toFloat()
        t.background = g
        t.setOnClickListener { onClick() }
        return t
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startRecording()
        else {
            Toast.makeText(this, "মাইক পারমিশন ছাড়া ভয়েস কাজ করবে না", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun startRecording() {
        val minBuf = AudioRecord.getMinBufferSize(Stt.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Stt.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4)
        } catch (e: Exception) {
            Toast.makeText(this, "মাইক চালু করা যায়নি", Toast.LENGTH_LONG).show(); finish(); return
        }
        recording = true
        started = System.currentTimeMillis()
        val app = applicationContext

        thread {
            val pcm = ByteArrayOutputStream()
            val buf = ShortArray(minBuf / 2)
            val bytes = ByteArray(buf.size * 2)
            val max = Stt.SAMPLE_RATE * 2 * 180   // সর্বোচ্চ ৩ মিনিট
            try {
                rec.startRecording()
                while (recording && pcm.size() < max) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    var sum = 0.0
                    for (i in 0 until n) {
                        val s = buf[i].toInt()
                        sum += (s * s).toDouble()
                        bytes[i * 2] = (s and 255).toByte()
                        bytes[i * 2 + 1] = ((s shr 8) and 255).toByte()
                    }
                    pcm.write(bytes, 0, n * 2)
                    val rms = sqrt(sum / n)
                    runOnUiThread { showLevel(rms) }
                }
            } catch (_: Exception) {
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
            }
            if (send) Dictation.process(app, pcm.toByteArray())
        }
    }

    private fun showLevel(rms: Double) {
        val frac = (rms / 6000.0).coerceIn(0.03, 1.0)
        val w = (levelTrack.width * frac).toInt()
        level.layoutParams = (level.layoutParams as FrameLayout.LayoutParams).apply { width = w }
        level.requestLayout()
        val sec = (System.currentTimeMillis() - started) / 1000
        status.text = "🔴 বলুন… ${sec / 60}:${"%02d".format(sec % 60)}"
    }

    private fun finishRecording(sendIt: Boolean) {
        if (!recording) { finish(); return }
        send = sendIt
        recording = false
        if (sendIt) Toast.makeText(this, "⏳ লেখা তৈরি হচ্ছে…", Toast.LENGTH_SHORT).show()
        finish()
    }

    // অন্য কোথাও চলে গেলে যতটুকু বলা হয়েছে সেটা লিখে দেবে
    override fun onPause() {
        super.onPause()
        if (recording) {
            send = true
            recording = false
            finish()
        }
    }
}
