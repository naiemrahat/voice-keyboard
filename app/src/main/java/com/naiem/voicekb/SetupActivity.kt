package com.naiem.voicekb

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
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

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)
        root.setPadding(48, 96, 48, 96)

        fun label(t: String, size: Float = 16f) = TextView(this).apply {
            text = t
            textSize = size
            setTextColor(Color.BLACK)
            setPadding(0, 28, 0, 8)
        }

        root.addView(label("Voice Keyboard সেটআপ", 22f))

        root.addView(label("ধাপ ১: মাইক পারমিশন"))
        root.addView(Button(this).apply {
            text = "মাইক পারমিশন দাও"
            setOnClickListener { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }
        })

        root.addView(label("ধাপ ২: ভয়েসের জন্য ফ্রি Gemini API key"))
        root.addView(TextView(this).apply {
            text = "নিচের বাটনে AI Studio খুলবে। সেখানে \"Create API key\" চাপো। key-টা AIza দিয়ে শুরু হবে। কপি করে নিচের ঘরে পেস্ট করো। কার্ড লাগবে না।"
            textSize = 14f
            setTextColor(Color.DKGRAY)
        })
        root.addView(Button(this).apply {
            text = "AI Studio খুলো"
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
            }
        })
        val keyBox = EditText(this).apply {
            hint = "AIza... key এখানে পেস্ট করো"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.BLACK)
        }
        root.addView(keyBox)
        status = label("", 14f)
        root.addView(Button(this).apply {
            text = "Key সেভ করো"
            setOnClickListener {
                val k = keyBox.text.toString().trim()
                when {
                    k.isEmpty() -> status.text = "❌ Key খালি"
                    !k.startsWith("AIza") -> status.text = "❌ এটা ঠিক key না। AI Studio-র key AIza দিয়ে শুরু হয়।"
                    else -> {
                        Prefs.setKey(this@SetupActivity, k)
                        keyBox.setText("")
                        status.text = "✅ Key সেভ হয়েছে। ভয়েস চালু।"
                    }
                }
            }
        })
        root.addView(Button(this).apply {
            text = "Key মুছে ফেলো"
            setOnClickListener {
                Prefs.setKey(this@SetupActivity, "")
                status.text = "Key মুছে ফেলা হয়েছে"
            }
        })
        root.addView(status)

        root.addView(label("ধাপ ৩: কীবোর্ড চালু করো"))
        root.addView(Button(this).apply {
            text = "সেটিংসে Voice Keyboard অন করো"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        })

        root.addView(label("ধাপ ৪: কীবোর্ড বেছে নাও"))
        root.addView(Button(this).apply {
            text = "Voice Keyboard সিলেক্ট করো"
            setOnClickListener {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            }
        })

        root.addView(label("পরীক্ষা করো:"))
        root.addView(EditText(this).apply {
            hint = "এখানে ট্যাপ করে কীবোর্ড দেখো"
            setTextColor(Color.BLACK)
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        status.text = if (Prefs.key(this).isNotEmpty()) "✅ Key সেভ করা আছে" else "⚠️ এখনো কোনো key নেই"
    }
}

object Prefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("voicekb", Context.MODE_PRIVATE)

    fun key(ctx: Context): String = p(ctx).getString("gemini_key", "") ?: ""
    fun setKey(ctx: Context, v: String) = p(ctx).edit().putString("gemini_key", v).apply()

    fun getString(ctx: Context, name: String, def: String): String = p(ctx).getString(name, def) ?: def
    fun putString(ctx: Context, name: String, v: String) = p(ctx).edit().putString(name, v).apply()
    fun getInt(ctx: Context, name: String, def: Int): Int = p(ctx).getInt(name, def)
    fun putInt(ctx: Context, name: String, v: Int) = p(ctx).edit().putInt(name, v).apply()
}
