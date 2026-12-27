package com.naiem.voicekb

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.TextView
import kotlin.concurrent.thread
import kotlin.math.abs

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.provider.Settings

// সবসময় চালু থাকা ভাসমান 🎤 বাটন (Accessibility ছাড়াই চলে)। একবার চাপো = শোনা শুরু, আবার চাপো = লিখে দাও।
class BubbleService : Service() {

    companion object {
        @Volatile var instance: BubbleService? = null

        fun start(ctx: Context) {
            try { ctx.startForegroundService(Intent(ctx, BubbleService::class.java)) } catch (_: Throwable) {}
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, BubbleService::class.java)) } catch (_: Throwable) {}
        }
        const val IDLE = 0
        const val LISTENING = 1
        const val WORKING = 2
        const val ERROR = 3
    }

    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var bubble: ImageView? = null
    private var label: TextView? = null
    private var badge: TextView? = null
    private var badgeLp: WindowManager.LayoutParams? = null
    private var menu: View? = null
    private var bp: WindowManager.LayoutParams? = null
    private var lp: WindowManager.LayoutParams? = null
    private var anim: ObjectAnimator? = null
    @Volatile var state = IDLE
        private set
    var lastSec = 0.0   // বাটন চাপার সময় যে লেখার ঘরে ছিলাম

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // আগে নোটিফিকেশন (না দিলে Android অ্যাপ বন্ধ করে দেয়)
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("alive", "Voice Type চালু", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(this, 0, Intent(this, SetupActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val talk = PendingIntent.getActivity(this, 1,
                Intent(this, RecordActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
            val n = Notification.Builder(this, "alive")
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("🎤 Voice Type চালু আছে")
                .setContentText("ভাসমান বাটন চেপে কথা বলুন · Built by Naiem")
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null, "🎤 বলো / ⏹ থামাও", talk).build())
                .setOngoing(true)
                .build()
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (_: Throwable) {
        }
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (Settings.canDrawOverlays(this)) showBubble()
        else Prefs.putString(this, "bubble_err", "অন্য অ্যাপের উপরে দেখানোর অনুমতি নেই")
        // অফলাইন মডেল আগে থেকে লোড করে রাখি, যাতে প্রথমবার দেরি না হয়
        if (Prefs.getString(this, "net", "auto") != "online" && OfflineStt.ready(this)) {
            thread { try { OfflineStt.load(applicationContext) } catch (_: Throwable) {} }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        bubble?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        label?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        badge?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        hideMenu()
        bubble = null; label = null; badge = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val size get() = dp(54)

    // ---------- ভাসমান বাটন ----------
    private fun overlayParams(w: Int, h: Int, touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val p = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        return p
    }

    private fun showBubble() {
        if (bubble != null) return
        val v = ImageView(this)
        v.setImageResource(R.drawable.ic_mic)
        v.setColorFilter(Color.WHITE)
        v.setPadding(dp(14), dp(14), dp(14), dp(14))
        v.elevation = dp(6).toFloat()
        v.background = circle("#4F7CFF")

        val p = overlayParams(size, size, true)
        val dm = resources.displayMetrics
        p.x = Prefs.getInt(this, "bx", dm.widthPixels - size - dp(6))
        p.y = Prefs.getInt(this, "by", dm.heightPixels / 3)
        clamp(p)

        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        var longFired = false
        val longPress = Runnable {
            if (!moved && state == IDLE || !moved && state == ERROR) {
                longFired = true
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                showMenu()
            }
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = p.x; startY = p.y; moved = false
                    longFired = false
                    main.postDelayed(longPress, 600)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > dp(10) || abs(dy) > dp(10)) { moved = true; main.removeCallbacks(longPress) }
                    if (moved) {
                        p.x = startX + dx.toInt(); p.y = startY + dy.toInt()
                        wm?.updateViewLayout(v, p); placeLabel()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longPress)
                    if (longFired) {
                        // চেপে ধরা হয়েছিল — ট্যাপ হিসেবে ধরব না
                    } else if (moved) {
                        val w = resources.displayMetrics.widthPixels
                        p.x = if (p.x + size / 2 < w / 2) dp(4) else w - size - dp(4)
                        clamp(p)
                        wm?.updateViewLayout(v, p); placeLabel()
                        if (!landscape()) { Prefs.putInt(this, "bx", p.x); Prefs.putInt(this, "by", p.y) }
                    } else {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                        onBubbleTap()
                    }
                }
            }
            true
        }

        // বাটনের পাশে ছোট অবস্থার লেখা
        val t = TextView(this)
        t.setTextColor(Color.WHITE)
        t.textSize = 13f
        t.setPadding(dp(12), dp(7), dp(12), dp(7))
        t.maxWidth = dm.widthPixels - size - dp(40)
        val g = GradientDrawable(); g.setColor(Color.parseColor("#E6202329")); g.cornerRadius = dp(14).toFloat()
        t.background = g
        t.visibility = View.GONE
        val l = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, false)

        try {
            wm?.addView(t, l); label = t; lp = l
            // কোণের ছোট চিহ্ন: অনুবাদ চালু থাকলে "EN" বা "বাং"
            val bg = TextView(this)
            bg.textSize = 10f
            bg.setTextColor(Color.WHITE)
            bg.setPadding(dp(5), dp(1), dp(5), dp(1))
            val bgd = GradientDrawable(); bgd.setColor(Color.parseColor("#16A34A")); bgd.cornerRadius = dp(8).toFloat(); bgd.setStroke(dp(1), Color.WHITE)
            bg.background = bgd
            bg.elevation = dp(8).toFloat()
            val blp = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, false)
            wm?.addView(bg, blp); badge = bg; badgeLp = blp
            wm?.addView(v, p); bubble = v; bp = p
            updateBadge()
            if (landscape()) { v.visibility = View.GONE }
            placeLabel()
            Prefs.putString(this, "bubble_err", "")
        } catch (e: Throwable) {
            Prefs.putString(this, "bubble_err", e.javaClass.simpleName + ": " + (e.message ?: ""))
        }
    }

    private fun landscape() =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    // বাটন যেন কখনো স্ক্রিনের বাইরে না যায়
    private fun clamp(p: WindowManager.LayoutParams) {
        val dm = resources.displayMetrics
        p.x = p.x.coerceIn(0, maxOf(0, dm.widthPixels - size))
        p.y = p.y.coerceIn(dp(24), maxOf(dp(24), dm.heightPixels - size - dp(48)))
    }

    // ফোন আড়াআড়ি (গেম/ভিডিও) হলে বাটন লুকাই, খাড়া হলে সেভ করা জায়গায় ফিরিয়ে আনি
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val v = bubble ?: return
        val p = bp ?: return
        if (landscape()) {
            v.visibility = View.GONE
            label?.visibility = View.GONE
            badge?.visibility = View.GONE
            hideMenu()
        } else {
            val dm = resources.displayMetrics
            p.x = Prefs.getInt(this, "bx", dm.widthPixels - size - dp(6))
            p.y = Prefs.getInt(this, "by", dm.heightPixels / 3)
            clamp(p)
            v.visibility = View.VISIBLE
            try { wm?.updateViewLayout(v, p) } catch (_: Throwable) {}
            placeLabel()
            updateBadge()
        }
    }

    private fun circle(color: String): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(Color.parseColor(color))
        g.setStroke(dp(2), Color.WHITE)
        return g
    }

    private fun placeLabel() {
        val p = bp ?: return; val l = lp ?: return; val t = label ?: return
        t.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val w = resources.displayMetrics.widthPixels
        val onLeft = p.x + size / 2 < w / 2
        l.x = if (onLeft) p.x + size + dp(6) else p.x - t.measuredWidth - dp(6)
        l.y = p.y + (size - t.measuredHeight) / 2
        try { wm?.updateViewLayout(t, l) } catch (_: Exception) {}
        placeBadge()
    }

    private fun placeBadge() {
        val p = bp ?: return; val b = badge ?: return; val l = badgeLp ?: return
        b.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        l.x = p.x + size - b.measuredWidth + dp(4)
        l.y = p.y - dp(4)
        try { wm?.updateViewLayout(b, l) } catch (_: Exception) {}
    }

    fun updateBadge() {
        main.post {
            val b = badge ?: return@post
            val m = Translate.mode(this)
            b.text = when (m) { "bn2en" -> "EN"; "en2bn" -> "বাং"; else -> "" }
            b.visibility = if (m == "off" || bubble?.visibility != View.VISIBLE) View.GONE else View.VISIBLE
            placeBadge()
        }
    }

    // চেপে ধরলে ছোট মেনু: অনুবাদ আর অফলাইন ভাষা
    private fun showMenu() {
        hideMenu()
        val p = bp ?: return
        val box = android.widget.LinearLayout(this)
        box.orientation = android.widget.LinearLayout.VERTICAL
        box.setPadding(dp(8), dp(8), dp(8), dp(8))
        val g = GradientDrawable(); g.setColor(Color.parseColor("#F2202329")); g.cornerRadius = dp(16).toFloat()
        box.background = g
        box.elevation = dp(10).toFloat()

        fun header(t: String) = box.addView(TextView(this).apply {
            text = t; textSize = 12f; setTextColor(Color.parseColor("#9AA0A6")); setPadding(dp(10), dp(6), dp(10), dp(2))
        })
        fun item(t: String, selected: Boolean, action: () -> Unit) = box.addView(TextView(this).apply {
            text = (if (selected) "✓  " else "    ") + t
            textSize = 15f
            setTextColor(if (selected) Color.parseColor("#7FA6FF") else Color.WHITE)
            setPadding(dp(10), dp(9), dp(16), dp(9))
            setOnClickListener { action(); hideMenu() }
        })

        val tm = Translate.mode(this)
        header("অনুবাদ")
        for (m in listOf("off", "bn2en", "en2bn")) item(Translate.label(m), tm == m) {
            Prefs.putString(this, "translate", m)
            updateBadge()
            val warn = if (m != "off" && !Translate.offlineReady(this)) " (অফলাইনে অনুবাদ চাইলে অ্যাপ থেকে মডেল নামাও)" else ""
            setState(IDLE, Translate.label(m) + warn)
        }
        header("অফলাইন ভাষা")
        val ol = Prefs.getString(this, "offlang", "bn")
        item("বাংলা", ol == "bn") { if (ol != "bn") toggleOfflineLang() }
        item("English", ol == "en") { if (ol != "en") toggleOfflineLang() }
        item("✕ বন্ধ", false) {}

        val mp = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, true)
        mp.flags = mp.flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val dm = resources.displayMetrics
        val onLeft = p.x + size / 2 < dm.widthPixels / 2
        mp.x = if (onLeft) p.x + size + dp(8) else p.x - box.measuredWidth - dp(8)
        mp.y = (p.y - box.measuredHeight / 2 + size / 2).coerceIn(dp(24), maxOf(dp(24), dm.heightPixels - box.measuredHeight - dp(48)))
        box.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { hideMenu(); true } else false
        }
        try { wm?.addView(box, mp); menu = box } catch (_: Throwable) {}
        label?.visibility = View.GONE
    }

    private fun hideMenu() {
        menu?.let { try { wm?.removeView(it) } catch (_: Throwable) {} }
        menu = null
    }

    private val hideLabel = Runnable { label?.visibility = View.GONE }
    private var listenMsg = ""

    // রেকর্ডিং চলার সময়: কথা শুনলে বাটন আওয়াজের সাথে বড়-ছোট হয় (লাল),
    // চুপ থাকলে ধূসর হয়ে স্থির থাকে, মাইক একদম বন্ধ হলে সতর্ক করে।
    fun setLevel(level: Double, quietMs: Long, micDead: Boolean) {
        main.post {
            if (state != LISTENING) return@post
            val v = bubble ?: return@post
            val hearing = level > 0.0
            val scale = if (hearing) (1.08f + level.toFloat() * 0.4f) else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
            v.background = circle(if (hearing) "#E53935" else "#8E6E6E")
            val msg = when {
                micDead -> "⚠️ মাইক থেকে কোনো শব্দ আসছে না — আবার চাপো"
                hearing -> "🔴 শুনছি…"
                quietMs > 2500 -> "🔇 চুপ আছেন… বলা শেষ হলে আবার চাপো"
                else -> "🔴 শুনছি…"
            }
            if (msg != listenMsg) {
                listenMsg = msg
                label?.let { t -> t.text = msg; t.visibility = View.VISIBLE; placeLabel() }
            }
        }
    }

    // বাটনের রং/আইকন/লেখা অবস্থা অনুযায়ী
    fun setState(s: Int, msg: String?) {
        main.post {
            state = s
            val v = bubble ?: return@post
            anim?.cancel(); v.scaleX = 1f; v.scaleY = 1f; v.rotation = 0f
            when (s) {
                LISTENING -> {
                    v.background = circle("#E53935")
                    v.setImageResource(R.drawable.ic_stop)
                    listenMsg = ""
                }
                WORKING -> {
                    v.background = circle("#FF9800")
                    v.setImageResource(R.drawable.ic_mic)
                    anim = ObjectAnimator.ofFloat(v, "rotation", 0f, 360f).apply {
                        duration = 900; repeatCount = ValueAnimator.INFINITE; start()
                    }
                }
                else -> {
                    v.background = circle("#4F7CFF")
                    v.setImageResource(R.drawable.ic_mic)
                }
            }
            val t = label ?: return@post
            main.removeCallbacks(hideLabel)
            if (msg.isNullOrEmpty()) {
                t.visibility = View.GONE
            } else {
                t.text = msg
                t.visibility = View.VISIBLE
                placeLabel()
                if (s == ERROR) main.postDelayed(hideLabel, 7000)
                if (s == IDLE) main.postDelayed(hideLabel, 2500)
            }
        }
    }

    // চেপে ধরলে অফলাইন ভাষা বদলায় (বাংলা ↔ English)
    private fun toggleOfflineLang() {
        val now = if (Prefs.getString(this, "offlang", "bn") == "en") "bn" else "en"
        Prefs.putString(this, "offlang", now)
        val name = if (now == "en") "English" else "বাংলা"
        val warn = if (now == "en" && !OfflineStt.enReady(this)) " (ইংরেজি মডেল এখনো নামানো নেই)" else ""
        setState(IDLE, "অফলাইন ভাষা: $name$warn")
        if (now == "en" && OfflineStt.enReady(this)) thread { try { OfflineStt.loadEn(applicationContext) } catch (_: Throwable) {} }
    }

    private fun onBubbleTap() {
        when (state) {
            LISTENING -> {
                val mic = MicService.current
                if (mic != null) mic.stop(true) else setState(IDLE, null)
            }
            WORKING -> setState(WORKING, "লিখছি… একটু অপেক্ষা করো")
            else -> {
                VoiceService.instance?.captureTarget()
                val i = Intent(this, RecordActivity::class.java)
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                try {
                    startActivity(i)
                } catch (e: Exception) {
                    setState(ERROR, "রেকর্ডিং চালু করা যায়নি")
                }
            }
        }
    }

    // Accessibility বন্ধ থাকলে: লেখা কপি করে জানাই
    fun copyFallback(text: String, why: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("voice", text))
        setState(ERROR, why)
    }
}

// রেকর্ড শেষ হলে লেখা তৈরি করে বসিয়ে দেয়
object Dictation {
    private val main = Handler(Looper.getMainLooper())

    fun process(ctx: Context, pcm: ByteArray) {
        val app = ctx.applicationContext
        BubbleService.instance?.setState(BubbleService.WORKING, "লিখছি…")
        thread {
            val t0 = System.currentTimeMillis()
            val result = try { Result.success(Stt.transcribe(app, pcm)) } catch (e: Throwable) { Result.failure(e) }
            val sec = (System.currentTimeMillis() - t0) / 1000.0
            main.post {
                val svc = BubbleService.instance
                svc?.lastSec = sec
                result.onSuccess { text ->
                    Prefs.putString(app, "last", if (text.isBlank()) "(কিছু শোনা যায়নি)" else text)
                    when {
                        text.isBlank() -> svc?.setState(BubbleService.ERROR, "কিছু শোনা যায়নি, আবার বলো")
                        VoiceService.instance != null -> VoiceService.instance!!.insertText(text)
                        else -> {
                            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("voice", text))
                            svc?.setState(BubbleService.ERROR, "📋 লেখা কপি হয়েছে — ঘরে চেপে ধরে Paste করো (Accessibility বন্ধ থাকায় নিজে বসাতে পারিনি)")
                        }
                    }
                }
                result.onFailure { e ->
                    val m = e.message ?: "সমস্যা হয়েছে"
                    Prefs.putString(app, "last", "❌ $m")
                    svc?.setState(BubbleService.ERROR, "❌ $m")
                }
            }
        }
    }
}
