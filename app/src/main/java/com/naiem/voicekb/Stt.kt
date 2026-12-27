package com.naiem.voicekb

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlin.math.abs

// কথা → লেখা। দুইটা সার্ভিস: Google Gemini (AI Studio-র ফ্রি key) আর Groq Whisper (ফ্রি key)।
// সব ত্রুটি বাংলায় IllegalStateException হিসেবে আসে।
object Stt {

    const val SAMPLE_RATE = 16000

    @Volatile var cleanMode = false

    // "পরিষ্কার" মোডে শুধু এই নিয়মগুলো যোগ হয় — কথার ধরন বা আঞ্চলিক শব্দ বদলানো নিষেধ
    private const val CLEAN_RULES =
        " CLEAN MODE (exception to verbatim, nothing else changes): remove only (1) hesitation sounds like আ, আআ, উম, হুম, um, uh; " +
            "(2) a word or short phrase that was accidentally repeated right after itself by stumbling, e.g. \"আমি যাবো যাবো কি যাবো না\" -> \"আমি যাবো কি যাবো না\"; " +
            "(3) a false start that the speaker abandoned and restarted. Keep intentional repetition such as আস্তে আস্তে, ধীরে ধীরে, মাঝে মাঝে, " +
            "and keep the speaker's regional/dialect words, word forms, word order and style exactly as spoken. Do not rephrase or correct anything else."

    // শুধু মূল বক্তার কথা: ফোনের সবচেয়ে কাছের, জোরালো, পরিষ্কার গলা। পেছনের কথা/টিভি/গান বাদ।
    private const val MAIN_SPEAKER =
        "MAIN SPEAKER ONLY: the person holding the phone is the one whose voice is closest, loudest and clearest (direct, not echoing). " +
            "Write ONLY what that main speaker says. Completely ignore and never write: other people talking in the background or nearby, " +
            "side conversations, TV, radio, videos, music, song lyrics, announcements, and voices that clearly come from far away in the room or echo. " +
            "The main speaker may talk softly or quietly; a soft voice close to the phone IS the main speaker, always write it. " +
            "If another person interrupts or talks over the main speaker, skip that person's words and keep only the main speaker's. " +
            "If the only speech is background speech, output nothing. "

    private const val PROMPT =
        "You are a strict verbatim speech-to-text transcriber, not an editor. Write down exactly the words the main speaker said, in the same order. " +
            "NEVER correct grammar, NEVER change verb forms, NEVER replace regional, dialect or informal Bangla words with standard ones " +
            "(for example if the speaker says \"খায় না\" write \"খায় না\", not \"খাস না\"; keep words like খাইছি, করতেছি, যাইতেছি, কইলাম exactly as spoken). " +
            "Do not translate, summarize, complete, rephrase, reorder or add anything. Do not make sentences sound nicer or more formal. " +
            "If a word is unclear, write what it sounds like; never guess a different word that fits the meaning better. " +
            "Bangla speech must be written in Bengali script (বাংলা অক্ষর), never in English letters. English speech must be written in English letters. " +
            "If one sentence mixes both languages, write each word in the language it was spoken in. " +
            MAIN_SPEAKER +
            "Add only light punctuation; end Bangla sentences with । and questions with ?. " +
            "Output ONLY the transcript text with no quotes, labels or explanations. If there is no clear speech from the main speaker, output nothing."

    fun wav(pcm: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        fun i32(v: Int) { out.write(v and 255); out.write((v shr 8) and 255); out.write((v shr 16) and 255); out.write((v shr 24) and 255) }
        fun i16(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
        out.write("RIFF".toByteArray()); i32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(SAMPLE_RATE); i32(SAMPLE_RATE * 2); i16(2); i16(16)
        out.write("data".toByteArray()); i32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    @Volatile var lastOffline = false
    @Volatile var translateMode = "off"   // অনুবাদ মোড (Translate.kt দেখো)

    private fun translatePrompt(mode: String) = if (mode == "en2bn")
        "You are an interpreter. Listen to the speech and output ONLY a natural, accurate Bangla translation of what the speaker said, " +
            "written in Bengali script in everyday Bangladeshi conversational style. Keep the meaning and tone; keep names as they are. " +
            "No explanations, no quotes, no original text. If there is no clear speech, output nothing. " + MAIN_SPEAKER
    else
        "You are an interpreter. Listen to the speech (mostly Bangla, may include English words) and output ONLY a natural, accurate English translation " +
            "of what the speaker said. Keep the meaning and tone (casual stays casual); keep names as they are. Drop hesitation sounds and accidental repeats. " +
            "No explanations, no quotes, no original text. If there is no clear speech, output nothing. " + MAIN_SPEAKER
    @Volatile var lastEngine = ""   // কোন সার্ভিস লিখেছে (বাটনের পাশে দেখাই)
    @Volatile private var deadline = 0L   // পুরো অনলাইন চেষ্টার শেষ সময়

    // মোড: auto = ইন্টারনেট থাকলে অনলাইন, না থাকলে অফলাইন; online; offline
    fun transcribe(ctx: Context, pcm: ByteArray): String {
        cleanMode = Prefs.getString(ctx, "clean", "1") == "1"
        translateMode = Translate.mode(ctx)
        val tr = translateMode
        val voice = normalize(trimSilence(pcm))
        if (voice.size < SAMPLE_RATE / 2) return ""   // ¼ সেকেন্ডের কম কথা
        val mode = Prefs.getString(ctx, "net", "auto")
        // অনুবাদ চালু থাকলে অফলাইনে কোন ভাষার মডেল লাগবে সেটা দিক দেখে ঠিক হয়
        val offLang = when (tr) { "bn2en" -> "bn"; "en2bn" -> "en"; else -> Prefs.getString(ctx, "offlang", "bn") }
        val offlineOk = (if (offLang == "en") OfflineStt.enReady(ctx) else OfflineStt.ready(ctx)) &&
            (tr == "off" || Translate.offlineReady(ctx) || OfflineStt.online(ctx))
        val hasKey = (if (Prefs.provider(ctx) == "groq") Prefs.groqKey(ctx) else Prefs.geminiKey(ctx)).isNotEmpty()

        fun offline(): String {
            lastOffline = true
            lastEngine = "অফলাইন"
            val t0 = if (offLang == "en") OfflineStt.transcribeEn(ctx, voice)
                else EnglishWords.apply(ctx, OfflineStt.transcribe(ctx, voice))
            val t = if (cleanMode) Cleanup.apply(t0) else t0
            if (tr == "off") return t
            lastEngine = "অফলাইন + অনুবাদ"
            return Translate.apply(ctx, t, tr)
        }

        if (mode == "offline") return offline()
        if (mode == "auto" && offlineOk && (!hasKey || !OfflineStt.online(ctx))) return offline()

        lastOffline = false
        // অডিওর দৈর্ঘ্য অনুযায়ী অনলাইনের জন্য সর্বোচ্চ সময় (১২–৩৫ সেকেন্ড), তারপর বিকল্পে যায়
        val audioSec = voice.size / 2 / SAMPLE_RATE
        deadline = System.currentTimeMillis() + (12_000L + audioSec * 400L).coerceAtMost(35_000L)
        return try {
            try {
                online(ctx, voice)
            } catch (e: IllegalStateException) {
                // Gemini ব্যস্ত/কাজ না করলে Groq key থাকলে Groq দিয়ে চেষ্টা
                val busy = e.message?.contains("সার্ভার") == true
                if (busy && Prefs.provider(ctx) != "groq" && Prefs.groqKey(ctx).isNotEmpty()) {
                    deadline = System.currentTimeMillis() + 12_000L
                    lastEngine = "Groq (Gemini ব্যস্ত ছিল)"
                    when (tr) {
                        "bn2en" -> groq(Prefs.groqKey(ctx), wav(voice), toEnglish = true).trim()
                        "en2bn" -> Translate.apply(ctx, groq(Prefs.groqKey(ctx), wav(voice)).trim(), tr)
                        else -> groq(Prefs.groqKey(ctx), wav(voice)).trim()
                    }
                } else throw e
            }
        } catch (e: Exception) {
            val netProblem = e !is IllegalStateException ||
                e.message?.let { it.contains("ইন্টারনেট") || it.contains("সময় শেষ") || it.contains("সীমা শেষ") || it.contains("সার্ভার") } == true
            if (mode == "auto" && offlineOk && netProblem) offline() else throw e
        }
    }

    private fun online(ctx: Context, voice: ByteArray): String {
        lastEngine = (if (Prefs.provider(ctx) == "groq") "Groq" else "Gemini") + (if (translateMode != "off") " + অনুবাদ" else "")
        return when (Prefs.provider(ctx)) {
            "groq" -> {
                val gk = Prefs.groqKey(ctx).ifEmpty { throw IllegalStateException("Groq key বসানো নেই। Voice Type অ্যাপ খুলে key দাও") }
                when (translateMode) {
                    "bn2en" -> groq(gk, wav(voice), toEnglish = true)
                    "en2bn" -> Translate.apply(ctx, groq(gk, wav(voice)), "en2bn")
                    else -> groq(gk, wav(voice)).let { if (cleanMode) Cleanup.apply(it) else it }
                }
            }
            else -> gemini(ctx, Prefs.geminiKey(ctx).ifEmpty { throw IllegalStateException("Gemini key বসানো নেই। Voice Type অ্যাপ খুলে key দাও") }, voice)
        }.trim().removeSurrounding("\"").trim()
    }

    // কথার আগে-পরের নীরব অংশ কেটে ফেলে (পাঠাতে কম সময় লাগে)
    fun trimSilence(pcm: ByteArray): ByteArray {
        val frame = SAMPLE_RATE / 50 * 2          // ২০ মিলিসেকেন্ড
        val n = pcm.size / frame
        if (n < 5) return pcm
        val energy = DoubleArray(n)
        for (f in 0 until n) {
            var sum = 0.0
            var i = f * frame
            while (i < f * frame + frame) {
                val s = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 255)).toShort().toInt()
                sum += (s * s).toDouble(); i += 2
            }
            energy[f] = Math.sqrt(sum / (frame / 2))
        }
        val sorted = energy.sorted()
        val noise = sorted[n / 10]
        val peak = sorted[n - 1]
        // নিচু গলার কথাও যেন বাদ না পড়ে: সর্বোচ্চ আওয়াজের ১০%-এর বেশি হলেই কথা ধরি
        val thr = minOf(maxOf(noise * 2.0, 90.0), peak * 0.15)
        var first = energy.indexOfFirst { it > thr }
        var last = energy.indexOfLast { it > thr }
        if (first < 0) return ByteArray(0)
        first = maxOf(0, first - 15)               // ৩০০ মি.সে. আগে থেকে রাখি
        last = minOf(n - 1, last + 40)              // ৮০০ মি.সে. পরে পর্যন্ত
        return pcm.copyOfRange(first * frame, (last + 1) * frame)
    }

    // কাছের (এক বিঘত দূরের) গলা: আস্তে হলেও স্পষ্ট করে জোরে করি (সর্বোচ্চ ৮ গুণ)।
    // দূরের গলা/পেছনের শব্দ (খুব নিচু মাত্রা) চাপা দিই, যাতে জোরে করার সময় সেগুলো না বাড়ে।
    fun normalize(pcm: ByteArray): ByteArray {
        val frame = SAMPLE_RATE / 50 * 2          // ২০ মি.সে.
        val nf = pcm.size / frame
        if (nf < 3) return pcm
        val rms = DoubleArray(nf)
        for (f in 0 until nf) {
            var sum = 0.0; var i = f * frame
            while (i < f * frame + frame) {
                val v = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 255)).toShort().toInt()
                sum += (v * v).toDouble(); i += 2
            }
            rms[f] = Math.sqrt(sum / (frame / 2))
        }
        val sorted = rms.sorted()
        val noise = sorted[nf / 10]
        // কাছের কথা বনাম দূরের শব্দের সীমা
        val gate = maxOf(noise * 2.0, 90.0)
        val speech = rms.filter { it > gate }.sorted()
        if (speech.isEmpty()) return pcm
        val ref = speech[(speech.size * 0.8).toInt().coerceAtMost(speech.size - 1)]   // কথার স্বাভাবিক জোর
        val gain = (3500.0 / ref).coerceIn(1.0, 8.0)
        // প্রতি ফ্রেমে কতটা রাখবো: কথা পুরো, দূরের শব্দ ২০%; কথার পরে ২৫০ মি.সে. ধরে রাখি যাতে শব্দের শেষ না কাটে
        val keep = DoubleArray(nf)
        var hold = 0
        for (f in 0 until nf) {
            if (rms[f] > gate) hold = 12 else if (hold > 0) hold--
            keep[f] = if (hold > 0) 1.0 else 0.2
        }
        // আগে থেকেও ১০০ মি.সে. খুলে রাখি (শব্দের শুরু না কাটে), আর ধীরে বদলাই যাতে ক্লিক না হয়
        for (f in nf - 1 downTo 0) if (keep[f] == 1.0) for (k in 1..5) if (f - k >= 0) keep[f - k] = 1.0
        val out = pcm.copyOf()
        var cur = keep[0]
        for (f in 0 until nf) {
            var i = f * frame
            while (i < f * frame + frame) {
                cur += (keep[f] - cur) * 0.01
                val v = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 255)).toShort().toInt()
                val o = (v * gain * cur).toInt().coerceIn(-32767, 32767)
                out[i] = (o and 255).toByte(); out[i + 1] = ((o shr 8) and 255).toByte()
                i += 2
            }
        }
        return out
    }

    // রেকর্ডিংয়ের সংক্ষিপ্ত বিবরণ (সমস্যা খুঁজতে)
    fun describe(pcm: ByteArray): String {
        val sec = pcm.size / 2.0 / SAMPLE_RATE
        var peak = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val s = abs(((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 255)).toShort().toInt())
            if (s > peak) peak = s
            i += 2
        }
        val kept = trimSilence(pcm).size / 2.0 / SAMPLE_RATE
        return String.format("রেকর্ড %.1f সে, কথা %.1f সে, আওয়াজ %d", sec, kept, peak)
    }

    // PCM → AAC (ADTS), WAV-এর প্রায় ৮ ভাগের ১ ভাগ আকার
    fun aac(pcm: ByteArray): ByteArray? {
        return try {
            val mime = android.media.MediaFormat.MIMETYPE_AUDIO_AAC
            val fmt = android.media.MediaFormat.createAudioFormat(mime, SAMPLE_RATE, 1)
            fmt.setInteger(android.media.MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            fmt.setInteger(android.media.MediaFormat.KEY_BIT_RATE, 32000)
            fmt.setInteger(android.media.MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            val codec = android.media.MediaCodec.createEncoderByType(mime)
            codec.configure(fmt, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val out = ByteArrayOutputStream()
            val info = android.media.MediaCodec.BufferInfo()
            var inPos = 0
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!
                        buf.clear()
                        val len = minOf(buf.capacity(), pcm.size - inPos)
                        val pts = (inPos / 2).toLong() * 1_000_000L / SAMPLE_RATE
                        if (len <= 0) {
                            codec.queueInputBuffer(idx, 0, 0, pts, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.put(pcm, inPos, len)
                            codec.queueInputBuffer(idx, 0, len, pts, 0)
                            inPos += len
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10000)
                if (o >= 0) {
                    val buf = codec.getOutputBuffer(o)!!
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        val data = ByteArray(info.size)
                        buf.position(info.offset); buf.get(data)
                        val len = data.size + 7
                        // ADTS হেডার: AAC-LC, 16kHz (index 8), mono
                        out.write(0xFF); out.write(0xF1)
                        out.write((1 shl 6) or (8 shl 2))
                        out.write((1 shl 6) or (len shr 11))
                        out.write((len and 0x7FF) shr 3)
                        out.write(((len and 7) shl 5) or 0x1F)
                        out.write(0xFC)
                        out.write(data)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            codec.stop(); codec.release()
            if (out.size() > 100) out.toByteArray() else null
        } catch (_: Exception) {
            null
        }
    }

    // ---------- Gemini ----------
    private fun geminiBody(parts: JSONArray, noThinking: Boolean): String {
        val gen = JSONObject().put("temperature", 0)
        if (noThinking) gen.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                if (translateMode != "off") translatePrompt(translateMode) else (PROMPT + (if (cleanMode) CLEAN_RULES else ""))))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", gen)
            .toString()
    }

    private fun gemini(ctx: Context, key: String, pcm: ByteArray): String {
        val small = aac(pcm)
        val parts = JSONArray()
            .put(JSONObject().put("text", if (translateMode == "off") "Transcribe this audio word for word, exactly as spoken. Do not rephrase."
                else "Translate what is said in this audio, as instructed."))
            .put(JSONObject().put("inline_data", JSONObject()
                .put("mime_type", if (small != null) "audio/aac" else "audio/wav")
                .put("data", Base64.encodeToString(small ?: wav(pcm), Base64.NO_WRAP))))
        return geminiCall(key, parts, fast = Prefs.getString(ctx, "speed", "normal") == "fast")
    }

    // রেকর্ডিং শুরু হলেই সার্ভারের সাথে সংযোগ খুলে রাখি, যাতে পাঠানোর সময় সেই সময়টা বাঁচে
    fun warmUp(ctx: Context) {
        if (Prefs.getString(ctx, "net", "auto") == "offline") return
        val url = if (Prefs.provider(ctx) == "groq") "https://api.groq.com/openai/v1/models"
            else "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1"
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 5000; c.readTimeout = 5000
            if (Prefs.provider(ctx) == "groq") c.setRequestProperty("Authorization", "Bearer " + Prefs.groqKey(ctx))
            else c.setRequestProperty("x-goog-api-key", Prefs.geminiKey(ctx))
            (if (c.responseCode in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() }
            // disconnect() করি না — সংযোগটা পরের অনুরোধে আবার ব্যবহার হবে
        } catch (_: Exception) {
        }
    }

    private fun geminiCall(key: String, parts: JSONArray, fast: Boolean = false): String {
        // দ্রুত মোডে হালকা মডেল আগে; না থাকলে পরেরটা
        val normal = listOf("gemini-2.5-flash" to true, "gemini-flash-latest" to false, "gemini-2.5-flash-lite" to true)
        val models = if (fast) listOf("gemini-2.5-flash-lite" to true, "gemini-flash-lite-latest" to false, "gemini-2.5-flash" to true) else normal
        var last = "মডেল পাওয়া যায়নি"
        for ((model, noThinking) in models) {
            if (deadline > 0 && System.currentTimeMillis() > deadline - 2500) break
            val body = geminiBody(parts, noThinking).toByteArray(Charsets.UTF_8)
            var code: Int
            var text: String
            while (true) {
                val r = post(
                    "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
                    mapOf("Content-Type" to "application/json", "x-goog-api-key" to key),
                    body
                )
                code = r.first; text = r.second
                // সার্ভার ব্যস্ত হলে একটু থেমে একবার আবার চেষ্টা
                // ব্যস্ত হলে অপেক্ষা না করে সাথে সাথে পরের মডেলে যাই
                break
            }
            if (code in 200..299) {
                if (model != models[0].first) lastEngine = "Gemini ($model)"
                val cands = JSONObject(text).optJSONArray("candidates") ?: return ""
                val ps = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return ""
                val sb = StringBuilder()
                for (i in 0 until ps.length()) {
                    val p = ps.getJSONObject(i)
                    if (!p.optBoolean("thought")) sb.append(p.optString("text"))
                }
                return sb.toString()
            }
            when {
                code == 400 && text.contains("API key", true) -> throw IllegalStateException("Gemini key ঠিক না। AI Studio থেকে নতুন key নাও")
                code == 401 || code == 403 -> throw IllegalStateException("Gemini key কাজ করছে না ($code)। AI Studio থেকে নতুন key নাও")
                code == 429 -> throw IllegalStateException("Gemini-র ফ্রি সীমা শেষ, একটু পরে চেষ্টা করো বা Groq বেছে নাও")
                code == 404 || code == 400 -> last = "Gemini সার্ভার $code"
                code in 500..599 -> last = "Gemini সার্ভার ব্যস্ত ($code)"
                else -> throw IllegalStateException("Gemini সার্ভার $code")
            }
        }
        throw IllegalStateException(last)
    }

    // শুধু লেখা অনুবাদ (Groq/অফলাইনের লেখার পর)
    fun geminiTranslateText(ctx: Context, text: String, mode: String): String {
        val target = if (mode == "en2bn") "Bangla (Bengali script, everyday Bangladeshi conversational style)" else "English"
        val parts = JSONArray().put(JSONObject().put("text",
            "Translate the following text into $target. Output ONLY the translation, nothing else.\n\n$text"))
        val saved = translateMode
        translateMode = "off"   // অডিওর নির্দেশনা না পাঠাই
        try {
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                .put("generationConfig", JSONObject().put("temperature", 0).put("thinkingConfig", JSONObject().put("thinkingBudget", 0)))
                .toString().toByteArray(Charsets.UTF_8)
            for (model in listOf("gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-flash-latest")) {
                val (code, resp) = post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
                    mapOf("Content-Type" to "application/json", "x-goog-api-key" to Prefs.geminiKey(ctx)), body)
                if (code in 200..299) {
                    val ps = JSONObject(resp).optJSONArray("candidates")?.getJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                    val sb = StringBuilder()
                    for (i in 0 until ps.length()) if (!ps.getJSONObject(i).optBoolean("thought")) sb.append(ps.getJSONObject(i).optString("text"))
                    if (sb.isNotBlank()) return sb.toString().trim()
                }
            }
            throw IllegalStateException("অনুবাদ সার্ভার কাজ করছে না")
        } finally {
            translateMode = saved
        }
    }

    // ---------- Groq Whisper ----------
    private fun groq(key: String, audio: ByteArray, toEnglish: Boolean = false): String {
        val boundary = "----vt" + System.currentTimeMillis()
        val body = ByteArrayOutputStream()
        fun field(name: String, value: String) {
            body.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
        }
        field("model", "whisper-large-v3")
        field("response_format", "json")
        field("temperature", "0")
        body.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\nContent-Type: audio/wav\r\n\r\n".toByteArray())
        body.write(audio)
        body.write("\r\n--$boundary--\r\n".toByteArray())

        val (code, text) = post(
            if (toEnglish) "https://api.groq.com/openai/v1/audio/translations" else "https://api.groq.com/openai/v1/audio/transcriptions",
            mapOf("Authorization" to "Bearer $key", "Content-Type" to "multipart/form-data; boundary=$boundary"),
            body.toByteArray()
        )
        if (code in 200..299) return JSONObject(text).optString("text")
        when (code) {
            401, 403 -> throw IllegalStateException("Groq key কাজ করছে না ($code)। নতুন key নাও")
            429 -> throw IllegalStateException("Groq-এর ফ্রি সীমা শেষ, একটু পরে চেষ্টা করো বা Gemini বেছে নাও")
            else -> throw IllegalStateException("Groq সার্ভার $code")
        }
    }

    // ---------- key পরীক্ষা ----------
    fun test(ctx: Context): String {
        deadline = 0L
        return if (Prefs.provider(ctx) == "groq") {
            val key = Prefs.groqKey(ctx).ifEmpty { return "❌ Groq key নেই" }
            val (code, _) = request("GET", "https://api.groq.com/openai/v1/models", mapOf("Authorization" to "Bearer $key"), null)
            if (code in 200..299) "✅ Groq key কাজ করছে" else "❌ Groq উত্তর দিল $code — key ঠিক না"
        } else {
            val key = Prefs.geminiKey(ctx).ifEmpty { return "❌ Gemini key নেই" }
            geminiCall(key, JSONArray().put(JSONObject().put("text", "Reply with just: OK")))
            "✅ Gemini key কাজ করছে"
        }
    }

    // ---------- HTTP ----------
    private fun post(url: String, headers: Map<String, String>, body: ByteArray) = request("POST", url, headers, body)

    private fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            val left = if (deadline > 0) (deadline - System.currentTimeMillis()).coerceIn(3000L, 40000L).toInt() else 40000
            conn.connectTimeout = minOf(8000, left)
            conn.readTimeout = left
            if (body != null) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val text = ((if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }) ?: ""
            return code to text
        } catch (e: UnknownHostException) {
            throw IllegalStateException("ইন্টারনেট নেই")
        } catch (e: SocketTimeoutException) {
            throw IllegalStateException("সময় শেষ — ইন্টারনেট ধীর, আবার চেষ্টা করো")
        }
    }
}
