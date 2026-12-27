package com.naiem.voicekb

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.TimeUnit

// অনুবাদ: "off" = অনুবাদ বন্ধ, "bn2en" = বাংলা → English, "en2bn" = English → বাংলা।
// অনলাইনে Gemini কথা শুনেই সরাসরি অনুবাদ করে (Stt-এর ভেতরে)। অন্য পথে (Groq/অফলাইন)
// প্রথমে লেখা তৈরি হয়, তারপর এখানে অনুবাদ হয়: ইন্টারনেট থাকলে Gemini, না থাকলে Google-এর অফলাইন অনুবাদ।
object Translate {

    fun mode(ctx: Context) = Prefs.getString(ctx, "translate", "off")

    fun label(mode: String) = when (mode) {
        "bn2en" -> "বাংলা → English"
        "en2bn" -> "English → বাংলা"
        else -> "অনুবাদ বন্ধ"
    }

    private fun translator(mode: String): Translator {
        val (src, tgt) = if (mode == "en2bn") TranslateLanguage.ENGLISH to TranslateLanguage.BENGALI
            else TranslateLanguage.BENGALI to TranslateLanguage.ENGLISH
        return Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(tgt).build())
    }

    fun offlineReady(ctx: Context) = Prefs.getString(ctx, "mt_ready", "0") == "1"

    // অফলাইন অনুবাদের মডেল (বাংলা, প্রায় ৩০ MB) একবার নামিয়ে রাখা
    fun downloadOffline(ctx: Context) {
        val t = translator("bn2en")
        try {
            Tasks.await(t.downloadModelIfNeeded(DownloadConditions.Builder().build()), 10, TimeUnit.MINUTES)
            Prefs.putString(ctx, "mt_ready", "1")
        } catch (e: Exception) {
            throw IllegalStateException("অনুবাদ মডেল নামানো যায়নি — ইন্টারনেট দেখে আবার চেষ্টা করো")
        } finally {
            t.close()
        }
    }

    private fun offline(ctx: Context, text: String, mode: String): String {
        if (!offlineReady(ctx)) throw IllegalStateException("অফলাইন অনুবাদ মডেল নামানো নেই — Voice Type অ্যাপ খুলে নামাও")
        val t = translator(mode)
        try {
            return Tasks.await(t.translate(text), 30, TimeUnit.SECONDS)
        } finally {
            t.close()
        }
    }

    // লেখা তৈরি হওয়ার পর অনুবাদ (Groq বা অফলাইনের লেখার জন্য)
    fun apply(ctx: Context, text: String, mode: String): String {
        if (mode == "off" || text.isBlank()) return text
        if (OfflineStt.online(ctx) && Prefs.geminiKey(ctx).isNotEmpty()) {
            try {
                return Stt.geminiTranslateText(ctx, text, mode)
            } catch (_: Exception) {
            }
        }
        return offline(ctx, text, mode)
    }
}
