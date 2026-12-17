package com.naiem.voicekb

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineOmnilingualAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// ইন্টারনেট ছাড়া কথা → লেখা। Meta Omnilingual ASR (বাংলা ও ইংরেজিসহ ১৬০০ ভাষা), ফোনের ভেতরেই চলে।
object OfflineStt {

    private const val BASE = "https://github.com/naiemrahat/voice-keyboard/releases/download/model/"
    private val FILES = listOf("model.int8.onnx", "tokens.txt")

    @Volatile private var rec: OfflineRecognizer? = null

    private fun dir(ctx: Context) = File(ctx.filesDir, "offline").apply { mkdirs() }
    private fun model(ctx: Context) = File(dir(ctx), "model.int8.onnx")
    private fun tokens(ctx: Context) = File(dir(ctx), "tokens.txt")

    fun ready(ctx: Context) = model(ctx).length() > 100_000_000 && tokens(ctx).length() > 0

    fun sizeMb(ctx: Context) = (model(ctx).length() + tokens(ctx).length()) / 1_000_000

    @Synchronized
    fun load(ctx: Context): OfflineRecognizer {
        rec?.let { return it }
        if (!ready(ctx)) throw IllegalStateException("অফলাইন মডেল নামানো নেই — Voice Type অ্যাপ খুলে নামাও")
        val cfg = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                omnilingual = OfflineOmnilingualAsrCtcModelConfig(model = model(ctx).absolutePath),
                tokens = tokens(ctx).absolutePath,
                numThreads = 4,
            )
        )
        val r = OfflineRecognizer(config = cfg)
        rec = r
        return r
    }

    fun transcribe(ctx: Context, pcm: ByteArray): String {
        val r = load(ctx)
        val n = pcm.size / 2
        val samples = FloatArray(n)
        for (i in 0 until n) {
            val s = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 255)).toShort()
            samples[i] = s / 32768f
        }
        val stream = r.createStream()
        try {
            stream.acceptWaveform(samples, Stt.SAMPLE_RATE)
            r.decode(stream)
            return r.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    @Synchronized
    fun delete(ctx: Context) {
        rec?.release(); rec = null
        dir(ctx).deleteRecursively()
    }

    // মডেল নামানো (প্রায় ৩৫০ MB) — progress: 0..100
    fun download(ctx: Context, progress: (Int) -> Unit) {
        val total = LongArray(FILES.size)
        val done = LongArray(FILES.size)
        for ((i, name) in FILES.withIndex()) {
            val target = File(dir(ctx), name)
            val part = File(dir(ctx), "$name.part")
            val conn = URL(BASE + name).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            try {
                val code = conn.responseCode
                if (code !in 200..299) throw IllegalStateException("নামানো যায়নি (সার্ভার $code)")
                total[i] = conn.contentLengthLong
                conn.inputStream.use { inp ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        var last = -1
                        while (true) {
                            val r = inp.read(buf)
                            if (r < 0) break
                            out.write(buf, 0, r)
                            done[i] += r
                            val all = total.sum().coerceAtLeast(1)
                            val pct = (done.sum() * 100 / all).toInt().coerceIn(0, 100)
                            if (pct != last) { last = pct; progress(pct) }
                        }
                    }
                }
                if (!part.renameTo(target)) throw IllegalStateException("ফাইল সেভ করা যায়নি")
            } catch (e: java.net.UnknownHostException) {
                throw IllegalStateException("ইন্টারনেট নেই")
            } finally {
                conn.disconnect()
            }
        }
        progress(100)
    }

    fun online(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } catch (_: Exception) {
        true   // জানা না গেলে অনলাইন চেষ্টা করি; ব্যর্থ হলে অফলাইনে যাবে
    }
}
