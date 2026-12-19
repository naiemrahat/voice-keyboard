package com.naiem.voicekb

// "পরিষ্কার" মোড (অফলাইন ও Groq-এর জন্য নিয়ম দিয়ে): শুধু আ/উম জাতীয় শব্দ আর ভুল করে
// পরপর দুইবার বলা শব্দ বাদ দেয়। আঞ্চলিক শব্দ বা বাক্যের গঠন কিছুই বদলায় না।
object Cleanup {

    private val fillers = setOf(
        "আ", "আআ", "আআআ", "আঁ", "আঁআঁ", "উম", "উমম", "উমমম", "হুম", "হুমম", "অ্যা", "অ্যাঁ", "এহ", "এমম",
        "um", "umm", "uh", "uhh", "uhm", "er", "erm", "ah", "hmm", "mm"
    )

    // ইচ্ছা করে দুইবার বলা হয় এমন শব্দ — এগুলো কখনো বাদ যাবে না
    private val keepDoubled = setOf(
        "আস্তে", "ধীরে", "জোরে", "বার", "মাঝে", "কাছে", "ঘুরে", "হেসে", "কেঁদে", "ছোট", "বড়", "নতুন",
        "ভালো", "যে", "কে", "কী", "কি", "কোথায়", "কোন", "কোনো", "দিন", "রোজ", "সাথে", "চুপ", "টুক", "ঠিক",
        "গরম", "ঠান্ডা", "লাল", "নীল", "সাদা", "কালো", "পাশে", "ভিতরে", "বাইরে", "উপরে", "নিচে", "আগে", "পরে",
        "একটু", "কম", "বেশি", "তাড়াতাড়ি", "জলদি", "হাঁটতে", "চলতে", "বলতে", "খেতে", "যেতে", "করতে",
        "very", "bye", "no", "yes", "so", "really", "go"
    )

    private fun core(w: String) = w.trim('।', ',', '?', '!', '.', ';', ':', '"', '\'').lowercase()

    fun apply(text: String): String {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        for (w in words) {
            val c = core(w)
            if (c in fillers) continue
            val prev = out.lastOrNull()?.let { core(it) }
            if (prev != null && prev == c && c !in keepDoubled) {
                // পরপর একই শব্দ: আগেরটা বাদ, পরেরটা (যতিচিহ্নসহ) রাখি
                out[out.size - 1] = w
                continue
            }
            out.add(w)
        }
        return out.joinToString(" ")
    }
}
