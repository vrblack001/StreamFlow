package dev.streamflow.android.utils

/**
 * Local, on-device content moderation helpers.
 *
 * IMPORTANT: "women content" and "music content" detection is metadata-based
 * (title, description and channel name). It is intentionally strict, uses
 * word-boundary aware Arabic/English matching, and errs on the side of hiding
 * borderline items, but it cannot visually inspect video frames or thumbnails
 * without an external ML service.
 */
object ContentModeration {

    private val AR_DIACRITICS = Regex("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]")
    private val WHITESPACE = Regex("\\s+")

    // ── Music ─────────────────────────────────────────────────────────────
    // Stored in normalized form (أ/إ/آ→ا, ى→ي, ة→ه, diacritics removed).
    private val MUSIC_AR = listOf(
        "موسيقي", "موسيقيه", "موسيقا", "موسيقات",
        "اغنيه", "اغاني", "اغنيات", "اغنيتين", "غناء", "غنا",
        "مغني", "مغنيه", "مغنين", "مغنيات", "مطرب", "مطربه", "مطربين", "مطربات",
        "كليب", "كليبات", "فيديو كليب", "فيديو كليبات",
        "البوم", "البومات", "حفله", "حفلات", "مهرجان", "مهرجانات",
        "ريمكس", "ريميكس", "دي جي", "كاريوكي", "توزيع موسيقي",
        "لحن", "الحان", "الحان موسيقيه", "سيمفوني", "سيمفونيه", "اوركسترا",
        "اوبرا", "بوب", "راب", "هيب هوب", "جاز", "روك", "ميتال", "ريغي",
        "بيانو", "جيتار", "قيثاره", "كمان", "عود", "ناي", "طبول", "طبل",
        "درمز", "اورغ", "اكورديون", "ساكس", "بوق", "تشيلو", "فيولينه",
        "عزف", "معزوفه", "معزوفات", "طرب", "كورال", "جوقه", "دبكه",
        "موسيقي تصويريه", "موسيقي هادئه", "موسيقي حزينه", "موسيقي حماسيه"
    )
    private val MUSIC_EN = listOf(
        "music", "musical", "musician", "musicians", "song", "songs",
        "singer", "singers", "singing", "vocalist", "vocals", "lyrics", "lyric",
        "remix", "remixed", "remixes", "album", "albums", "concert", "concerts",
        "guitar", "guitars", "piano", "violin", "drums", "drum", "rap", "hip hop",
        "hip-hop", "karaoke", "dj", "djs", "acoustic", "instrumental",
        "instrumentals", "orchestra", "orchestral", "symphony", "opera",
        "melody", "melodies", "tune", "tunes", "music video", "music videos",
        "cover song", "cover songs", "song cover", "song covers", "live music",
        "soundtrack", "soundtracks", "edm", "techno", "jazz", "blues", "rock music",
        "pop music", "metal music", "punk rock", "reggae", "choir", "sing along",
        "singalong", "a cappella", "acapella", "lofi", "lo-fi", "mtv"
    )

    // ── Women (strict metadata heuristic) ────────────────────────────────
    private val WOMEN_AR = listOf(
        "امراه", "المرا", "نساء", "نسائيه", "نسوي", "نسويه", "نسوان", "نسواني",
        "فتاه", "فتيات", "بنت", "بنات", "بنوتات", "بنوته", "صبيه", "صبايا",
        "سيده", "سيدات", "انسه", "ممثله", "ممثلات",
        "عارضه ازياء", "عارضات ازياء", "عرض ازياء", "موديل ازياء", "موديلات",
        "راقصه", "راقصات", "زوجه", "زوجات", "عروس", "عرائس", "عرايس",
        "زفاف", "زفه", "حناء عروس", "مكياج", "ميك اب", "ميكاب", "تجميل",
        "صالون تجميل", "صالون نسائي", "صالونات نسائيه",
        "صديقه", "حبيبه", "عشيقه", "مطلقه", "ارمله", "حريم", "حريمي", "ستات",
        "داعره", "عاهره", "مومس", "نسويات", "فيمينزم", "فيمينست",
        "جميلات", "حسناوات", "راقصات", "مغنيات", "ممثلات", "عارضات"
    )
    private val WOMEN_EN = listOf(
        "woman", "women", "girl", "girls", "lady", "ladies", "female", "females",
        "actress", "actresses", "bride", "brides", "wedding", "weddings",
        "wife", "wives", "girlfriend", "girlfriends", "dancer", "dancers",
        "dance", "dancing", "housewife", "housewives", "schoolgirl", "schoolgirls",
        "girly", "girlish", "womanly", "ladylike", "makeup", "make up",
        "beauty tips", "beauty tutorial", "beauty guru", "beauty vlog",
        "beauty products", "beauty salon", "beauty queen", "beauty pageant",
        "fashion model", "fashion models", "fashion show", "fashion week",
        "fashion haul", "women fashion", "ladies fashion", "womens fashion",
        "runway model", "photo shoot", "photoshoot", "makeover", "hairstyle",
        "hairstyles", "hair style", "hair styles", "nail art", "nails",
        "eyeliner", "lipstick", "cosmetics", "cosmetic", "skincare", "skin care",
        "bridal", "hijab tutorial", "hijab styles", "hijab fashion",
        "modest fashion", "abaya", "abayas", "dress up", "dressup",
        "feminism", "feminist", "feminists", "women empowerment", "girl power",
        "lesbian", "lesbians", "onlyfans", "pornstar", "camgirl", "bikini",
        "lingerie", "saree", "lehenga", "ghagra", "dupatta"
    )

    private val MUSIC_AR_REGEX = buildArabicRegex(MUSIC_AR)
    private val WOMEN_AR_REGEX = buildArabicRegex(WOMEN_AR)
    private val MUSIC_EN_REGEX = buildEnglishRegex(MUSIC_EN)
    private val WOMEN_EN_REGEX = buildEnglishRegex(WOMEN_EN)

    private val MUSIC_NEGATIONS = Regex(
        "(?:بدون|بلا|من غير|دون)\\s+موسيقي(?:ه)?\\s*(?:او\\s+الحان)?|" +
            "بدون\\s+الحان|" +
            "without\\s+music|no\\s+music|non[\\s-]?music|music[\\s-]?free|" +
            "without\\s+instruments?|no\\s+instruments?"
    )

    /** Lowercase, strip Arabic diacritics/tatweel and unify common letter variants. */
    fun normalize(input: String): String = input
        .lowercase()
        .replace(AR_DIACRITICS, "")
        .replace('أ', 'ا')
        .replace('إ', 'ا')
        .replace('آ', 'ا')
        .replace('ى', 'ي')
        .replace('ة', 'ه')
        .replace('ؤ', 'و')
        .replace('ئ', 'ي')
        .replace(WHITESPACE, " ")
        .trim()

    private fun buildArabicRegex(terms: List<String>): Regex {
        val alternatives = terms
            .map { normalize(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("|") { Regex.escape(it) }

        // Allow common Arabic proclitics (و، ف، ب، ك، ل، ال، وال، بال، لل...) only
        // as whole prefixes, and require a non-letter boundary after the term.
        // This prevents false positives such as "عودة" matching "عود" or
        // "جواز" matching "جاز".
        val prefix = "(?:وال|فال|بال|كال|لل|ال|و|ف|ب|ك|ل)?"
        return Regex("(?<![\\p{L}\\p{M}])$prefix(?:$alternatives)(?![\\p{L}\\p{M}])")
    }

    private fun buildEnglishRegex(terms: List<String>): Regex {
        val alternatives = terms
            .map { normalize(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("|") { Regex.escape(it).replace("\\ ", "\\s+") }
        return Regex("(?<![\\p{L}\\p{N}])(?:$alternatives)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    }

    private fun isMusicText(normalized: String): Boolean {
        if (normalized.isBlank()) return false
        val withoutNegations = normalized.replace(MUSIC_NEGATIONS, " ")
        return MUSIC_AR_REGEX.containsMatchIn(withoutNegations) ||
            MUSIC_EN_REGEX.containsMatchIn(withoutNegations)
    }

    private fun isWomenText(normalized: String): Boolean {
        if (normalized.isBlank()) return false
        return WOMEN_AR_REGEX.containsMatchIn(normalized) ||
            WOMEN_EN_REGEX.containsMatchIn(normalized)
    }

    fun isMusicContent(vararg parts: String?): Boolean {
        val text = normalize(parts.filterNotNull().joinToString(" "))
        return isMusicText(text)
    }

    fun isWomenContent(vararg parts: String?): Boolean {
        val text = normalize(parts.filterNotNull().joinToString(" "))
        return isWomenText(text)
    }

    fun isBlockedText(
        text: String,
        blockWomen: Boolean,
        blockMusic: Boolean
    ): Boolean {
        if (text.isBlank()) return false
        val normalized = normalize(text)
        if (blockMusic && isMusicText(normalized)) return true
        if (blockWomen && isWomenText(normalized)) return true
        return false
    }
}
