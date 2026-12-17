package com.naiem.voicekb

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// ইনস্টলের পর একবার এই স্ক্রিনে ধাপগুলো শেষ করতে হবে।
// API key শুধু ফোনের ভেতরে (অ্যাপের নিজস্ব জায়গায়) সেভ থাকে।
class SetupActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.setBackgroundColor(Color.WHITE)
        root.setPadding(48, 96, 48, 48)

        fun label(t: String, size: Float = 16f) = TextView(this).apply {
            text = t
            textSize = size
            setTextColor(Color.BLACK)
            setPadding(0, 24, 0, 8)
        }

        root.addView(label("Voice Keyboard সেটআপ", 22f))

        root.addView(label("ধাপ ১: মাইক পারমিশন"))
        root.addView(Button(this).apply {
            text = "মাইক পারমিশন দাও"
            setOnClickListener { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }
        })

        root.addView(label("ধাপ ২: Google API key বসাও"))
        val status = label("", 14f)
        val keyBox = EditText(this).apply {
            hint = "এখানে API key পেস্ট করো"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.BLACK)
        }
        root.addView(keyBox)
        root.addView(Button(this).apply {
            text = "Key সেভ করো"
            setOnClickListener {
                val k = keyBox.text.toString().trim()
                if (k.isEmpty()) {
                    status.text = "❌ Key খালি"
                } else {
                    KeyStore.save(this@SetupActivity, k)
                    keyBox.setText("")
                    status.text = "✅ Key সেভ হয়েছে। কীবোর্ড চালু।"
                }
            }
        })
        root.addView(Button(this).apply {
            text = "Key মুছে ফেলো"
            setOnClickListener {
                KeyStore.save(this@SetupActivity, "")
                status.text = "Key মুছে ফেলা হয়েছে"
            }
        })
        status.text = if (KeyStore.get(this).isNotEmpty()) "✅ Key আগে থেকেই সেভ আছে" else "⚠️ এখনো কোনো key নেই"
        root.addView(status)

        root.addView(label("ধাপ ৩: কীবোর্ড চালু করো"))
        root.addView(Button(this).apply {
            text = "সেটিংসে কীবোর্ড অন করো"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        })

        root.addView(label("ধাপ ৪: কীবোর্ড বেছে নাও"))
        root.addView(Button(this).apply {
            text = "Voice Keyboard সিলেক্ট করো"
            setOnClickListener {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }
}

object KeyStore {
    private const val PREFS = "voicekb"
    private const val KEY = "google_stt_key"

    fun save(ctx: android.content.Context, value: String) {
        ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putString(KEY, value).apply()
    }

    fun get(ctx: android.content.Context): String =
        ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .getString(KEY, "") ?: ""
}
