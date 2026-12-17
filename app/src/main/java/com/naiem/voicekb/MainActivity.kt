package com.naiem.voicekb

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

// ধাপ ১: শুধু মাইক থেকে রেকর্ড করা যাচাই। ট্রান্সক্রিপশন পরের ধাপে যোগ হবে।
class MainActivity : ComponentActivity() {

    private val sampleRate = 16000
    private var recording = false
    private var recorder: AudioRecord? = null
    private lateinit var status: TextView
    private lateinit var button: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        status = TextView(this).apply {
            text = "প্রস্তুত"
            textSize = 18f
            gravity = Gravity.CENTER
        }
        button = Button(this).apply {
            text = "রেকর্ড শুরু"
            setOnClickListener { onButtonClick() }
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.WHITE)
            setPadding(48, 48, 48, 48)
            addView(status)
            addView(button)
        })

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
    }

    private fun onButtonClick() {
        if (recording) stopRecording() else startRecording()
    }

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.text = "মাইক পারমিশন দাও"
            return
        }
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        recorder = rec
        recording = true
        button.text = "থামাও"
        status.text = "রেকর্ড হচ্ছে..."

        val out = File(filesDir, "test.pcm")
        thread {
            val buffer = ByteArray(minBuf)
            FileOutputStream(out).use { fos ->
                rec.startRecording()
                while (recording) {
                    val n = rec.read(buffer, 0, buffer.size)
                    if (n > 0) fos.write(buffer, 0, n)
                }
            }
            rec.stop()
            rec.release()
            runOnUiThread {
                status.text = "সেভ হয়েছে: ${out.length()} বাইট (16kHz PCM)"
            }
        }
    }

    private fun stopRecording() {
        recording = false
        recorder = null
        button.text = "রেকর্ড শুরু"
    }
}
