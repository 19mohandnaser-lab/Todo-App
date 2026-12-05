package com.todoapp.app

/** Short encouraging Egyptian lines for notifications (everything except prayer times). */
object Cheer {
    private fun <T> pick(list: List<T>): T = list.random()

    /** Notification title and text for a task reminder. */
    fun task(name: String): Pair<String, String> {
        val ar = listOf(
            "يلا يا بطل 💪" to "خلّص «$name» وريّح دماغك",
            "إنت قدها 👊" to "«$name» مستنياك، يلا بينا",
            "شوية تركيز 🎯" to "وتخلّص «$name» في السريع",
            "يلا يا وحش 🔥" to "«$name» مش هتاخد منك وقت",
            "قوم كده ✨" to "ابدأ في «$name» والباقي هييجي لوحده",
            "عايزين نشطبها 📝" to "«$name»، يلا خلّصها النهارده",
            "خطوة صغيرة 👣" to "ابدأ بس في «$name» وهتلاقي نفسك خلّصت",
            "مفيش أحلى من كده 😎" to "تخلّص «$name» وتقعد مرتاح"
        )
        val en = listOf(
            "You got this 💪" to "Finish “$name” and clear your mind",
            "Let's go 🔥" to "“$name” won't take long",
            "Small step 👣" to "Just start “$name”, the rest will follow",
            "Stay focused 🎯" to "Knock out “$name” now"
        )
        return if (Lang.isArabic) pick(ar) else pick(en)
    }

    fun deadline(minutes: Int, left: Int): Pair<String, String> =
        if (Lang.isArabic) pick(listOf(
            "⌛ الديدلاين قرّب" to "فاضل $minutes دقيقة ولسه $left مهام، يلا يا بطل إنت قدها 💪",
            "⌛ آخر $minutes دقيقة" to "فاضلك $left مهام بس، شدّ حيلك وخلّصهم 🔥"
        ))
        else "⌛ Deadline is close" to "$minutes minutes left and $left tasks open. You got this 💪"

    fun appointment(title: String, time: String, special: Boolean, before: Int): Pair<String, String> =
        if (Lang.isArabic)
            (if (special) "⭐ " else "📅 ") + "معادك كمان $before دقيقة" to
                "«$title» الساعة $time، " + pick(listOf("يلا جهّز نفسك 👌", "قوم اتحرك عشان متتأخرش 🚶", "إنت جاهز 💪"))
        else (if (special) "⭐ " else "📅 ") + "In $before minutes" to "$title at $time. Get ready 👌"

    /** For the repeating encouragement when no task is waiting. */
    fun general(): Pair<String, String> =
        if (Lang.isArabic) pick(listOf(
            "💪 كمّل يا بطل" to "كل خطوة صغيرة النهارده بتقرّبك من اللي عايزه",
            "🌟 إنت ماشي صح" to "شوية تعب النهارده وراحة بكرة",
            "📚 ثانية واحدة" to "اشرب مية، خد نفس، وارجع ركّز",
            "🔥 متستسلمش" to "اللي بيكمّل هو اللي بيوصل",
            "🎯 ركّز في هدفك" to "إنت أقرب مما إنت فاكر",
            "👏 فخور بيك" to "مجهودك مش بيضيع، كمّل"
        ))
        else pick(listOf(
            "💪 Keep going" to "Every small step today counts",
            "🎯 Stay focused" to "You're closer than you think"
        ))

    fun morningTitle(): String =
        if (Lang.isArabic) pick(listOf("☀️ صباح الفل", "☀️ صباح الخير يا بطل", "☀️ يوم جديد، يلا بينا"))
        else "☀️ Good morning"
}
