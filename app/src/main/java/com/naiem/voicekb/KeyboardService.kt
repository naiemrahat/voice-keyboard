package com.naiem.voicekb

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

// সিস্টেম কীবোর্ড: যেকোনো অ্যাপের টেক্সট ফিল্ডে এটি দেখা যাবে।
// এখন ইংরেজি কী ও মাইক বাটন আছে। ট্রান্সক্রিপশন পরের ধাপে যোগ হবে।
class KeyboardService : InputMethodService() {

    private val sampleRate = 16000
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var recording = false
    private var statusView: TextView? = null
    private var micButton: Button? = null

    override fun onCreateInputView(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#E8EAED"))
        root.setPadding(8, 8, 8, 8)

        val status = TextView(this)
        status.gravity = Gravity.CENTER
        status.textSize = 13f
        statusView = status
        root.addView(status)

        for (row in listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")) {
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            for (ch in row) {
                line.addView(makeKey(ch.toString(), 1f) {
                    currentInputConnection?.commitText(ch.toString(), 1)
                })
            }
            root.addView(line)
        }

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.addView(makeKey("␣", 4f) {
            currentInputConnection?.commitText(" ", 1)
        })
        bottom.addView(makeKey("⌫", 1.5f) {
            currentInputConnection?.deleteSurroundingText(1, 0)
        })
        val mic = makeKey("🎤", 2f) { toggleRecording() }
        micButton = mic
        bottom.addView(mic)
        bottom.addView(makeKey("↵", 1.5f) {
            currentInputConnection?.commitText("\n", 1)
        })
        root.addView(bottom)

        return root
    }

    private fun makeKey(label: String, weight: Float, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.layoutParams = LinearLayout.LayoutParams(0, 130, weight).apply {
            setMargins(4, 4, 4, 4)
        }
        b.setOnClickListener { onClick() }
        return b
    }

    private fun toggleRecording() {
        if (recording) {
            recording = false
            setStatus("থামানো হচ্ছে...")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setStatus("মাইক পারমিশন নেই। অ্যাপের সেটআপ স্ক্রিন থেকে দাও।")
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

        recording = true
        micButton?.text = "⏹"
        setStatus("রেকর্ড হচ্ছে...")

        val out = File(filesDir, "keyboard_test.pcm")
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
            mainHandler.post {
                micButton?.text = "🎤"
                setStatus("সেভ হয়েছে: ${out.length()} বাইট")
            }
        }
    }

    private fun setStatus(msg: String) {
        statusView?.text = msg
    }
}
