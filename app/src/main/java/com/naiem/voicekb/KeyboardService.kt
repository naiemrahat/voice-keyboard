package com.naiem.voicekb

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Base64
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

// সিস্টেম কীবোর্ড। মোড: English, বাংলিশ (ami → আমি), বাংলা অক্ষর।
// প্যানেল: অক্ষর, চিহ্ন/সংখ্যা, ইমোজি, ক্লিপবোর্ড, মেনু। ভয়েস: Gemini দিয়ে লেখা।
class KeyboardService : InputMethodService() {

    companion object {
        const val MODE_EN = 0
        const val MODE_PHONETIC = 1
        const val MODE_BN = 2

        const val P_KEYS = 0
        const val P_SYMBOLS = 1
        const val P_EMOJI = 2
        const val P_CLIP = 3
        const val P_MENU = 4

        const val SAMPLE_RATE = 16000
        const val MAX_CLIPS = 40
        const val MAX_RECENT = 32
    }

    private val main = Handler(Looper.getMainLooper())

    private var mode = MODE_EN
    private var panel = P_KEYS
    private var shift = 0              // 0 বন্ধ, 1 একবার, 2 লক
    private var lastShiftTap = 0L
    private var emojiTab = 1
    private val buffer = StringBuilder()   // বাংলিশ মোডে চলতি ইংরেজি শব্দ

    @Volatile private var recording = false

    private var root: LinearLayout? = null
    private var bar: LinearLayout? = null
    private var body: LinearLayout? = null
    private var micBtn: TextView? = null

    private var clipboard: ClipboardManager? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { readClipboard() }
    private var emojiGroups: List<Pair<String, List<String>>>? = null

    // ---------- রং ----------
    private var dark = false
    private val cBg get() = if (dark) Color.parseColor("#1E1F24") else Color.parseColor("#E3E6EA")
    private val cKey get() = if (dark) Color.parseColor("#3B3E46") else Color.WHITE
    private val cKeyPressed get() = if (dark) Color.parseColor("#5A5E68") else Color.parseColor("#C5CAD2")
    private val cSpecial get() = if (dark) Color.parseColor("#2C2F36") else Color.parseColor("#C4C9D1")
    private val cText get() = if (dark) Color.WHITE else Color.parseColor("#1A1A1A")
    private val cSub get() = if (dark) Color.parseColor("#AAB0BA") else Color.parseColor("#5F6368")
    private val cAccent = Color.parseColor("#4F7CFF")

    // ================= জীবনচক্র =================

    override fun onCreate() {
        super.onCreate()
        mode = Prefs.getInt(this, "mode", MODE_EN)
        clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard?.addPrimaryClipChangedListener(clipListener)
    }

    override fun onDestroy() {
        clipboard?.removePrimaryClipChangedListener(clipListener)
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.VERTICAL
        r.setOnApplyWindowInsetsListener { v, insets ->
            val nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            v.setPadding(dp(3), dp(2), dp(3), dp(4) + nav)
            insets
        }
        root = r

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46))

        val b = LinearLayout(this)
        b.orientation = LinearLayout.HORIZONTAL
        b.gravity = Gravity.CENTER_VERTICAL
        b.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        bar = b
        top.addView(b)

        val mic = TextView(this)
        mic.gravity = Gravity.CENTER
        mic.textSize = 20f
        mic.layoutParams = LinearLayout.LayoutParams(dp(54), dp(40)).apply { setMargins(dp(4), 0, dp(2), 0) }
        mic.setOnClickListener { haptic(it); toggleRecording() }
        micBtn = mic
        top.addView(mic)
        r.addView(top)

        val bd = LinearLayout(this)
        bd.orientation = LinearLayout.VERTICAL
        body = bd
        r.addView(bd)

        render()
        return r
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        buffer.clear()
        if (!restarting) {
            panel = P_KEYS
            shift = 0
        }
        render()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        buffer.clear()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // ব্যবহারকারী কার্সর সরালে চলতি বাংলিশ শব্দ বাতিল
        if (buffer.isNotEmpty() && candidatesStart == -1) {
            buffer.clear()
            renderBar()
        }
    }

    // ================= আঁকা =================

    private fun render() {
        val pref = Prefs.getInt(this, "theme", -1)
        dark = if (pref == -1) {
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        } else pref == 1
        root?.setBackgroundColor(cBg)
        renderBar()
        renderMic()
        val bd = body ?: return
        bd.removeAllViews()
        when (panel) {
            P_KEYS -> if (mode == MODE_BN) buildBanglaLetters(bd) else buildQwerty(bd)
            P_SYMBOLS -> buildSymbols(bd)
            P_EMOJI -> buildEmoji(bd)
            P_CLIP -> buildClipboard(bd)
            P_MENU -> buildMenu(bd)
        }
    }

    private fun renderMic() {
        val m = micBtn ?: return
        m.text = if (recording) "⏹" else "🎤"
        m.setTextColor(cText)
        m.background = round(if (recording) Color.parseColor("#E53935") else cSpecial, dp(20).toFloat())
    }

    // উপরের সারি: বাংলিশ লেখার সময় শব্দের সাজেশন, নইলে টুল আইকন
    private fun renderBar(status: String? = null) {
        val b = bar ?: return
        b.removeAllViews()

        if (status != null) {
            val t = TextView(this)
            t.text = status
            t.textSize = 14f
            t.setTextColor(cText)
            t.setPadding(dp(10), 0, dp(4), 0)
            t.maxLines = 2
            t.ellipsize = TextUtils.TruncateAt.END
            b.addView(t)
            return
        }

        if (buffer.isNotEmpty()) {
            val cands = Phonetic.candidates(buffer.toString()).toMutableList()
            cands.add(buffer.toString())
            val scroll = HorizontalScrollView(this)
            scroll.isHorizontalScrollBarEnabled = false
            scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            cands.distinct().forEachIndexed { i, c ->
                val t = TextView(this)
                t.text = c
                t.textSize = 17f
                t.setTextColor(if (i == 0) cAccent else cText)
                if (i == 0) t.setTypeface(t.typeface, Typeface.BOLD)
                t.setPadding(dp(14), dp(6), dp(14), dp(6))
                t.setOnClickListener { haptic(it); commitWord(c); commitRaw(" ") }
                row.addView(t)
            }
            scroll.addView(row)
            b.addView(scroll)
            return
        }

        val icons = listOf<Pair<String, () -> Unit>>(
            "⊞" to { panel = if (panel == P_MENU) P_KEYS else P_MENU; render() },
            "📋" to { panel = if (panel == P_CLIP) P_KEYS else P_CLIP; readClipboard(); render() },
            "😀" to { panel = if (panel == P_EMOJI) P_KEYS else P_EMOJI; render() },
            "⚙" to { openSettings() }
        )
        for ((label, action) in icons) {
            val t = TextView(this)
            t.text = label
            t.textSize = 20f
            t.gravity = Gravity.CENTER
            t.setTextColor(cSub)
            t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            t.setOnClickListener { haptic(it); action() }
            b.addView(t)
        }
    }

    private fun showStatus(msg: String, autoClearMs: Long = 4000) {
        renderBar(msg)
        if (autoClearMs > 0) main.postDelayed({ if (!recording) renderBar() }, autoClearMs)
    }

    // ---------- অক্ষরের কীবোর্ড (English ও বাংলিশ) ----------
    private fun buildQwerty(bd: LinearLayout) {
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val nums = "1234567890"
        val h = dp(52)

        // প্রথম সারি: চেপে ধরলে সংখ্যা
        val r1 = row(bd)
        rows[0].forEachIndexed { i, ch ->
            val label = if (shift > 0) ch.uppercase() else ch.toString()
            val digit = if (mode == MODE_EN) nums[i].toString() else Phonetic.bnDigit(nums[i])
            r1.addView(key(label, 1f, h, hint = digit, onLong = { typeText(digit) }) { typeLetter(label) })
        }

        val r2 = row(bd)
        r2.setPadding(dp(16), 0, dp(16), 0)
        for (ch in rows[1]) {
            val label = if (shift > 0) ch.uppercase() else ch.toString()
            r2.addView(key(label, 1f, h) { typeLetter(label) })
        }

        val r3 = row(bd)
        val shiftLabel = when (shift) { 2 -> "⇪"; 1 -> "⬆"; else -> "⇧" }
        r3.addView(key(shiftLabel, 1.5f, h, special = true, active = shift > 0) { onShift() })
        for (ch in rows[2]) {
            val label = if (shift > 0) ch.uppercase() else ch.toString()
            r3.addView(key(label, 1f, h) { typeLetter(label) })
        }
        r3.addView(backspaceKey(1.5f, h))

        bottomRow(bd, h)
    }

    // ---------- বাংলা অক্ষর (ক খ গ) ----------
    private fun buildBanglaLetters(bd: LinearLayout) {
        val rows = listOf(
            "ক খ গ ঘ ঙ চ ছ জ ঝ ঞ",
            "ট ঠ ড ঢ ণ ত থ দ ধ ন",
            "প ফ ব ভ ম য র ল শ ষ স হ",
            "অ আ ই ঈ উ ঊ ঋ এ ঐ ও ঔ",
            "া ি ী ু ূ ৃ ে ৈ ো ৌ"
        )
        val h = dp(44)
        for (r in rows) {
            val line = row(bd)
            for (c in r.split(" ")) line.addView(key(c, 1f, h) { typeText(c) })
        }
        val last = row(bd)
        for (c in listOf("্", "ং", "ঃ", "ঁ", "ৎ", "ড়", "ঢ়", "য়")) last.addView(key(c, 1f, h) { typeText(c) })
        last.addView(backspaceKey(1.6f, h))
        bottomRow(bd, h)
    }

    // ---------- সংখ্যা ও চিহ্ন ----------
    private fun buildSymbols(bd: LinearLayout) {
        val h = dp(52)
        val digits = if (mode == MODE_EN) "1234567890".map { it.toString() } else "১২৩৪৫৬৭৮৯০".map { it.toString() }
        val r1 = row(bd)
        for (d in digits) r1.addView(key(d, 1f, h) { typeText(d) })

        val cur = if (mode == MODE_EN) "$" else "৳"
        val r2 = row(bd)
        for (s in listOf("@", "#", cur, "_", "&", "-", "+", "(", ")", "/")) r2.addView(key(s, 1f, h) { typeText(s) })

        val r3 = row(bd)
        for (s in listOf("%", "*", "\"", "'", ":", ";", "!", "?", "=")) r3.addView(key(s, 1f, h) { typeText(s) })
        r3.addView(backspaceKey(1.4f, h))

        val r4 = row(bd)
        r4.addView(key("ABC", 1.6f, h, special = true) { panel = P_KEYS; render() })
        r4.addView(key(",", 1f, h) { typeText(",") })
        r4.addView(spaceKey(4.2f, h))
        r4.addView(key(".", 1f, h) { typeText(".") })
        r4.addView(enterKey(1.6f, h))
    }

    private fun bottomRow(bd: LinearLayout, h: Int) {
        val r = row(bd)
        r.addView(key(if (mode == MODE_EN) "?123" else "?১২৩", 1.5f, h, special = true) {
            commitWord(null); panel = P_SYMBOLS; render()
        })
        r.addView(key("😊", 1f, h, special = true) { commitWord(null); panel = P_EMOJI; render() })
        r.addView(key("🌐", 1f, h, special = true, onLong = { showImePicker() }) { cycleMode() })
        r.addView(spaceKey(4.2f, h))
        val dot = if (mode == MODE_EN) "." else "।"
        r.addView(key(dot, 1f, h, special = true, onLong = { typeText(if (dot == ".") "।" else ".") }) { typeText(dot) })
        r.addView(enterKey(1.5f, h))
    }

    // ---------- ইমোজি ----------
    private fun loadEmoji(): List<Pair<String, List<String>>> {
        emojiGroups?.let { return it }
        val list = ArrayList<Pair<String, List<String>>>()
        try {
            val txt = assets.open("emoji.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(txt)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val es = o.getJSONArray("e")
                list.add(o.getString("icon") to List(es.length()) { es.getString(it) })
            }
        } catch (_: Exception) {
        }
        emojiGroups = list
        return list
    }

    private fun recentEmoji(): List<String> =
        Prefs.getString(this, "recent_emoji", "").split("\n").filter { it.isNotEmpty() }

    private fun addRecent(e: String) {
        val l = recentEmoji().toMutableList()
        l.remove(e)
        l.add(0, e)
        Prefs.putString(this, "recent_emoji", l.take(MAX_RECENT).joinToString("\n"))
    }

    private fun buildEmoji(bd: LinearLayout) {
        val groups = loadEmoji()
        if (emojiTab == 0 && recentEmoji().isEmpty()) emojiTab = 1

        // ক্যাটাগরির ট্যাব
        val tabsScroll = HorizontalScrollView(this)
        tabsScroll.isHorizontalScrollBarEnabled = false
        val tabs = LinearLayout(this)
        tabs.orientation = LinearLayout.HORIZONTAL
        val tabIcons = listOf("🕘") + groups.map { it.first }
        tabIcons.forEachIndexed { i, ic ->
            val t = TextView(this)
            t.text = ic
            t.textSize = 20f
            t.gravity = Gravity.CENTER
            t.layoutParams = LinearLayout.LayoutParams(dp(46), dp(40)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
            if (i == emojiTab) t.background = round(cSpecial, dp(20).toFloat())
            t.setOnClickListener { haptic(it); emojiTab = i; render() }
            tabs.addView(t)
        }
        tabsScroll.addView(tabs)
        bd.addView(tabsScroll)

        val items = if (emojiTab == 0) recentEmoji() else groups.getOrNull(emojiTab - 1)?.second ?: emptyList()
        val scroll = ScrollView(this)
        scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(196))
        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.VERTICAL
        for (chunk in items.chunked(8)) {
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            for (e in chunk) {
                val t = TextView(this)
                t.text = e
                t.textSize = 27f
                t.gravity = Gravity.CENTER
                t.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                t.setOnClickListener { haptic(it); commitRaw(e); addRecent(e) }
                line.addView(t)
            }
            repeat(8 - chunk.size) { line.addView(View(this), LinearLayout.LayoutParams(0, dp(48), 1f)) }
            grid.addView(line)
        }
        scroll.addView(grid)
        bd.addView(scroll)

        val h = dp(46)
        val r = row(bd)
        r.addView(key("ABC", 1.6f, h, special = true) { panel = P_KEYS; render() })
        r.addView(spaceKey(5f, h))
        r.addView(backspaceKey(1.6f, h))
    }

    // ---------- ক্লিপবোর্ড ----------
    private fun clips(): MutableList<String> {
        val out = ArrayList<String>()
        try {
            val a = JSONArray(Prefs.getString(this, "clips", "[]"))
            for (i in 0 until a.length()) out.add(a.getString(i))
        } catch (_: Exception) {
        }
        return out
    }

    private fun saveClips(l: List<String>) {
        val a = JSONArray()
        l.take(MAX_CLIPS).forEach { a.put(it) }
        Prefs.putString(this, "clips", a.toString())
    }

    private fun readClipboard() {
        try {
            val clip = clipboard?.primaryClip ?: return
            if (clip.itemCount == 0) return
            val text = clip.getItemAt(0).coerceToText(this)?.toString()?.trim() ?: return
            if (text.isEmpty()) return
            val l = clips()
            l.remove(text)
            l.add(0, text)
            saveClips(l)
            if (panel == P_CLIP) main.post { render() }
        } catch (_: Exception) {
        }
    }

    private fun buildClipboard(bd: LinearLayout) {
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.text = "ক্লিপবোর্ড  (চেপে ধরলে মুছবে)"
        title.textSize = 14f
        title.setTextColor(cSub)
        title.setPadding(dp(8), 0, 0, 0)
        title.layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
        title.gravity = Gravity.CENTER_VERTICAL
        head.addView(title)
        val clear = TextView(this)
        clear.text = "সব মুছুন"
        clear.textSize = 14f
        clear.setTextColor(cAccent)
        clear.setPadding(dp(12), dp(8), dp(12), dp(8))
        clear.setOnClickListener { saveClips(emptyList()); render() }
        head.addView(clear)
        bd.addView(head)

        val scroll = ScrollView(this)
        scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(200))
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val items = clips()
        if (items.isEmpty()) {
            val e = TextView(this)
            e.text = "কিছু কপি করলে এখানে জমা থাকবে"
            e.setTextColor(cSub)
            e.gravity = Gravity.CENTER
            e.setPadding(0, dp(40), 0, 0)
            list.addView(e)
        }
        for (chunk in items.chunked(2)) {
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            for (c in chunk) {
                val t = TextView(this)
                t.text = c
                t.textSize = 14f
                t.setTextColor(cText)
                t.maxLines = 4
                t.ellipsize = TextUtils.TruncateAt.END
                t.setPadding(dp(10), dp(8), dp(10), dp(8))
                t.background = round(cKey, dp(10).toFloat())
                t.layoutParams = LinearLayout.LayoutParams(0, dp(84), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                t.setOnClickListener { haptic(it); commitRaw(c) }
                t.setOnLongClickListener {
                    val l = clips(); l.remove(c); saveClips(l); render(); true
                }
                line.addView(t)
            }
            if (chunk.size == 1) line.addView(View(this), LinearLayout.LayoutParams(0, dp(84), 1f))
            list.addView(line)
        }
        scroll.addView(list)
        bd.addView(scroll)

        val h = dp(46)
        val r = row(bd)
        r.addView(key("ABC", 1.6f, h, special = true) { panel = P_KEYS; render() })
        r.addView(spaceKey(5f, h))
        r.addView(backspaceKey(1.6f, h))
    }

    // ---------- মেনু ----------
    private fun buildMenu(bd: LinearLayout) {
        val h = dp(56)
        val themeName = when (Prefs.getInt(this, "theme", -1)) { 0 -> "হালকা"; 1 -> "গাঢ়"; else -> "ফোনের মতো" }
        val items = listOf<Pair<String, () -> Unit>>(
            "🎨 থিম: $themeName" to {
                val next = when (Prefs.getInt(this, "theme", -1)) { -1 -> 0; 0 -> 1; else -> -1 }
                Prefs.putInt(this, "theme", next); render()
            },
            "📋 ক্লিপবোর্ড" to { panel = P_CLIP; readClipboard(); render() },
            "😀 ইমোজি" to { panel = P_EMOJI; render() },
            "⚙ সেটিংস / API key" to { openSettings() },
            "🔤 English" to { setMode(MODE_EN) },
            "অ বাংলিশ (ami → আমি)" to { setMode(MODE_PHONETIC) },
            "ক বাংলা অক্ষর" to { setMode(MODE_BN) },
            "⌨ অন্য কীবোর্ড" to { showImePicker() }
        )
        for (chunk in items.chunked(2)) {
            val r = row(bd)
            for ((label, action) in chunk) {
                val k = key(label, 1f, h) { action() }
                k.textSize = 15f
                r.addView(k)
            }
        }
        val r = row(bd)
        r.addView(key("ABC", 1f, dp(46), special = true) { panel = P_KEYS; render() })
    }

    // ================= কী বানানো =================

    private fun row(parent: LinearLayout): LinearLayout {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.HORIZONTAL
        parent.addView(l, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return l
    }

    private fun round(color: Int, r: Float): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = r
        return g
    }

    private fun keyBg(special: Boolean, active: Boolean): StateListDrawable {
        val s = StateListDrawable()
        val r = dp(7).toFloat()
        s.addState(intArrayOf(android.R.attr.state_pressed), round(cKeyPressed, r))
        s.addState(intArrayOf(), round(if (active) cAccent else if (special) cSpecial else cKey, r))
        return s
    }

    private fun key(
        label: String, weight: Float, h: Int,
        special: Boolean = false, active: Boolean = false,
        hint: String? = null, onLong: (() -> Unit)? = null,
        onClick: () -> Unit
    ): TextView {
        val t = TextView(this)
        t.text = label
        t.gravity = Gravity.CENTER
        t.textSize = if (label.length > 3) 14f else 21f
        t.setTextColor(if (active) Color.WHITE else cText)
        t.background = keyBg(special, active)
        t.layoutParams = LinearLayout.LayoutParams(0, h, weight).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) }
        t.isClickable = true
        if (hint != null) {
            // পাশে ছোট সংখ্যা (চেপে ধরলে সেটা লেখা হবে)
            val sp = android.text.SpannableString(label + hint)
            sp.setSpan(android.text.style.RelativeSizeSpan(0.5f), label.length, sp.length, 0)
            sp.setSpan(android.text.style.SuperscriptSpan(), label.length, sp.length, 0)
            sp.setSpan(android.text.style.ForegroundColorSpan(cSub), label.length, sp.length, 0)
            t.text = sp
        }
        t.setOnClickListener { haptic(it); onClick() }
        if (onLong != null) t.setOnLongClickListener { haptic(it); onLong(); true }
        return t
    }

    private fun spaceKey(weight: Float, h: Int): TextView {
        val name = when (mode) { MODE_PHONETIC -> "বাংলিশ"; MODE_BN -> "বাংলা"; else -> "English" }
        val t = key(name, weight, h) { onSpace() }
        t.textSize = 14f
        t.setTextColor(cSub)
        return t
    }

    private fun enterKey(weight: Float, h: Int): TextView =
        key("↵", weight, h, special = true) { onEnter() }

    // চেপে ধরলে একটানা মুছবে
    private fun backspaceKey(weight: Float, h: Int): TextView {
        val t = key("⌫", weight, h, special = true) {}
        t.setOnClickListener(null)
        val repeater = object : Runnable {
            override fun run() {
                onBackspace()
                main.postDelayed(this, 55)
            }
        }
        t.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    haptic(v)
                    onBackspace()
                    main.postDelayed(repeater, 420)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    main.removeCallbacks(repeater)
                }
            }
            true
        }
        return t
    }

    // ================= লেখা =================

    private fun typeLetter(label: String) {
        if (mode == MODE_PHONETIC) {
            buffer.append(label)
            updateComposing()
        } else {
            commitRaw(label)
        }
        if (shift == 1) {
            shift = 0
            render()
        }
    }

    private fun typeText(s: String) {
        commitWord(null)
        commitRaw(s)
    }

    private fun commitRaw(s: String) {
        currentInputConnection?.commitText(s, 1)
    }

    private fun updateComposing() {
        val best = Phonetic.candidates(buffer.toString()).first()
        currentInputConnection?.setComposingText(best, 1)
        renderBar()
    }

    // চলতি বাংলিশ শব্দ বসিয়ে দেয় (text null হলে সেরা সাজেশন)
    private fun commitWord(text: String?) {
        if (buffer.isEmpty()) return
        val t = text ?: Phonetic.candidates(buffer.toString()).first()
        buffer.clear()
        currentInputConnection?.commitText(t, 1)
        renderBar()
    }

    private fun onSpace() {
        commitWord(null)
        commitRaw(" ")
    }

    private fun onBackspace() {
        if (buffer.isNotEmpty()) {
            buffer.deleteCharAt(buffer.length - 1)
            if (buffer.isEmpty()) {
                currentInputConnection?.commitText("", 1)
                renderBar()
            } else updateComposing()
            return
        }
        val ic = currentInputConnection ?: return
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
    }

    private fun onEnter() {
        commitWord(null)
        val ic = currentInputConnection ?: return
        val ei = currentInputEditorInfo
        val action = (ei?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val multi = ((ei?.inputType ?: 0) and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val noEnter = ((ei?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!multi && !noEnter && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun onShift() {
        val now = System.currentTimeMillis()
        shift = when {
            shift == 0 && now - lastShiftTap < 350 -> 2
            shift == 0 -> 1
            shift == 1 && now - lastShiftTap < 350 -> 2
            else -> 0
        }
        lastShiftTap = now
        render()
    }

    private fun cycleMode() {
        setMode((mode + 1) % 3)
    }

    private fun setMode(m: Int) {
        commitWord(null)
        mode = m
        Prefs.putInt(this, "mode", m)
        panel = P_KEYS
        shift = 0
        render()
    }

    private fun showImePicker() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    private fun openSettings() {
        val i = Intent(this, SetupActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
    }

    private fun haptic(v: View) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ================= ভয়েস =================

    private fun toggleRecording() {
        if (recording) {
            recording = false
            return
        }
        if (Prefs.key(this).isEmpty()) {
            showStatus("ভয়েসের জন্য key লাগবে। ⚙ চেপে key বসাও", 6000)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showStatus("মাইক পারমিশন নেই। ⚙ চেপে পারমিশন দাও", 6000)
            return
        }
        commitWord(null)

        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2
            )
        } catch (e: Exception) {
            showStatus("মাইক চালু করা যায়নি")
            return
        }

        recording = true
        renderMic()
        renderBar("🔴 শুনছি... বলা শেষ হলে ⏹ চাপো")
        val langMode = mode

        thread {
            val pcm = ByteArrayOutputStream()
            val chunk = ByteArray(minBuf)
            val maxBytes = SAMPLE_RATE * 2 * 120   // সর্বোচ্চ ২ মিনিট
            try {
                rec.startRecording()
                while (recording && pcm.size() < maxBytes) {
                    val n = rec.read(chunk, 0, chunk.size)
                    if (n > 0) pcm.write(chunk, 0, n)
                }
            } catch (_: Exception) {
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
            }
            recording = false
            main.post { renderMic(); renderBar("⏳ লেখা তৈরি হচ্ছে...") }

            val result = try {
                transcribe(pcm.toByteArray(), langMode)
            } catch (e: Exception) {
                "ERR:" + (e.message ?: "অজানা সমস্যা")
            }
            main.post {
                when {
                    result.startsWith("ERR:") -> showStatus("❌ " + result.removePrefix("ERR:"), 8000)
                    result.isBlank() -> showStatus("কিছু শোনা যায়নি")
                    else -> {
                        commitRaw(result.trim() + " ")
                        renderBar()
                    }
                }
            }
        }
    }

    private fun wav(pcm: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        fun i32(v: Int) { out.write(v and 255); out.write((v shr 8) and 255); out.write((v shr 16) and 255); out.write((v shr 24) and 255) }
        fun i16(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
        out.write("RIFF".toByteArray()); i32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(SAMPLE_RATE); i32(SAMPLE_RATE * 2); i16(2); i16(16)
        out.write("data".toByteArray()); i32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    // Google Gemini (AI Studio-র ফ্রি key) দিয়ে কথা থেকে লেখা।
    private fun transcribe(pcm: ByteArray, langMode: Int): String {
        if (pcm.size < SAMPLE_RATE / 2) return ""   // ¼ সেকেন্ডের কম
        val key = Prefs.key(this)
        val prompt = if (langMode == MODE_EN) {
            "Transcribe this audio exactly, word for word. Write English speech in English letters and Bangla speech in Bengali script. " +
                "Add normal punctuation. Output ONLY the transcript, nothing else. If there is no speech, output nothing."
        } else {
            "এই অডিওর কথাগুলো হুবহু লিখে দাও, শব্দ বদলাবে না বা নিজে কিছু যোগ করবে না। " +
                "পুরো লেখা বাংলা অক্ষরে লিখবে; মাঝে ইংরেজি শব্দ বললে সেটাও বাংলা অক্ষরে লিখবে (যেমন: ফোন, মেসেজ)। " +
                "দাঁড়ি (।), কমা ও প্রশ্নবোধক চিহ্ন ঠিক জায়গায় দেবে। শুধু লেখাটা দেবে, অন্য কিছু না। কোনো কথা না থাকলে কিছুই লিখবে না।"
        }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray()
                .put(JSONObject().put("text", prompt))
                .put(JSONObject().put("inline_data", JSONObject()
                    .put("mime_type", "audio/wav")
                    .put("data", Base64.encodeToString(wav(pcm), Base64.NO_WRAP)))))))
            .put("generationConfig", JSONObject().put("temperature", 0))
            .toString()

        var lastErr = "মডেল পাওয়া যায়নি"
        for (model in listOf("gemini-flash-latest", "gemini-2.5-flash", "gemini-2.0-flash")) {
            val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("x-goog-api-key", key)
                conn.doOutput = true
                conn.connectTimeout = 15000
                conn.readTimeout = 60000
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val text = ((if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }) ?: ""
                if (code in 200..299) {
                    val cands = JSONObject(text).optJSONArray("candidates") ?: return ""
                    val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return ""
                    val sb = StringBuilder()
                    for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
                    return sb.toString().trim()
                }
                when {
                    code == 404 -> lastErr = "মডেল পাওয়া যায়নি ($model)"
                    code == 400 && text.contains("API key", true) -> throw IllegalStateException("API key ঠিক না। ⚙ থেকে নতুন key বসাও")
                    code == 401 || code == 403 -> throw IllegalStateException("API key কাজ করছে না ($code)। ⚙ থেকে AI Studio-র key বসাও")
                    code == 429 -> throw IllegalStateException("ফ্রি সীমা শেষ বা খুব দ্রুত চাপা হয়েছে, একটু পরে চেষ্টা করো")
                    else -> throw IllegalStateException("সার্ভার $code")
                }
            } catch (e: java.net.UnknownHostException) {
                throw IllegalStateException("ইন্টারনেট নেই")
            } catch (e: java.net.SocketTimeoutException) {
                throw IllegalStateException("সময় শেষ, ইন্টারনেট ধীর")
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException(lastErr)
    }
}
