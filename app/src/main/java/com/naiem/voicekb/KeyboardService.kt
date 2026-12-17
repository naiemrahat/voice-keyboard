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
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

// সিস্টেম কীবোর্ড: যেকোনো অ্যাপের টেক্সট ফিল্ডে দেখা যাবে।
// উপরের সারি: স্ট্যাটাস, থিম, মাইক। নিচের সারি: ভাষা, স্পেস, মুছুন, এন্টার।
class KeyboardService : InputMethodService() {

    private val sampleRate = 16000
    private val mainHandler = Handler(Looper.getMainLooper())

    private val englishRows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val banglaRows = listOf(
        "ক খ গ ঘ ঙ চ ছ জ ঝ ঞ",
        "ট ঠ ড ঢ ণ ত থ দ ধ ন",
        "প ফ ব ভ ম য র ল শ ষ স হ",
        "অ আ ই ঈ উ ঊ এ ঐ ও ঔ",
        "া ি ী ু ূ ে ৈ ো ৌ ্ ং ঃ ঁ"
    )

    @Volatile
    private var recording = false
    private var banglaMode = false
    private var darkMode = false

    private var container: LinearLayout? = null
    private var keysArea: LinearLayout? = null
    private var statusView: TextView? = null
    private var micButton: Button? = null

    override fun onCreateInputView(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(4), dp(4), dp(4), dp(4))
        // Android 15+ ইমার্সিভ মোডে নেভিগেশন বারের উপরে কীবোর্ড রাখতে নিচে প্যাডিং।
        root.setOnApplyWindowInsetsListener { v, insets ->
            val nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            v.setPadding(dp(4), dp(4), dp(4), dp(4) + nav)
            insets
        }
        container = root

        val toolbar = LinearLayout(this)
        toolbar.orientation = LinearLayout.HORIZONTAL
        toolbar.gravity = Gravity.CENTER_VERTICAL

        val status = TextView(this)
        status.textSize = 13f
        status.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        statusView = status
        toolbar.addView(status)

        toolbar.addView(makeKey("🌓", 0.6f) { toggleTheme() })

        val mic = makeKey("🎤 ভয়েস", 1.4f) { toggleRecording() }
        micButton = mic
        toolbar.addView(mic)

        root.addView(toolbar)

        val keys = LinearLayout(this)
        keys.orientation = LinearLayout.VERTICAL
        keysArea = keys
        root.addView(keys)

        applyTheme()
        buildKeys()
        return root
    }

    private fun buildKeys() {
        val area = keysArea ?: return
        area.removeAllViews()

        val rows = if (banglaMode) banglaRows else englishRows
        for (row in rows) {
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            val chars = if (banglaMode) row.split(" ").filter { it.isNotEmpty() } else row.map { it.toString() }
            for (ch in chars) {
                line.addView(makeKey(ch, 1f) { commit(ch) })
            }
            area.addView(line)
        }

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.addView(makeKey(if (banglaMode) "🌐 বাং" else "🌐 EN", 1.6f) { toggleLanguage() })
        bottom.addView(makeKey("স্পেস", 4f) { commit(" ") })
        bottom.addView(makeKey("⌫", 1.6f) { currentInputConnection?.deleteSurroundingText(1, 0) })
        bottom.addView(makeKey("↵", 1.6f) { sendDefaultEditorAction(true) })
        area.addView(bottom)
    }

    private fun makeKey(label: String, weight: Float, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.textSize = 16f
        b.setTextColor(if (darkMode) Color.WHITE else Color.BLACK)
        b.setBackgroundColor(if (darkMode) Color.parseColor("#3A3F47") else Color.WHITE)
        b.layoutParams = LinearLayout.LayoutParams(0, dp(48), weight).apply {
            setMargins(dp(2), dp(3), dp(2), dp(3))
        }
        b.setOnClickListener { onClick() }
        return b
    }

    private fun commit(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    private fun toggleLanguage() {
        banglaMode = !banglaMode
        buildKeys()
    }

    private fun toggleTheme() {
        darkMode = !darkMode
        applyTheme()
        buildKeys()
    }

    private fun applyTheme() {
        container?.setBackgroundColor(
            if (darkMode) Color.parseColor("#202124") else Color.parseColor("#D1D5DB")
        )
        statusView?.setTextColor(if (darkMode) Color.WHITE else Color.DKGRAY)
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
        micButton?.text = "⏹ থামাও"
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
                micButton?.text = "🎤 ভয়েস"
                setStatus("সেভ হয়েছে: ${out.length()} বাইট")
            }
        }
    }

    private fun setStatus(msg: String) {
        statusView?.text = msg
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
