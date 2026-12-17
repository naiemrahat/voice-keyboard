package com.naiem.voicekb

import android.accessibilityservice.AccessibilityService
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
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.Toast
import kotlin.math.abs
import kotlin.concurrent.thread

// সবসময় চালু থাকা সার্ভিস: ভাসমান 🎤 বাটন দেখায় আর লেখা তৈরি হলে লেখার ঘরে বসিয়ে দেয়।
class VoiceService : AccessibilityService() {

    companion object {
        @Volatile var instance: VoiceService? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var bubble: ImageView? = null
    private var params: WindowManager.LayoutParams? = null
    private var busy = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubble()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        removeBubble()
        instance = null
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------- ভাসমান বাটন ----------
    private fun showBubble() {
        if (bubble != null) return
        val size = dp(54)
        val v = ImageView(this)
        v.setImageResource(R.drawable.ic_mic)
        v.setColorFilter(Color.WHITE)
        v.setPadding(dp(14), dp(14), dp(14), dp(14))
        v.elevation = dp(6).toFloat()
        setBubbleColor(v, false)

        val p = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        val dm = resources.displayMetrics
        p.x = Prefs.getInt(this, "bx", dm.widthPixels - size - dp(6))
        p.y = Prefs.getInt(this, "by", dm.heightPixels / 3)

        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = p.x; startY = p.y; moved = false
                    v.alpha = 0.75f
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                    if (moved) {
                        p.x = startX + dx.toInt(); p.y = startY + dy.toInt()
                        wm?.updateViewLayout(v, p)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.alpha = 1f
                    if (moved) {
                        // কিনারায় লেগে থাকবে
                        val w = resources.displayMetrics.widthPixels
                        p.x = if (p.x + size / 2 < w / 2) dp(4) else w - size - dp(4)
                        wm?.updateViewLayout(v, p)
                        Prefs.putInt(this, "bx", p.x); Prefs.putInt(this, "by", p.y)
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        onBubbleTap()
                    }
                }
            }
            true
        }
        try {
            wm?.addView(v, p)
            bubble = v
            params = p
        } catch (_: Exception) {
        }
    }

    private fun removeBubble() {
        bubble?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        bubble = null
    }

    private fun setBubbleColor(v: ImageView, working: Boolean) {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(if (working) Color.parseColor("#FF9800") else Color.parseColor("#4F7CFF"))
        g.setStroke(dp(2), Color.WHITE)
        v.background = g
    }

    fun setBusy(b: Boolean) {
        busy = b
        main.post {
            bubble?.let {
                setBubbleColor(it, b)
                if (b) it.animate().rotationBy(360f).setDuration(900).withEndAction { if (busy) setBusy(true) }.start()
                else { it.animate().cancel(); it.rotation = 0f }
            }
        }
    }

    private fun onBubbleTap() {
        if (busy) {
            Toast.makeText(this, "আগের লেখা তৈরি হচ্ছে, একটু অপেক্ষা করো", Toast.LENGTH_SHORT).show()
            return
        }
        val i = Intent(this, RecordActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        startActivity(i)
    }

    // ---------- লেখা বসানো ----------
    private fun focusedField(): AccessibilityNodeInfo? {
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) return it }
        for (w in windows) {
            w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) return it }
        }
        return null
    }

    // রেকর্ডিং প্যানেল বন্ধ হওয়ার পর অ্যাপে ফোকাস ফিরতে একটু সময় লাগে, তাই কয়েকবার চেষ্টা
    fun insertText(text: String, attempt: Int = 0) {
        val node = focusedField()
        if (node == null) {
            if (attempt < 6) {
                main.postDelayed({ insertText(text, attempt + 1) }, 250)
            } else {
                copyFallback(text)
            }
            return
        }

        val existing = if (node.isShowingHintText) "" else (node.text?.toString() ?: "")
        val needSpace = existing.isNotEmpty() && !existing.last().isWhitespace()
        val piece = (if (needSpace) " " else "") + text

        // ১ম পদ্ধতি: ক্লিপবোর্ড দিয়ে পেস্ট (কার্সরের জায়গায় বসে)
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val old = cm.primaryClip
        cm.setPrimaryClip(ClipData.newPlainText("voice", piece))
        var ok = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)

        // ২য় পদ্ধতি: পুরো লেখা সেট করা
        if (!ok) {
            val args = Bundle()
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, existing + piece)
            ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }

        main.postDelayed({
            try { if (old != null) cm.setPrimaryClip(old) } catch (_: Exception) {}
        }, 800)

        if (!ok) copyFallback(text)
    }

    private fun copyFallback(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("voice", text))
        Toast.makeText(this, "লেখার ঘর পাইনি। লেখা কপি হয়েছে — ঘরে চেপে ধরে Paste করো", Toast.LENGTH_LONG).show()
    }
}

// রেকর্ড শেষ হলে লেখা তৈরি করে বসিয়ে দেয় (প্যানেল বন্ধ হয়ে গেলেও কাজ চলে)
object Dictation {
    private val main = Handler(Looper.getMainLooper())

    fun process(ctx: Context, pcm: ByteArray) {
        val app = ctx.applicationContext
        VoiceService.instance?.setBusy(true)
        thread {
            val result = try {
                Result.success(Stt.transcribe(app, pcm))
            } catch (e: Exception) {
                Result.failure(e)
            }
            main.post {
                VoiceService.instance?.setBusy(false)
                result.onSuccess { text ->
                    if (text.isBlank()) {
                        Toast.makeText(app, "কিছু শোনা যায়নি, আবার বলো", Toast.LENGTH_SHORT).show()
                    } else {
                        val svc = VoiceService.instance
                        if (svc != null) svc.insertText(text)
                        else {
                            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("voice", text))
                            Toast.makeText(app, "লেখা কপি হয়েছে — Paste করো", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                result.onFailure { e ->
                    Toast.makeText(app, "❌ " + (e.message ?: "সমস্যা হয়েছে"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
