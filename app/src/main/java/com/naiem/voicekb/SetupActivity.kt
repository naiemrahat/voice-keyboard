package com.naiem.voicekb

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

// ইনস্টলের পর একবার এই স্ক্রিনে তিনটা ধাপ শেষ করতে হবে।
class SetupActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER
        root.setBackgroundColor(Color.WHITE)
        root.setPadding(48, 48, 48, 48)

        val info = TextView(this)
        info.text = "ধাপ ১: মাইক পারমিশন দাও\nধাপ ২: কীবোর্ড চালু করো\nধাপ ৩: কীবোর্ড বেছে নাও"
        info.textSize = 16f
        root.addView(info)

        val b1 = Button(this)
        b1.text = "১. মাইক পারমিশন"
        b1.setOnClickListener {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
        root.addView(b1)

        val b2 = Button(this)
        b2.text = "২. কীবোর্ড চালু করো"
        b2.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        root.addView(b2)

        val b3 = Button(this)
        b3.text = "৩. কীবোর্ড বেছে নাও"
        b3.setOnClickListener {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }
        root.addView(b3)

        setContentView(root)
    }
}
