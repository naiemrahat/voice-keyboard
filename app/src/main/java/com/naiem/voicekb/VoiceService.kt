package com.naiem.voicekb

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

// Accessibility শুধু একটা কাজ করে: তৈরি হওয়া লেখাটা যে ঘরে কার্সর আছে সেখানে বসায়।
// (ভাসমান বাটন আলাদা চলে, তাই এটা বন্ধ হলেও বাটন থাকে — তখন লেখা কপি হয়।)
class VoiceService : AccessibilityService() {

    companion object {
        @Volatile var instance: VoiceService? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private var target: AccessibilityNodeInfo? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun captureTarget() {
        target = focusedField()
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
            BubbleService.instance?.copyFallback(text, "লেখার ঘর পাইনি — লেখা কপি হয়েছে, ঘরে চেপে ধরে Paste করো"); return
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
            if (ok) BubbleService.instance?.let { it.setState(BubbleService.IDLE, "✅ লেখা হয়েছে (" + String.format("%.1f", it.lastSec) + " সে, " + Stt.lastEngine + ")") } else BubbleService.instance?.copyFallback(text, "লেখার ঘর পাইনি — লেখা কপি হয়েছে, ঘরে চেপে ধরে Paste করো")
        }, 300)
    }

}
