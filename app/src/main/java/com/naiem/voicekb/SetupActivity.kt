package com.naiem.voicekb

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

// একবারের সেটআপ। key শুধু ফোনের ভেতরে সেভ থাকে।
class SetupActivity : Activity() {

    private lateinit var micState: TextView
    private lateinit var a11yState: TextView
    private lateinit var battState: TextView
    private lateinit var keyState: TextView
    private lateinit var provGemini: Button
    private lateinit var provGroq: Button
    private lateinit var keyBox: EditText
    private lateinit var bubbleState: TextView
    private lateinit var bubbleBtn: Button
    private lateinit var crashState: TextView
    private lateinit var offState: TextView
    private lateinit var offBtn: Button
    private lateinit var mAuto: Button
    private lateinit var mOn: Button
    private lateinit var mOff: Button
    @Volatile private var downloading = false
    private lateinit var enState: TextView
    private lateinit var enBtn: Button
    private lateinit var lBn: Button
    private lateinit var lEn: Button
    private lateinit var sNormal: Button
    private lateinit var sFast: Button
    private lateinit var cClean: Button
    private lateinit var cExact: Button
    private lateinit var tOff: Button
    private lateinit var tBn: Button
    private lateinit var tEn: Button
    private lateinit var mtState: TextView
    private lateinit var mtBtn: Button

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#F4F6FA"))
        root.setPadding(dp(18), dp(40), dp(18), dp(40))

        val title = TextView(this)
        title.text = "🎤 Voice Type"
        title.textSize = 26f
        title.setTextColor(Color.parseColor("#1A1A1A"))
        root.addView(title)
        root.addView(TextView(this).apply {
            text = "Built by Naiem · ভার্সন " + try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "?" }
            textSize = 14f
            setTextColor(Color.parseColor("#4F7CFF"))
        })
        root.addView(note("যেকোনো অ্যাপে লেখার ঘরে ট্যাপ করুন → ভাসমান 🎤 একবার চাপুন (লাল হবে) → কথা বলুন → আবার চাপুন → লেখা নিজে বসে যাবে। নিচের ধাপগুলো একবারই করতে হবে।"))

        // ভাসমান বাটন সুইচ
        val c0 = card(root, "ভাসমান 🎤 বাটন")
        bubbleState = state(c0)
        bubbleBtn = btn("ভাসমান বাটন চালু করো") { toggleBubble() }
        c0.addView(bubbleBtn)
        c0.addView(btn("অ্যাপের অনুমতি খুলো (Display pop-up / Floating window)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        c0.addView(note("বাটন না এলেও ব্যবহার করা যাবে: ① নোটিফিকেশন বার নামিয়ে Voice Type-এর \"🎤 বলো / ⏹ থামাও\" চাপো, অথবা ② Quick Settings-এর পেন্সিল/এডিট থেকে \"Voice Type\" টাইল যোগ করে সেটা চাপো। আবার চাপলে লেখা বসে যাবে।"))
        c0.addView(note("প্রথমবার \"অন্য অ্যাপের উপরে দেখানো\" (Display over other apps) অনুমতি চাইবে — Voice Type চালু করে ফিরে এসো। vivo/iQOO-তে \"Display pop-up windows\" অনুমতিও চালু রাখো (অ্যাপের সেটিংস → Permissions)।"))

        // ধাপ ১
        val c1 = card(root, "ধাপ ১: মাইক পারমিশন")
        micState = state(c1)
        c1.addView(btn("মাইক পারমিশন দাও") { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) })

        // ধাপ ২
        val c2 = card(root, "ধাপ ২: লেখা নিজে বসানো (Accessibility)")
        a11yState = state(c2)
        c2.addView(note("এটা চালু থাকলে লেখা নিজে থেকেই ঘরে বসে। বন্ধ থাকলেও বাটন কাজ করবে — তখন লেখা কপি হবে, তুমি Paste করবে।"))
        c2.addView(note("ক) প্রথমে \"Restricted settings অনুমতি\" চাপো → উপরের ডান কোণের ⋮ মেনু → \"Allow restricted settings\"। (অপশন না থাকলে এটা বাদ দাও)"))
        c2.addView(btn("Restricted settings অনুমতি") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        c2.addView(note("খ) এরপর Accessibility খুলে \"Voice Type\" খুঁজে চালু করো।"))
        c2.addView(btn("Accessibility খুলো") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })

        // ধাপ ৩
        val c3 = card(root, "ধাপ ৩: কোন সার্ভিস দিয়ে লেখা হবে")
        c3.addView(note("দুটোই ফ্রি। Gemini বাংলা খুব ভালো বোঝে। Groq Whisper (Whisper Flow-এর মডেল) খুব দ্রুত। দুটো দিয়ে পরীক্ষা করে যেটা ভালো লাগে রাখো।"))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        provGemini = btn("Gemini") { setProvider("gemini") }
        provGroq = btn("Groq Whisper") { setProvider("groq") }
        row.addView(provGemini, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(provGroq, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        c3.addView(row)
        c3.addView(btn("key নেওয়ার সাইট খুলো") {
            val url = if (Prefs.provider(this) == "groq") "https://console.groq.com/keys" else "https://aistudio.google.com/apikey"
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        })
        c3.addView(note("সাইটে \"Create API key\" চাপো, key কপি করে নিচে পেস্ট করো।"))
        keyBox = EditText(this)
        keyBox.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        keyBox.setTextColor(Color.BLACK)
        c3.addView(keyBox)
        keyState = state(c3)
        c3.addView(btn("Key সেভ করে পরীক্ষা করো") { saveAndTest() })
        c3.addView(note("Gemini-র গতি: \"দ্রুত\" হালকা মডেল ব্যবহার করে — লেখা আগে আসে, তবে মাঝে মাঝে একটু কম নির্ভুল হতে পারে। দুটো পরীক্ষা করে দেখো।"))
        val srow = LinearLayout(this)
        srow.orientation = LinearLayout.HORIZONTAL
        sNormal = btn("নির্ভুল (সাধারণ)") { Prefs.putString(this, "speed", "normal"); refresh() }
        sFast = btn("দ্রুত") { Prefs.putString(this, "speed", "fast"); refresh() }
        srow.addView(sNormal, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        srow.addView(sFast, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        c3.addView(srow)
        c3.addView(note("লেখার ধরন: \"পরিষ্কার\" শুধু আ/উম আর ভুল করে দুইবার বলা শব্দ বাদ দেয় — তোমার আঞ্চলিক শব্দ ও কথার ধরন বদলায় না। \"হুবহু\" সব শব্দ যেমন বলা তেমন লেখে।"))
        val crow = LinearLayout(this)
        crow.orientation = LinearLayout.HORIZONTAL
        cClean = btn("পরিষ্কার") { Prefs.putString(this, "clean", "1"); refresh() }
        cExact = btn("হুবহু") { Prefs.putString(this, "clean", "0"); refresh() }
        crow.addView(cClean, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        crow.addView(cExact, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        c3.addView(crow)

        // অনুবাদ
        val ct = card(root, "অনুবাদ")
        ct.addView(note("চালু করলে যা বলবে তার অনুবাদটা বসবে। ভাসমান 🎤 বাটন চেপে ধরেও বদলানো যায়; চালু থাকলে বাটনের কোণে \"EN\" বা \"বাং\" দেখাবে।"))
        val trow = LinearLayout(this)
        trow.orientation = LinearLayout.HORIZONTAL
        tOff = btn("বন্ধ") { setTranslate("off") }
        tBn = btn("বাংলা→EN") { setTranslate("bn2en") }
        tEn = btn("EN→বাংলা") { setTranslate("en2bn") }
        for (b in listOf(tOff, tBn, tEn)) trow.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        ct.addView(trow)
        ct.addView(note("ইন্টারনেট ছাড়া অনুবাদ চাইলে একবার অনুবাদ মডেল নামাও (প্রায় ৩০ MB)। অফলাইন অনুবাদ সহজ বাক্যে ভালো, অনলাইনের মতো নিখুঁত না।"))
        mtState = state(ct)
        mtBtn = btn("অফলাইন অনুবাদ মডেল নামাও") { downloadMt() }
        ct.addView(mtBtn)

        // অফলাইন
        val c7 = card(root, "অফলাইন মোড (ইন্টারনেট ছাড়া)")
        c7.addView(note("একবার মডেল নামিয়ে রাখলে (প্রায় ৯৫ MB) ইন্টারনেট না থাকলেও কাজ করবে। এটা শুধু-বাংলা মডেল: ইংরেজি শব্দও বাংলা অক্ষরে আসবে, দাঁড়ি-কমা দেয় না, আর অনলাইনের চেয়ে কিছু ভুল বেশি হতে পারে।"))
        offState = state(c7)
        offBtn = btn("অফলাইন মডেল নামাও") { downloadModel() }
        c7.addView(offBtn)
        c7.addView(note("কখন কোনটা ব্যবহার হবে:"))
        val mrow = LinearLayout(this)
        mrow.orientation = LinearLayout.HORIZONTAL
        mAuto = btn("স্বয়ংক্রিয়") { setNet("auto") }
        mOn = btn("শুধু অনলাইন") { setNet("online") }
        mOff = btn("শুধু অফলাইন") { setNet("offline") }
        for (b in listOf(mAuto, mOn, mOff)) mrow.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        c7.addView(mrow)
        c7.addView(note("স্বয়ংক্রিয়: ইন্টারনেট থাকলে অনলাইন (বেশি নির্ভুল), না থাকলে নিজে থেকেই অফলাইন।"))
        c7.addView(btn("অফলাইন মডেল মুছে ফেলো") { OfflineStt.delete(this); refresh() })

        // অফলাইন ইংরেজি
        val c8 = card(root, "অফলাইনে ইংরেজি")
        c8.addView(note("অফলাইনে ইংরেজিতে লিখতে চাইলে এই মডেলটাও নামাও (প্রায় ১৬০ MB)। তারপর ভাসমান 🎤 বাটন চেপে ধরে রাখলে অফলাইন ভাষা বাংলা ↔ English বদলাবে।"))
        enState = state(c8)
        enBtn = btn("অফলাইন ইংরেজি মডেল নামাও") { downloadEn() }
        c8.addView(enBtn)
        val lrow = LinearLayout(this)
        lrow.orientation = LinearLayout.HORIZONTAL
        lBn = btn("অফলাইন: বাংলা") { Prefs.putString(this, "offlang", "bn"); refresh() }
        lEn = btn("অফলাইন: English") { Prefs.putString(this, "offlang", "en"); refresh() }
        lrow.addView(lBn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        lrow.addView(lEn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        c8.addView(lrow)
        c8.addView(btn("অফলাইন ইংরেজি মডেল মুছে ফেলো") { OfflineStt.deleteEn(this); refresh() })

        // নিজের শব্দ
        val c9 = card(root, "নিজের শব্দ (অফলাইন বাংলায়)")
        c9.addView(note("অফলাইন বাংলা মোডে যে ইংরেজি শব্দ বাংলা অক্ষরে আসে, সেটা এখানে লিখে দাও — প্রতি লাইনে একটা, এভাবে:\nহোয়াটসঅ্যাপ=WhatsApp\nবিম=beam\n(মেসেজ, ফোন, ভিডিও, অনলাইন… এরকম প্রায় ১৫০টা শব্দ আগে থেকেই আছে)"))
        val words = EditText(this)
        words.setTextColor(Color.BLACK)
        words.minLines = 4
        words.setText(EnglishWords.userText(this))
        c9.addView(words)
        c9.addView(btn("শব্দগুলো সেভ করো") {
            Prefs.putString(this, "my_words", words.text.toString().trim())
            android.widget.Toast.makeText(this, "✅ সেভ হয়েছে", android.widget.Toast.LENGTH_SHORT).show()
        })

        // ধাপ ৪
        val c4 = card(root, "ধাপ ৪: যাতে কখনো বন্ধ না হয়")
        battState = state(c4)
        c4.addView(btn("ব্যাটারি সীমা তুলে দাও") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        })
        c4.addView(btn("নোটিফিকেশন অনুমতি দাও (সবসময় চালু রাখতে)") {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        })
        c4.addView(note("iQOO/vivo ফোনে অবশ্যই করো:\n১) Settings → Battery → Background power consumption management → Voice Type → \"Allow\"\n২) Settings → Apps → App manager → Voice Type → Autostart চালু\n৩) Recent apps-এ Voice Type কার্ড নিচে টেনে 🔒 লক করো\n৪) Wispr Flow আর দরকার না হলে Accessibility থেকে বন্ধ রাখো"))
        c4.addView(btn("অ্যাপের সেটিংস খুলো") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        // ক্র্যাশ লগ
        val c6 = card(root, "সমস্যার রিপোর্ট")
        crashState = state(c6)
        c6.addView(btn("রিপোর্ট মুছে ফেলো") { Prefs.putString(this, "crash", ""); refresh() })

        // পরীক্ষা
        val c5 = card(root, "এখানে পরীক্ষা করো")
        val test = EditText(this)
        test.hint = "এখানে ট্যাপ করে 🎤 বাটন চাপো"
        test.setTextColor(Color.BLACK)
        test.minLines = 3
        c5.addView(test)

        root.addView(TextView(this).apply {
            text = "🎤 Voice Type · Built by Naiem"
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            setTextColor(Color.parseColor("#9AA0A6"))
            setPadding(0, dp(24), 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        if (Prefs.getString(this, "bubble_on", "1") == "1" && Settings.canDrawOverlays(this)) BubbleService.start(this)
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun refresh() {
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        micState.text = if (mic) "✅ দেওয়া আছে" else "⚠️ এখনো দেওয়া হয়নি"
        a11yState.text = when {
            VoiceService.instance != null -> "✅ চালু আছে — লেখা নিজে ঘরে বসবে"
            a11yOn() -> "⚠️ চালু দেখাচ্ছে কিন্তু ফোন এটা থামিয়ে রেখেছে — Accessibility থেকে একবার বন্ধ করে আবার চালু করো"
            else -> "⚠️ বন্ধ — লেখা কপি হবে, নিজে Paste করতে হবে"
        }
        val on = Prefs.getString(this, "bubble_on", "1") == "1"
        val canDraw = Settings.canDrawOverlays(this)
        bubbleState.text = when {
            !canDraw -> "⚠️ \"অন্য অ্যাপের উপরে দেখানো\" অনুমতি নেই — নিচের বাটন চাপো"
            on && BubbleService.instance != null -> "✅ চালু — স্ক্রিনে 🎤 বাটন আছে"
            on -> "⏳ চালু হচ্ছে…"
            else -> "⏸ বন্ধ করা আছে"
        }
        val berr = Prefs.getString(this, "bubble_err", "")
        if (berr.isNotEmpty()) bubbleState.text = bubbleState.text.toString() + "\n❌ বাটন বসানো যায়নি: " + berr
                bubbleBtn.text = if (on && canDraw) "ভাসমান বাটন বন্ধ করো" else "ভাসমান বাটন চালু করো"
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        battState.text = if (pm.isIgnoringBatteryOptimizations(packageName)) "✅ ব্যাটারি সীমা নেই" else "⚠️ ব্যাটারি সেভার বন্ধ করে দিতে পারে"
        val p = Prefs.provider(this)
        provGemini.alpha = if (p == "gemini") 1f else 0.45f
        provGroq.alpha = if (p == "groq") 1f else 0.45f
        val name = if (p == "groq") "Groq" else "Gemini"
        val hasKey = (if (p == "groq") Prefs.groqKey(this) else Prefs.geminiKey(this)).isNotEmpty()
        keyBox.hint = "$name key এখানে পেস্ট করো"
        keyState.text = if (hasKey) "✅ $name key সেভ আছে" else "⚠️ $name key নেই"
        if (!downloading) {
            offState.text = if (OfflineStt.ready(this)) "✅ মডেল নামানো আছে (${OfflineStt.sizeMb(this)} MB)" else "⚠️ মডেল নামানো নেই"
            offBtn.visibility = if (OfflineStt.ready(this)) android.view.View.GONE else android.view.View.VISIBLE
        }
        if (!downloading) {
            enState.text = if (OfflineStt.enReady(this)) "✅ ইংরেজি মডেল নামানো আছে (${OfflineStt.enSizeMb(this)} MB)" else "⚠️ ইংরেজি মডেল নামানো নেই"
            enBtn.visibility = if (OfflineStt.enReady(this)) android.view.View.GONE else android.view.View.VISIBLE
        }
        val ol = Prefs.getString(this, "offlang", "bn")
        lBn.alpha = if (ol == "bn") 1f else 0.45f
        lEn.alpha = if (ol == "en") 1f else 0.45f
        val tm = Translate.mode(this)
        tOff.alpha = if (tm == "off") 1f else 0.45f
        tBn.alpha = if (tm == "bn2en") 1f else 0.45f
        tEn.alpha = if (tm == "en2bn") 1f else 0.45f
        if (!downloading) {
            mtState.text = if (Translate.offlineReady(this)) "✅ অফলাইন অনুবাদ মডেল নামানো আছে" else "⚠️ অফলাইন অনুবাদ মডেল নামানো নেই (অনলাইনে অনুবাদ চলবে)"
            mtBtn.visibility = if (Translate.offlineReady(this)) android.view.View.GONE else android.view.View.VISIBLE
        }
        val cl = Prefs.getString(this, "clean", "1")
        cClean.alpha = if (cl == "1") 1f else 0.45f
        cExact.alpha = if (cl == "0") 1f else 0.45f
        val sp = Prefs.getString(this, "speed", "normal")
        sNormal.alpha = if (sp == "normal") 1f else 0.45f
        sFast.alpha = if (sp == "fast") 1f else 0.45f
        val net = Prefs.getString(this, "net", "auto")
        mAuto.alpha = if (net == "auto") 1f else 0.45f
        mOn.alpha = if (net == "online") 1f else 0.45f
        mOff.alpha = if (net == "offline") 1f else 0.45f
        val crash = Prefs.getString(this, "crash", "")
        crashState.text = if (crash.isEmpty()) "✅ কোনো ক্র্যাশ হয়নি" else "⚠️ অ্যাপ ক্র্যাশ করেছিল — এই লেখার স্ক্রিনশট পাঠাও:\n$crash"
        val last = Prefs.getString(this, "last", "")
        if (last.isNotEmpty()) keyState.text = keyState.text.toString() + "\nশেষ ভয়েস: " + last
        val la = Prefs.getString(this, "last_audio", "")
        if (la.isNotEmpty()) keyState.text = keyState.text.toString() + "\n($la)"
    }

    private fun a11yOn(): Boolean {
        if (VoiceService.instance != null) return true
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, VoiceService::class.java).flattenToString()
        return enabled.split(':').any { it.equals(me, true) }
    }

    private fun toggleBubble() {
        if (!Settings.canDrawOverlays(this)) {
            Prefs.putString(this, "bubble_on", "1")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val on = Prefs.getString(this, "bubble_on", "1") == "1" && BubbleService.instance != null
        if (on) {
            Prefs.putString(this, "bubble_on", "0")
            BubbleService.stop(this)
        } else {
            Prefs.putString(this, "bubble_on", "1")
            BubbleService.start(this)
        }
        window.decorView.postDelayed({ refresh() }, 400)
    }

    private fun setTranslate(m: String) {
        Prefs.putString(this, "translate", m)
        BubbleService.instance?.updateBadge()
        refresh()
    }

    private fun downloadMt() {
        if (downloading) return
        downloading = true
        mtBtn.isEnabled = false
        mtState.text = "⏳ অনুবাদ মডেল নামানো হচ্ছে… (স্ক্রিন খোলা রাখো)"
        val app = applicationContext
        thread {
            val msg = try { Translate.downloadOffline(app); "✅ নামানো শেষ। এখন ইন্টারনেট ছাড়াও অনুবাদ হবে।" }
                catch (e: Exception) { "❌ " + (e.message ?: "নামানো যায়নি") }
            runOnUiThread {
                downloading = false
                mtBtn.isEnabled = true
                refresh()
                mtState.text = msg
            }
        }
    }

    private fun setNet(n: String) {
        Prefs.putString(this, "net", n)
        refresh()
    }

    private fun downloadModel() {
        if (downloading) return
        downloading = true
        offBtn.isEnabled = false
        offState.text = "⏳ নামানো হচ্ছে… 0%"
        val app = applicationContext
        thread {
            val msg = try {
                OfflineStt.download(app) { p -> runOnUiThread { offState.text = "⏳ নামানো হচ্ছে… $p% (স্ক্রিন খোলা রাখো)" } }
                "✅ নামানো শেষ। এখন ইন্টারনেট ছাড়াও কাজ করবে।"
            } catch (e: Exception) {
                "❌ " + (e.message ?: "নামানো যায়নি") + " — আবার চাপো"
            }
            runOnUiThread {
                downloading = false
                offBtn.isEnabled = true
                refresh()
                offState.text = msg
            }
        }
    }

    private fun downloadEn() {
        if (downloading) return
        downloading = true
        enBtn.isEnabled = false
        enState.text = "⏳ নামানো হচ্ছে… 0%"
        val app = applicationContext
        thread {
            val msg = try {
                OfflineStt.downloadEn(app) { p -> runOnUiThread { enState.text = "⏳ নামানো হচ্ছে… $p% (স্ক্রিন খোলা রাখো)" } }
                "✅ নামানো শেষ। বাটন চেপে ধরে English বেছে নাও।"
            } catch (e: Exception) {
                "❌ " + (e.message ?: "নামানো যায়নি") + " — আবার চাপো"
            }
            runOnUiThread {
                downloading = false
                enBtn.isEnabled = true
                refresh()
                enState.text = msg
            }
        }
    }

    private fun setProvider(p: String) {
        Prefs.putString(this, "provider", p)
        refresh()
    }

    private fun saveAndTest() {
        val k = keyBox.text.toString().trim()
        if (k.isNotEmpty()) {
            if (Prefs.provider(this) == "groq") Prefs.putString(this, "groq_key", k) else Prefs.putString(this, "gemini_key", k)
            keyBox.setText("")
        }
        keyState.text = "⏳ পরীক্ষা হচ্ছে…"
        val app = applicationContext
        thread {
            val msg = try { Stt.test(app) } catch (e: Exception) { "❌ " + (e.message ?: "সমস্যা") }
            runOnUiThread { keyState.text = msg }
        }
    }

    // ---------- UI সাহায্যকারী ----------
    private fun card(parent: LinearLayout, heading: String): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(16), dp(14), dp(16), dp(14))
        val g = GradientDrawable(); g.setColor(Color.WHITE); g.cornerRadius = dp(16).toFloat()
        c.background = g
        val h = TextView(this)
        h.text = heading
        h.textSize = 17f
        h.setTextColor(Color.parseColor("#1A1A1A"))
        c.addView(h)
        parent.addView(c, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(14), 0, 0)
        })
        return c
    }

    private fun note(t: String) = TextView(this).apply {
        text = t
        textSize = 14f
        setTextColor(Color.parseColor("#5F6368"))
        setPadding(0, dp(6), 0, dp(6))
    }

    private fun state(parent: LinearLayout) = TextView(this).apply {
        textSize = 14f
        setTextColor(Color.parseColor("#1A1A1A"))
        setPadding(0, dp(4), 0, dp(4))
        parent.addView(this)
    }

    private fun btn(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
    }
}

object Prefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("voicekb", Context.MODE_PRIVATE)

    fun provider(ctx: Context): String = getString(ctx, "provider", "gemini")
    fun geminiKey(ctx: Context): String = getString(ctx, "gemini_key", "")
    fun groqKey(ctx: Context): String = getString(ctx, "groq_key", "")

    fun getString(ctx: Context, name: String, def: String): String = p(ctx).getString(name, def) ?: def
    fun putString(ctx: Context, name: String, v: String) = p(ctx).edit().putString(name, v).apply()
    fun getInt(ctx: Context, name: String, def: Int): Int = p(ctx).getInt(name, def)
    fun putInt(ctx: Context, name: String, v: Int) = p(ctx).edit().putInt(name, v).apply()
}
