package com.naiem.voicekb

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// ইন্টারনেট ছাড়া কথা → লেখা। শুধু-বাংলা মডেল (Vosk Bengali Zipformer, Apache-2.0), ফোনের ভেতরেই চলে।
// অফলাইনে ইংরেজি শব্দও বাংলা অক্ষরে আসবে।
object OfflineStt {

    private const val BASE = "https://github.com/naiemrahat/voice-keyboard/releases/download/model-bn/"
    private val FILES = listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt")

    @Volatile private var rec: OnlineRecognizer? = null

    // ---------- অফলাইন ইংরেজি (Whisper base, MIT) ----------
    private const val EN_BASE = "https://github.com/naiemrahat/voice-keyboard/releases/download/model-en/"
    private val EN_FILES = listOf("base-encoder.int8.onnx", "base-decoder.int8.onnx", "base-tokens.txt")
    @Volatile private var enRec: OfflineRecognizer? = null
    private fun enDir(ctx: Context) = File(ctx.filesDir, "offline-en").apply { mkdirs() }
    private fun ef(ctx: Context, name: String) = File(enDir(ctx), name)

    fun enReady(ctx: Context) = ef(ctx, "base-decoder.int8.onnx").length() > 50_000_000 &&
        EN_FILES.all { ef(ctx, it).length() > 0 }

    fun enSizeMb(ctx: Context) = EN_FILES.sumOf { ef(ctx, it).length() } / 1_000_000

    @Synchronized
    fun loadEn(ctx: Context): OfflineRecognizer {
        enRec?.let { return it }
        if (!enReady(ctx)) throw IllegalStateException("অফলাইন ইংরেজি মডেল নামানো নেই — Voice Type অ্যাপ খুলে নামাও")
        val cfg = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = ef(ctx, "base-encoder.int8.onnx").absolutePath,
                    decoder = ef(ctx, "base-decoder.int8.onnx").absolutePath,
                    language = "en",
                ),
                tokens = ef(ctx, "base-tokens.txt").absolutePath,
                numThreads = 4,
            )
        )
        val r = OfflineRecognizer(config = cfg)
        enRec = r
        return r
    }

    fun transcribeEn(ctx: Context, pcm: ByteArray): String {
        val r = loadEn(ctx)
        val all = floats(pcm)
        val chunk = Stt.SAMPLE_RATE * 28   // Whisper একবারে ৩০ সেকেন্ড পর্যন্ত নেয়
        val sb = StringBuilder()
        var i = 0
        while (i < all.size) {
            val part = all.copyOfRange(i, minOf(all.size, i + chunk))
            val stream = r.createStream()
            try {
                stream.acceptWaveform(part, Stt.SAMPLE_RATE)
                r.decode(stream)
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(r.getResult(stream).text.trim())
            } finally {
                stream.release()
            }
            i += chunk
        }
        return sb.toString().trim()
    }

    @Synchronized
    fun deleteEn(ctx: Context) {
        enRec?.release(); enRec = null
        File(ctx.filesDir, "offline-en").deleteRecursively()
    }

    fun downloadEn(ctx: Context, progress: (Int) -> Unit) = fetch(EN_BASE, EN_FILES, enDir(ctx), progress)

    private fun floats(pcm: ByteArray): FloatArray {
        val n = pcm.size / 2
        val samples = FloatArray(n)
        for (i in 0 until n) {
            val s = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 255)).toShort()
            samples[i] = s / 32768f
        }
        return samples
    }

    private fun dir(ctx: Context): File {
        File(ctx.filesDir, "offline").let { if (it.exists()) it.deleteRecursively() }   // পুরনো বড় মডেল মুছে জায়গা খালি
        return File(ctx.filesDir, "offline-bn").apply { mkdirs() }
    }
    private fun f(ctx: Context, name: String) = File(dir(ctx), name)

    fun ready(ctx: Context) = f(ctx, "encoder.onnx").length() > 50_000_000 &&
        FILES.all { f(ctx, it).length() > 0 }

    fun sizeMb(ctx: Context) = FILES.sumOf { f(ctx, it).length() } / 1_000_000

    @Synchronized
    fun load(ctx: Context): OnlineRecognizer {
        rec?.let { return it }
        if (!ready(ctx)) throw IllegalStateException("অফলাইন মডেল নামানো নেই — Voice Type অ্যাপ খুলে নামাও")
        val cfg = OnlineRecognizerConfig(
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = f(ctx, "encoder.onnx").absolutePath,
                    decoder = f(ctx, "decoder.onnx").absolutePath,
                    joiner = f(ctx, "joiner.onnx").absolutePath,
                ),
                tokens = f(ctx, "tokens.txt").absolutePath,
                numThreads = 4,
            ),
            enableEndpoint = false,
            decodingMethod = "greedy_search",
        )
        val r = OnlineRecognizer(config = cfg)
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
            stream.acceptWaveform(FloatArray(Stt.SAMPLE_RATE * 8 / 10), Stt.SAMPLE_RATE)   // শেষে একটু নীরবতা
            stream.inputFinished()
            while (r.isReady(stream)) r.decode(stream)
            return r.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    @Synchronized
    fun delete(ctx: Context) {
        rec?.release(); rec = null
        File(ctx.filesDir, "offline-bn").deleteRecursively()
    }

    // মডেল নামানো (প্রায় ৩৫০ MB) — progress: 0..100
    fun download(ctx: Context, progress: (Int) -> Unit) = fetch(BASE, FILES, dir(ctx), progress)

    private fun fetch(base: String, files: List<String>, folder: File, progress: (Int) -> Unit) {
        val total = LongArray(files.size)
        val done = LongArray(files.size)
        for ((i, name) in files.withIndex()) {
            val target = File(folder, name)
            val part = File(folder, "$name.part")
            val conn = URL(base + name).openConnection() as HttpURLConnection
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
