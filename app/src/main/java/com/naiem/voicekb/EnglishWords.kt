package com.naiem.voicekb

import android.content.Context

// অফলাইন বাংলা মডেল ইংরেজি শব্দও বাংলা অক্ষরে লেখে। বহুল ব্যবহৃত শব্দগুলো ইংরেজিতে ফিরিয়ে আনি।
// যে শব্দের বাংলা মানেও আছে (যেমন "কম", "আই") সেগুলো ইচ্ছা করে বাদ রাখা হয়েছে।
// ব্যবহারকারী সেটআপ স্ক্রিনে নিজের শব্দ যোগ করতে পারে:  বাংলা=English
object EnglishWords {

    private val builtIn: Map<String, String> = """
        ফোন=phone মোবাইল=mobile মেসেজ=message ম্যাসেজ=message এসএমএস=SMS কল=call ভিডিও=video অডিও=audio
        ভয়েস=voice ভয়েজ=voice ফটো=photo পিকচার=picture সেলফি=selfie ক্যামেরা=camera
        অনলাইন=online অফলাইন=offline ইন্টারনেট=internet নেট=net ডাটা=data ডেটা=data ওয়াইফাই=WiFi ওয়াই-ফাই=WiFi
        অ্যাপ=app এপ=app অ্যাপস=apps এপস=apps সফটওয়্যার=software আপডেট=update ডাউনলোড=download আপলোড=upload
        ইনস্টল=install সেটিং=setting সেটিংস=settings অপশন=option বাটন=button স্ক্রিন=screen কিবোর্ড=keyboard কীবোর্ড=keyboard
        ফেসবুক=Facebook মেসেঞ্জার=Messenger হোয়াটসঅ্যাপ=WhatsApp ইউটিউব=YouTube টিকটক=TikTok ইমো=imo গুগল=Google জিমেইল=Gmail
        ইমেইল=email ইমেল=email পাসওয়ার্ড=password আইডি=ID অ্যাকাউন্ট=account একাউন্ট=account লগইন=login লিংক=link লিঙ্ক=link
        পোস্ট=post কমেন্ট=comment লাইক=like শেয়ার=share চ্যানেল=channel সাবস্ক্রাইব=subscribe পেজ=page গ্রুপ=group
        কম্পিউটার=computer ল্যাপটপ=laptop চার্জ=charge চার্জার=charger ব্যাটারি=battery সিম=SIM রিচার্জ=recharge
        অফিস=office মিটিং=meeting প্রজেক্ট=project রিপোর্ট=report ফাইল=file ডকুমেন্ট=document প্রিন্ট=print
        বিল=bill ডেলিভারি=delivery অর্ডার=order পেমেন্ট=payment ব্যাংক=bank
        টাইম=time মিনিট=minute সেকেন্ড=second প্লিজ=please সরি=sorry থ্যাংকস=thanks থ্যাঙ্কস=thanks ওকে=OK ওকেই=OK
        হ্যালো=hello বাই=bye গুড=good নাইস=nice ওয়েলকম=welcome কনগ্রাচুলেশন=congratulations
        ইউ=you ইয়েস=yes নো=no রেডি=ready চেক=check টেস্ট=test প্রবলেম=problem সলভ=solve
        ডাক্তার=doctor হাসপাতাল=hospital স্কুল=school কলেজ=college ইউনিভার্সিটি=university ক্লাস=class এক্সাম=exam
        মার্কেট=market শপিং=shopping প্রাইস=price অফার=offer ডিসকাউন্ট=discount ট্রেন=train টিকেট=ticket
    """.trimIndent().split(Regex("\\s+")).mapNotNull {
        val p = it.split("=")
        if (p.size == 2 && p[0] != p[1]) p[0] to p[1] else null
    }.toMap()

    fun userText(ctx: Context) = Prefs.getString(ctx, "my_words", "")

    private fun userMap(ctx: Context): Map<String, String> =
        userText(ctx).lines().mapNotNull {
            val p = it.split("=")
            if (p.size == 2 && p[0].isNotBlank() && p[1].isNotBlank()) p[0].trim() to p[1].trim() else null
        }.toMap()

    fun apply(ctx: Context, text: String): String {
        val map = builtIn + userMap(ctx)
        // লম্বা বাক্যাংশ আগে (যেমন "থ্যাংক ইউ")
        var out = text
        for ((bn, en) in map.entries.filter { it.key.contains(' ') }) out = out.replace(bn, en)
        return out.split(" ").joinToString(" ") { w -> map[w] ?: w }
    }
}
