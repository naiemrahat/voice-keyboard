package com.naiem.voicekb

// ইংরেজি অক্ষরে লেখা বাংলা (বাংলিশ) → বাংলা অক্ষর। অভ্রর মতো নিয়ম, সাথে প্রচলিত শব্দের তালিকা।
object Phonetic {

    private val consonants = linkedMapOf(
        "kkh" to "ক্ষ", "ksh" to "ক্ষ", "kSh" to "ক্ষ",
        "kh" to "খ", "k" to "ক", "q" to "ক",
        "gh" to "ঘ", "g" to "গ", "Ng" to "ঙ",
        "ch" to "ছ", "c" to "চ",
        "jh" to "ঝ", "j" to "জ", "J" to "জ", "NG" to "ঞ",
        "Th" to "ঠ", "T" to "ট", "Dh" to "ঢ", "D" to "ড", "N" to "ণ",
        "th" to "থ", "t" to "ত", "dh" to "ধ", "d" to "দ", "n" to "ন",
        "ph" to "ফ", "f" to "ফ", "p" to "প",
        "bh" to "ভ", "v" to "ভ", "b" to "ব", "m" to "ম",
        "z" to "য", "Z" to "য",
        "Rh" to "ঢ়", "R" to "ড়", "r" to "র", "l" to "ল",
        "Sh" to "ষ", "sh" to "শ", "S" to "শ", "s" to "স", "h" to "হ",
        "x" to "ক্স"
    )

    // স্বাধীন রূপ, কার রূপ
    private val vowels = linkedMapOf(
        "rri" to ("ঋ" to "ৃ"),
        "OI" to ("ঐ" to "ৈ"), "oi" to ("ঐ" to "ৈ"),
        "OU" to ("ঔ" to "ৌ"), "ou" to ("ঔ" to "ৌ"),
        "ee" to ("ঈ" to "ী"), "oo" to ("ঊ" to "ূ"),
        "a" to ("আ" to "া"), "A" to ("আ" to "া"),
        "i" to ("ই" to "ি"), "I" to ("ঈ" to "ী"),
        "u" to ("উ" to "ু"), "U" to ("ঊ" to "ূ"),
        "e" to ("এ" to "ে"), "E" to ("এ" to "ে"),
        "O" to ("ও" to "ো"), "o" to ("অ" to "")
    )

    private val rafalaOk = setOf(
        "k", "kh", "g", "gh", "T", "D", "t", "th", "d", "dh", "p", "ph", "f",
        "b", "bh", "v", "sh", "S", "s", "Sh", "j"
    )

    private val conjuncts = setOf(
        "kk", "kT", "kt", "kl", "ks", "gg", "gn", "gl", "gd", "gdh", "gm",
        "cc", "cch", "jj", "jjh", "jNG", "NGc", "NGj", "TT", "DD", "NT", "ND",
        "tt", "tth", "tn", "tm", "dd", "ddh", "db", "dbh", "dm", "dg",
        "nt", "nth", "nd", "ndh", "nn", "nm", "pt", "pp", "pl", "ps",
        "bd", "bb", "bl", "mp", "mb", "mbh", "mm", "ml", "mph",
        "lk", "lg", "lp", "lt", "ld", "ll", "lm",
        "shc", "shn", "shm", "shl", "Shk", "ShT", "ShTh", "ShN", "Shp", "Shm",
        "sk", "skh", "sT", "st", "sth", "sn", "sp", "sph", "sm", "sl",
        "hn", "hm", "hl"
    )

    // প্রচলিত শব্দ: নিয়মে ভুল আসে এমন কথ্য শব্দগুলো এখানে ঠিক করা আছে।
    private val words = mapOf(
        "ami" to "আমি", "amra" to "আমরা", "amar" to "আমার", "amader" to "আমাদের", "amake" to "আমাকে",
        "tumi" to "তুমি", "tomar" to "তোমার", "tomake" to "তোমাকে", "tomra" to "তোমরা", "tomader" to "তোমাদের",
        "apni" to "আপনি", "apnar" to "আপনার", "apnake" to "আপনাকে", "apnara" to "আপনারা",
        "se" to "সে", "she" to "সে", "tar" to "তার", "take" to "তাকে", "tara" to "তারা", "tader" to "তাদের",
        "o" to "ও", "ora" to "ওরা", "or" to "ওর", "oke" to "ওকে", "oder" to "ওদের",
        "ki" to "কী", "keno" to "কেন", "kemon" to "কেমন", "kothay" to "কোথায়", "kokhon" to "কখন",
        "ke" to "কে", "kar" to "কার", "kake" to "কাকে", "koto" to "কত", "koyta" to "কয়টা", "kivabe" to "কীভাবে",
        "ha" to "হ্যাঁ", "hya" to "হ্যাঁ", "haa" to "হ্যাঁ", "na" to "না", "nai" to "নাই", "nei" to "নেই",
        "valo" to "ভালো", "bhalo" to "ভালো", "kharap" to "খারাপ", "achi" to "আছি", "ache" to "আছে",
        "acho" to "আছো", "achen" to "আছেন", "chilo" to "ছিল", "chilam" to "ছিলাম",
        "ekhon" to "এখন", "akhon" to "এখন", "ekhane" to "এখানে", "okhane" to "ওখানে", "sekhane" to "সেখানে",
        "aj" to "আজ", "ajke" to "আজকে", "kal" to "কাল", "kalke" to "কালকে", "porshu" to "পরশু",
        "ei" to "এই", "oi" to "ওই", "sei" to "সেই", "eta" to "এটা", "ota" to "ওটা", "seta" to "সেটা",
        "eto" to "এত", "oto" to "অত", "khub" to "খুব", "onek" to "অনেক", "ektu" to "একটু", "kichu" to "কিছু",
        "ar" to "আর", "o" to "ও", "kintu" to "কিন্তু", "tai" to "তাই", "tobe" to "তবে", "jodi" to "যদি",
        "jokhon" to "যখন", "tokhon" to "তখন", "jonno" to "জন্য", "theke" to "থেকে", "porjonto" to "পর্যন্ত",
        "kaj" to "কাজ", "kotha" to "কথা", "bolo" to "বলো", "bolen" to "বলেন", "bolchi" to "বলছি",
        "korbo" to "করবো", "korchi" to "করছি", "korte" to "করতে", "kore" to "করে", "koro" to "করো",
        "koren" to "করেন", "korsi" to "করছি", "korlam" to "করলাম", "korecho" to "করেছো",
        "jabo" to "যাবো", "jao" to "যাও", "jan" to "যান", "jacchi" to "যাচ্ছি", "gelam" to "গেলাম",
        "asbo" to "আসবো", "aso" to "আসো", "asen" to "আসেন", "aschi" to "আসছি", "eshe" to "এসে",
        "khabo" to "খাবো", "khaiso" to "খাইছো", "khaicho" to "খাইছো", "kheyecho" to "খেয়েছো", "khana" to "খানা",
        "dao" to "দাও", "den" to "দেন", "dibo" to "দিবো", "dite" to "দিতে", "nao" to "নাও", "nibo" to "নিবো",
        "dekho" to "দেখো", "dekhen" to "দেখেন", "dekhi" to "দেখি", "shuno" to "শুনো", "bujhlam" to "বুঝলাম",
        "bujhcho" to "বুঝছো", "thik" to "ঠিক", "thikache" to "ঠিক আছে", "accha" to "আচ্ছা", "acha" to "আচ্ছা",
        "bhai" to "ভাই", "vai" to "ভাই", "apu" to "আপু", "bon" to "বোন", "ma" to "মা", "baba" to "বাবা",
        "abba" to "আব্বা", "amma" to "আম্মা", "bondhu" to "বন্ধু", "manush" to "মানুষ",
        "bari" to "বাড়ি", "basa" to "বাসা", "taka" to "টাকা", "din" to "দিন", "rat" to "রাত", "sokal" to "সকাল",
        "bikal" to "বিকাল", "shondha" to "সন্ধ্যা", "dupur" to "দুপুর", "somoy" to "সময়",
        "bangla" to "বাংলা", "bangladesh" to "বাংলাদেশ", "dhaka" to "ঢাকা",
        "dhonnobad" to "ধন্যবাদ", "shuvo" to "শুভ", "assalamualaikum" to "আসসালামু আলাইকুম",
        "salam" to "সালাম", "inshallah" to "ইনশাআল্লাহ", "alhamdulillah" to "আলহামদুলিল্লাহ",
        "mashallah" to "মাশাআল্লাহ", "allah" to "আল্লাহ",
        "bhalobashi" to "ভালোবাসি", "valobashi" to "ভালোবাসি", "valobasi" to "ভালোবাসি",
        "sundor" to "সুন্দর", "khushi" to "খুশি", "mon" to "মন", "kosto" to "কষ্ট",
        "phone" to "ফোন", "message" to "মেসেজ", "call" to "কল", "video" to "ভিডিও"
    )

    fun dictionary(word: String): String? = words[word.lowercase()]

    // শব্দের তালিকায় থাকলে সেটা আগে, তারপর নিয়মের ফল।
    fun candidates(word: String): List<String> {
        val out = ArrayList<String>()
        dictionary(word)?.let { out.add(it) }
        val rule = convert(word)
        if (rule !in out) out.add(rule)
        return out
    }

    fun convert(input: String): String {
        val sb = StringBuilder()
        var i = 0
        var prevCons: String? = null   // আগের ব্যঞ্জনের কী (স্বর না থাকলে)
        var afterVowelOrStart = true

        while (i < input.length) {
            val ch = input[i]

            if (!ch.isLetter() && ch != '^') {
                sb.append(if (ch.isDigit()) bnDigit(ch) else ch.toString())
                prevCons = null
                afterVowelOrStart = true
                i++
                continue
            }
            if (ch == '^') {
                sb.append("ঁ"); i++; continue
            }

            // ং (ng) — শব্দের ভেতর পরে স্বর না থাকলে
            if (input.startsWith("ng", i) && !(i + 2 < input.length && isVowelStart(input, i + 2))) {
                sb.append("ং")
                prevCons = null
                afterVowelOrStart = true
                i += 2
                continue
            }

            val v = matchVowel(input, i)
            if (v != null) {
                val (key, forms) = v
                if (prevCons != null) {
                    sb.append(forms.second)
                } else if (key == "o" && !afterVowelOrStart) {
                    sb.append("ও")
                } else if (key == "o" && sb.isEmpty()) {
                    sb.append("অ")
                } else {
                    sb.append(if (key == "o") "ও" else forms.first)
                }
                prevCons = null
                afterVowelOrStart = true
                i += key.length
                continue
            }

            // য-ফলা, র-ফলা, ব-ফলা
            if (prevCons != null && (ch == 'y' || ch == 'Y')) {
                sb.append("্য"); i++; continue
            }
            if (prevCons != null && ch == 'w') {
                sb.append("্ব"); i++; continue
            }
            if (prevCons != null && ch == 'r' && prevCons in rafalaOk &&
                !(i + 1 < input.length && input[i + 1] == 'h')
            ) {
                sb.append("্র"); i++; continue
            }

            if (ch == 'w') {
                sb.append("ও"); prevCons = null; afterVowelOrStart = true; i++; continue
            }
            if (ch == 'y' || ch == 'Y') {
                sb.append("য়"); prevCons = null; afterVowelOrStart = false; i++; continue
            }

            val c = matchConsonant(input, i)
            if (c != null) {
                val (key, bn) = c
                if (prevCons != null && (prevCons + key) in conjuncts) {
                    sb.append("্")
                }
                sb.append(bn)
                prevCons = key
                afterVowelOrStart = false
                i += key.length
                continue
            }

            sb.append(ch)
            prevCons = null
            i++
        }
        return sb.toString()
    }

    private fun isVowelStart(s: String, i: Int) = matchVowel(s, i) != null

    private fun matchVowel(s: String, i: Int): Pair<String, Pair<String, String>>? {
        for ((k, v) in vowels) if (s.startsWith(k, i)) return k to v
        for ((k, v) in vowels) if (s.regionMatches(i, k, 0, k.length, ignoreCase = true) && k == k.lowercase()) return k to v
        return null
    }

    private fun matchConsonant(s: String, i: Int): Pair<String, String>? {
        for ((k, v) in consonants) if (s.startsWith(k, i)) return k to v
        val lower = s.substring(i).lowercase()
        for ((k, v) in consonants) if (k == k.lowercase() && lower.startsWith(k)) return k to v
        return null
    }

    fun bnDigit(c: Char): String = if (c in '0'..'9') "০১২৩৪৫৬৭৮৯"[c - '0'].toString() else c.toString()
}
