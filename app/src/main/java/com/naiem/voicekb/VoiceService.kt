package com.naiem.voicekb

import android.accessibilityservice.AccessibilityService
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

// সবসময় চালু থাকা সার্ভিস: ভাসমান 🎤 বাটন। একবার চাপো = শোনা শুরু, আবার চাপো = লিখে দাও।
class VoiceService : AccessibilityService() {

    companion object {
        @Volatile var instance: VoiceService? = null
        const val IDLE = 0
        const val LISTENING = 1
        const val WORKING = 2
        const val ERROR = 3
    }

    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var bubble: ImageView? = null
    private var label: TextView? = null
    private var bp: WindowManager.LayoutParams? = null
    private var lp: WindowManager.LayoutParams? = null
    private var anim: ObjectAnimator? = null
    @Volatile var state = IDLE
        private set
    private var target: AccessibilityNodeInfo? = null
    var lastSec = 0.0   // বাটন চাপার সময় যে লেখার ঘরে ছিলাম

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubble()
        KeepAliveService.start(this)
        // অফলাইন মডেল আগে থেকে লোড করে রাখি, যাতে প্রথমবার দেরি না হয়
        if (Prefs.getString(this, "net", "auto") != "online" && OfflineStt.ready(this)) {
            thread { try { OfflineStt.load(applicationContext) } catch (_: Exception) {} }
        }
    }

    // কোনো কারণে বাটন হারিয়ে গেলে আবার দেখাই
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (bubble == null) showBubble()
    }
    override fun onInterrupt() {}

    override fun onDestroy() {
        bubble?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        label?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        instance = null
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val size get() = dp(54)

    // ---------- ভাসমান বাটন ----------
    private fun overlayParams(w: Int, h: Int, touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val p = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT)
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

        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        var longFired = false
        val longPress = Runnable {
            if (!moved && state == IDLE || !moved && state == ERROR) {
                longFired = true
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                toggleOfflineLang()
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
                        wm?.updateViewLayout(v, p); placeLabel()
                        Prefs.putInt(this, "bx", p.x); Prefs.putInt(this, "by", p.y)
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
            wm?.addView(v, p); bubble = v; bp = p
            placeLabel()
        } catch (_: Exception) {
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
    }

    private val hideLabel = Runnable { label?.visibility = View.GONE }
    private var listenMsg = ""

    // রেকর্ডিং চলার সময়: কথা শুনলে বাটন আওয়াজের সাথে বড়-ছোট হয় (লাল),
    // চুপ থাকলে ধূসর হয়ে স্থির থাকে, মাইক একদম বন্ধ হলে সতর্ক করে।
    fun setLevel(rms: Double, quietMs: Long, micDead: Boolean) {
        main.post {
            if (state != LISTENING) return@post
            val v = bubble ?: return@post
            val hearing = rms > 250
            val scale = if (hearing) (1f + (Math.min(rms, 5000.0) / 5000.0).toFloat() * 0.45f) else 1f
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
        if (now == "en" && OfflineStt.enReady(this)) thread { try { OfflineStt.loadEn(applicationContext) } catch (_: Exception) {} }
    }

    private fun onBubbleTap() {
        when (state) {
            LISTENING -> {
                val mic = MicService.current
                if (mic != null) mic.stop(true) else setState(IDLE, null)
            }
            WORKING -> setState(WORKING, "লিখছি… একটু অপেক্ষা করো")
            else -> {
                target = focusedField()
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

    // ---------- লেখা বসানো ----------
    private fun focusedField(): AccessibilityNodeInfo? {
        try {
            rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) return it }
            for (w in windows) {
                if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
                w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) return it }
            }
        } catch (_: Exception) {
        }
        return null
    }

    fun insertText(text: String, attempt: Int = 0) {
        val node = focusedField() ?: target?.takeIf { it.refresh() && it.isEditable }
        if (node == null) {
            if (attempt < 6) { main.postDelayed({ insertText(text, attempt + 1) }, 250); return }
            copyFallback(text); return
        }

        val existing = if (node.isShowingHintText) "" else (node.text?.toString() ?: "")
        val needSpace = existing.isNotEmpty() && !existing.last().isWhitespace()
        val piece = (if (needSpace) " " else "") + text

        // ১ম পদ্ধতি: কার্সরের জায়গায় পেস্ট
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val old = try { cm.primaryClip } catch (_: Exception) { null }
        cm.setPrimaryClip(ClipData.newPlainText("voice", piece))
        val before = node.text?.toString()
        var ok = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)

        main.postDelayed({
            // পেস্ট সত্যিই হয়েছে কিনা দেখি; না হলে পুরো লেখা সেট করি
            node.refresh()
            val after = node.text?.toString()
            if (!ok || after == before) {
                val args = Bundle()
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, existing + piece)
                ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
            try { if (old != null) cm.setPrimaryClip(old) } catch (_: Exception) {}
            if (ok) setState(IDLE, "✅ লেখা হয়েছে (" + String.format("%.1f", lastSec) + " সে" + (if (Stt.lastOffline) ", অফলাইন" else "") + ")") else copyFallback(text)
        }, 300)
    }

    private fun copyFallback(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("voice", text))
        setState(ERROR, "লেখার ঘর পাইনি — লেখা কপি হয়েছে, ঘরে চেপে ধরে Paste করো")
    }
}

// রেকর্ড শেষ হলে লেখা তৈরি করে বসিয়ে দেয়
object Dictation {
    private val main = Handler(Looper.getMainLooper())

    fun process(ctx: Context, pcm: ByteArray) {
        val app = ctx.applicationContext
        VoiceService.instance?.setState(VoiceService.WORKING, "লিখছি…")
        thread {
            val t0 = System.currentTimeMillis()
            val result = try { Result.success(Stt.transcribe(app, pcm)) } catch (e: Exception) { Result.failure(e) }
            val sec = (System.currentTimeMillis() - t0) / 1000.0
            main.post {
                val svc = VoiceService.instance
                svc?.lastSec = sec
                result.onSuccess { text ->
                    Prefs.putString(app, "last", if (text.isBlank()) "(কিছু শোনা যায়নি)" else text)
                    when {
                        text.isBlank() -> svc?.setState(VoiceService.ERROR, "কিছু শোনা যায়নি, আবার বলো")
                        svc != null -> svc.insertText(text)
                        else -> {
                            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("voice", text))
                        }
                    }
                }
                result.onFailure { e ->
                    val m = e.message ?: "সমস্যা হয়েছে"
                    Prefs.putString(app, "last", "❌ $m")
                    svc?.setState(VoiceService.ERROR, "❌ $m")
                }
            }
        }
    }
}
