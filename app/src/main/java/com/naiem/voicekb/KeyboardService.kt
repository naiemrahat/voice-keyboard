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
import android.view.WindowInsets
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

// সিস্টেম কীবোর্ড: যেকোনো অ্যাপের টেক্সট ফিল্ডে দেখা যাবে।
// ভয়েস: 🎤 চাপলে শোনা শুরু, আবার চাপলে থামবে এবং লেখা টেক্সট ফিল্ডে বসবে।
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
    private val emojis = (
        "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😍 🥰 😘 😋 😛 😜 🤪 😎 🤩 🥳 😏 " +
        "😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 😢 😭 😤 😠 😡 🤬 😱 😨 😰 😓 🤗 🤔 🤭 🤫 " +
        "😶 😐 😑 😬 🙄 😯 😴 😷 🤒 🤕 🤢 🤮 🤧 🥵 🥶 😵 🤯 🤠 🥸 😈 👻 💀 🤡 👽 🤖 " +
        "💩 😺 😸 😹 😻 😼 😽 🙀 😿 😾 👍 👎 👏 🙏 💪 ❤️ 💔 🔥 ⭐ ✨ 🎉 🎂 🌹 💯 ✅ ❌"
        ).split(" ")

    @Volatile
    private var recording = false
    private var banglaMode = false
    private var darkMode = false
    private var showEmoji = false

    private var container: LinearLayout? = null
    private var keysHost: ScrollView? = null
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

        toolbar.addView(makeKey("😀", 0.6f) { toggleEmoji() })
        toolbar.addView(makeKey("🌓", 0.6f) { toggleTheme() })
        val mic = makeKey("🎤 ভয়েস", 1.4f) { toggleRecording() }
        micButton = mic
        toolbar.addView(mic)
        root.addView(toolbar)

        val area = LinearLayout(this)
        area.orientation = LinearLayout.VERTICAL
        keysArea = area

        val host = ScrollView(this)
        host.addView(area)
        keysHost = host
        root.addView(host)

        applyTheme()
        buildKeys()
        return root
    }

    private fun buildKeys() {
        val area = keysArea ?: return
        area.removeAllViews()

        // ইমোজি মোডে স্ক্রল করা যায় এমন উচ্চতা, অক্ষর মোডে প্রয়োজন অনুযায়ী।
        keysHost?.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            if (showEmoji) dp(330) else LinearLayout.LayoutParams.WRAP_CONTENT
        )

        if (showEmoji) {
            for (chunk in emojis.chunked(8)) {
                val line = LinearLayout(this)
                line.orientation = LinearLayout.HORIZONTAL
                for (e in chunk) {
                    line.addView(makeKey(e, 1f) { commit(e) })
                }
                area.addView(line)
            }
            val bottom = LinearLayout(this)
            bottom.orientation = LinearLayout.HORIZONTAL
            bottom.addView(makeKey("ABC", 1.6f) { showEmoji = false; buildKeys() })
            bottom.addView(makeKey("স্পেস", 4f) { commit(" ") })
            bottom.addView(makeKey("⌫", 1.6f) { currentInputConnection?.deleteSurroundingText(1, 0) })
            bottom.addView(makeKey("↵", 1.6f) { sendDefaultEditorAction(true) })
            area.addView(bottom)
            return
        }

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

    private fun toggleEmoji() {
        showEmoji = !showEmoji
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
        if (KeyStore.get(this).isEmpty()) {
            setStatus("API key নেই। Voice Keyboard অ্যাপ খুলে key বসাও")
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
        setStatus("শুনছি...")

        thread {
            val pcmOut = ByteArrayOutputStream()
            val chunk = ByteArray(minBuf)
            rec.startRecording()
            while (recording) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n > 0) pcmOut.write(chunk, 0, n)
            }
            rec.stop()
            rec.release()
            val pcm = pcmOut.toByteArray()

            mainHandler.post {
                micButton?.text = "🎤 ভয়েস"
                setStatus("বুঝছি...")
            }

            val result = try {
                transcribe(pcm)
            } catch (e: Exception) {
                "ERR:" + (e.message ?: "অজানা সমস্যা")
            }
            mainHandler.post { handleResult(result) }
        }
    }

    private fun handleResult(result: String) {
        when {
            result.startsWith("ERR:") -> setStatus("ত্রুটি: " + result.removePrefix("ERR:"))
            result.isEmpty() -> setStatus("কিছু শোনা যায়নি")
            else -> {
                commit(result + " ")
                setStatus("লেখা হয়েছে")
            }
        }
    }

    // Google Cloud Speech-to-Text (বাংলা + ইংরেজি মিশ্র)। কী না থাকলে স্পষ্ট বার্তা দেয়।
    private fun transcribe(pcm: ByteArray): String {
        val key = KeyStore.get(this)
        if (key.isEmpty()) throw IllegalStateException("API key নেই। Voice Keyboard অ্যাপ খুলে key বসাও")
        if (pcm.isEmpty()) return ""

        val config = JSONObject()
            .put("encoding", "LINEAR16")
            .put("sampleRateHertz", sampleRate)
            .put("languageCode", "bn-BD")
            .put("alternativeLanguageCodes", JSONArray().put("en-US"))
            .put("enableAutomaticPunctuation", true)
        val audio = JSONObject()
            .put("content", android.util.Base64.encodeToString(pcm, android.util.Base64.NO_WRAP))
        val body = JSONObject()
            .put("config", config)
            .put("audio", audio)

        val conn = URL("https://speech.googleapis.com/v1/speech:recognize")
            .openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("X-Goog-Api-Key", key)
            conn.doOutput = true
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?: throw IllegalStateException("সার্ভার $code")
            val text = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) throw IllegalStateException("সার্ভার $code")

            val results = JSONObject(text).optJSONArray("results") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until results.length()) {
                val alts = results.getJSONObject(i).getJSONArray("alternatives")
                sb.append(alts.getJSONObject(0).getString("transcript"))
            }
            return sb.toString().trim()
        } finally {
            conn.disconnect()
        }
    }

    private fun setStatus(msg: String) {
        statusView?.text = msg
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
