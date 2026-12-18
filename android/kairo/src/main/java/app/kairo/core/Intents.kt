package app.kairo.core

import app.kairo.l10n.Lang

/** Which language a message is written in, so Kairo can reply in the same one (Hinglish in, Hinglish out). */
object LangDetect {
    /** Roman-Hindi words that are not ordinary English words. One is enough to call a message Hinglish. */
    private val strong = setOf(
        "hai", "hain", "hoon", "hu", "kya", "kyu", "kyun", "kaise", "kaisa", "kaisi", "kitna", "kitne", "kitni", "kab", "kahan", "kaha", "kaun", "kaunsa", "kaunsi",
        "karo", "karna", "karni", "karke", "kar", "kr", "krna", "kro", "krke", "kiya", "kiye", "diya", "dena", "do", "de", "dedo", "lena", "lo", "le", "chahiye", "chaiye",
        "mujhe", "muje", "mera", "meri", "mere", "tera", "teri", "tum", "tumhe", "aap", "apna", "apni", "hum", "humko", "hame", "usko", "unko", "isko", "inko", "yeh", "ye", "woh", "vo", "wo",
        "nahi", "nahin", "nhi", "haan", "han", "accha", "acha", "theek", "thik", "bhai", "yaar", "abhi", "phir", "fir", "toh", "bhi", "aur", "lekin", "par", "sirf", "bas", "sab", "kuch", "koi",
        "aaj", "kal", "parso", "subah", "shaam", "raat", "roz", "har", "din", "baje", "wala", "waala", "wali", "waali", "raha", "rahi", "rahe", "gaya", "gayi", "hoga", "hogi", "tha", "thi",
        "bhejo", "bhejna", "bhej", "batao", "bata", "bataiye", "dikhao", "dikha", "samjhao", "likho", "likh", "padho", "dhundo", "dhoondo", "banao", "bana", "mangwao", "lagao", "chalo",
        "mein", "mai", "main", "hamesha", "zaroor", "jaldi", "thoda", "zyada", "jyada", "bahut", "bohot", "achha", "kaam", "baat", "paise", "kitne", "liye", "ke", "ki", "ka", "ko", "se",
    )
    /** Roman-Hindi words that are also English or names ("do", "main", "par"): they count only in pairs, never in English sentences. */
    private val ambiguous = setOf("do", "de", "par", "bas", "har", "din", "main", "mai", "ke", "ki", "ka", "ko", "se", "le", "lo", "koi", "han", "to", "me", "na", "h", "pe", "ho", "sab", "kal")
    /** Common English words that are never Roman Hindi. */
    private val englishWords = ("the a an is are was were be been am i you he she it we they my your his her our their this that these those what which who whom whose how why when where " +
        "please can could would should will shall may might must give get got tell show send make find book order buy want need know think help tips three two one four five " +
        "today tomorrow yesterday morning evening night time day week early late wake up down out about with for and or but not no yes from into over under after before " +
        "best good bad new old more less some any all every each other just only also very really much many few first last next weather news price cost list ideas way ways").split(" ").toSet()

    /** The message's language, or null when it is too short to tell (then the app setting applies). */
    fun of(text: String): Lang? {
        val t = text.trim(); if (t.isEmpty()) return null
        val letters = t.count { it.isLetter() }; if (letters == 0) return null
        val deva = t.count { it in '\u0900'..'\u097F' }
        if (deva * 2 >= letters) return Lang.Hindi
        val words = Regex("[A-Za-z']+").findAll(t.lowercase()).map { it.value.trim('\'') }.filter { it.isNotEmpty() }.toList()
        if (words.isEmpty()) return null
        val clear = words.count { it in strong && it !in ambiguous }
        val amb = words.count { it in ambiguous }
        val english = words.count { it in englishWords }
        return when {
            clear >= 2 && clear * 2 >= english -> Lang.Hinglish
            clear == 1 && english <= 2 -> Lang.Hinglish
            amb >= 2 && english == 0 -> Lang.Hinglish
            words.size <= 1 && english == 0 -> null
            else -> Lang.English
        }
    }

    fun promptName(l: Lang) = when (l) { Lang.Hinglish -> "Hinglish (Roman-script Hindi mixed with English, like the user writes)"; Lang.English -> "English"; Lang.Hindi -> "Hindi in Devanagari" }
}

/** Requests Kairo answers from what it already knows, without asking the model or the user. */
object Intents {
    private val brief = Regex("(?i)(daily\\s*brief|aaj\\s*ka\\s*brief|today'?s\\s*brief|my\\s*brief|morning\\s*brief|subah\\s*ka\\s*brief|briefing|\\bbrief\\s*(bhej|de|do|dikha|chahiye|chaiye|send|show|please|pls)|^\\s*brief\\s*[?.!]*\\s*$|दैनिक\\s*ब्रीफ|ब्रीफ)")
    /** "Daily brief bhejna", "aaj ka brief dikhao", "send my brief". Not "brief me about X" or "a brief history of". */
    fun isBrief(text: String): Boolean = brief.containsMatchIn(text) && !Regex("(?i)brief\\s+(me\\s+)?(about|on|history|summary of)\\b").containsMatchIn(text)
    /** The user wants it every day, so offering a daily time is the obvious next step. */
    fun wantsDaily(text: String) = Regex("(?i)\\b(daily|roz|rozana|har\\s*din|every\\s*day|each\\s*morning|subah)\\b|रोज़|रोज|हर दिन").containsMatchIn(text)

    private val research = Regex("(?i)\\b(research|deep\\s*dive|in[- ]depth|report|compare|comparison|vs\\.?|versus|tulna|analy[sz]e|analysis|study|survey|sources|citations?|cite|papers?|literature|market\\s*size|pros\\s*and\\s*cons|best\\s+\\w+\\s+(under|for|in))\\b|शोध|रिसर्च|तुलना")
    /** Questions that deserve a plan, many sources and citations. */
    fun isResearch(text: String) = research.containsMatchIn(text)

    private val closing = Regex("(?i)^(\\s*[-*>]*\\s*)?(would you like|do you want|want me to|shall i|should i|kya (main|mai|me)|kya aap chahenge|kya aapko|chahiye to bata|bataiye agar|batao agar|let me know if|kya main .* khol)[^\\n]*\\?\\s*$|^[^\\n]*(khol(u|oon|un|dun|du)|open (a|any|one|the|that|this)?\\s*(page|link|site|source|article))[^\\n]*\\?\\s*$")
    // A closing offer without a question mark ("Agar aap chahte hain toh main ... bata sakta hoon.") is the same thing.
    private val offer = Regex("(?i)^(\\s*[-*>]*\\s*)?(agar (aap|aapko|tum|tumhe|chaho|chahen|chahein)\\b[^\\n]*(to|toh)\\b|if you('d| would)? (like|want|prefer)\\b|let me know if|bata(o|iye|na) agar|aur (kuch|madad) chahiye)")
    /** Drops a trailing "Want me to open a page?" style question. The answer is complete without it. */
    fun stripClosingQuestion(text: String): String {
        val lines = text.trimEnd().lines().toMutableList()
        while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.size - 1)
        if (lines.size > 1 && (closing.containsMatchIn(lines.last()) || offer.containsMatchIn(lines.last()))) { lines.removeAt(lines.size - 1); while (lines.isNotEmpty() && (lines.last().isBlank() || lines.last().trim() == "---")) lines.removeAt(lines.size - 1) }
        return lines.joinToString("\n")
    }

    private val readyClaim = Regex("(?i)\\b(ready|taiyaar|taiyar|ban\\s*gay[ai]|bana\\s*di(ya|i|ye)|saved|save\\s*kar\\s*di|attached|download(ed)?\\s*(ho\\s*gay[ai]|kar\\s*di)|here'?s?\\s+(is\\s+)?(your|the)\\s+(pdf|file|doc|document)|file\\s+(is\\s+)?ready)\\b")
    private val fileWord = Regex("(?i)\\b(pdf|docx|word|file|document|doc|sheet|excel|ppt|paper|report)\\b|फ़ाइल|फाइल")
    /** The reply says a file is ready, but nothing was actually made this turn. */
    fun claimsFileReady(text: String) = readyClaim.containsMatchIn(text) && fileWord.containsMatchIn(text)
}

/**
 * Keeps only search results that are about the query. A search engine can answer a bot-looking request with unrelated
 * pages (seen on the CI emulator: bank help pages and pizza places for a solar subsidy query); those must not count as
 * sources or reach the model. A result is relevant when its title, snippet or address has at least two of the query's
 * distinctive words (one, if the query has only one). Queries without Latin words are not filtered.
 */
object Relevance {
    private val stop = setOf("the", "and", "for", "with", "how", "what", "kya", "kaise", "kitni", "kitna", "hai", "hain", "kare", "karo", "kar",
        "me", "mein", "aur", "ki", "ka", "ke", "ko", "se", "par", "pe", "about", "from", "this", "that", "are", "was", "best", "latest", "new",
        "2023", "2024", "2025", "2026", "2027", "online", "official", "website", "details", "detail", "info", "information")
    fun words(q: String): Set<String> = Regex("[a-z0-9]+").findAll(q.lowercase()).map { it.value }.filter { it.length >= 3 && it !in stop }.toSet()
    fun relevant(query: String, title: String, snippet: String, url: String): Boolean {
        val w = words(query); if (w.isEmpty()) return true
        val hay = (title + " " + snippet + " " + url).lowercase()
        val hits = w.count { hay.contains(it) }
        return hits >= minOf(2, w.size)
    }
}
