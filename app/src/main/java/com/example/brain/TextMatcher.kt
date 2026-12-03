package com.example.brain

import java.util.Locale

data class SearchCommandParsed(
    val query: String,
    val targetPackage: String?
)

object TextMatcher {

    fun normalizeLatinOrBangla(input: String): String {
        return input.lowercase(Locale.ROOT)
            .filter { it.isLetterOrDigit() || it in '\u0980'..'\u09FF' }
    }

    fun containsBanglaScript(input: String): Boolean {
        return input.any { it in '\u0980'..'\u09FF' }
    }

    /**
     * Levenshtein edit distance for fuzzy voice command & app/contact matching.
     */
    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    /**
     * Word/phrase-boundary aware fuzzy matcher supporting English, Bangla Unicode, and Banglish.
     */
    fun fuzzyMatchesKeyword(text: String, keywords: List<String>, maxDistance: Int = 1): Boolean {
        val cleaned = text.lowercase(Locale.ROOT).trim().trimEnd('?', '.', '!', ' ')
        if (cleaned.isEmpty()) return false

        for (kw in keywords) {
            if (cleaned == kw) return true
            if (kw.contains(' ')) {
                val pattern = Regex("(^|\\s)" + Regex.escape(kw) + "(\\s|$)")
                if (pattern.containsMatchIn(cleaned)) return true
            }
        }

        val words = cleaned.split(Regex("[\\s,!.?]+")).filter { it.isNotBlank() }
        return keywords.any { kw ->
            words.any { word ->
                val allowed = if (kw.length >= 5) maxDistance else 0
                levenshtein(word, kw) <= allowed
            }
        }
    }

    /**
     * Maps common Bangla/Banglish phonetic app names to Latin equivalents for matching installed APKs.
     */
    private val banglaAppAliases = mapOf(
        "হোয়াটসঅ্যাপে" to "whatsapp",
        "হোয়াটসঅ্যাপে" to "whatsapp",
        "হোয়াটসঅ্যাপ" to "whatsapp",
        "হোয়াটসঅ্যাপ" to "whatsapp",
        "টেলিগ্রামে" to "telegram",
        "টেলিগ্রাম" to "telegram",
        "ইউটিউবে" to "youtube",
        "ইউটিউব" to "youtube",
        "ক্রোমে" to "chrome",
        "ক্রোম" to "chrome",
        "ক্যামেরা" to "camera",
        "সেটিংসে" to "settings",
        "সেটিংস" to "settings",
        "মেসেজে" to "messages",
        "মেসেজ" to "messages",
        "ফোন" to "phone",
        "ক্যালকুলেটর" to "calculator",
        "গ্যালারি" to "gallery",
        "স্পটিফাই" to "spotify",
        "ফেসবুকে" to "facebook",
        "ফেসবুক" to "facebook",
        "মেসেঞ্জারে" to "messenger",
        "মেসেঞ্জার" to "messenger",
        "জিমেইলে" to "gmail",
        "জিমেইল" to "gmail",
        "ম্যাপস" to "maps"
    )

    fun expandBanglaAppAlias(query: String): String {
        var result = query.lowercase(Locale.ROOT).trim()
        for ((bn, en) in banglaAppAliases) {
            if (result.contains(bn)) {
                result = result.replace(bn, en)
            }
        }
        return result
    }

    /**
     * Parses search commands across English, Bangla Unicode, and Banglish for WhatsApp, Telegram, or the active searchbar.
     * Examples:
     * - "search Ali in WhatsApp" -> SearchCommandParsed("Ali", "com.whatsapp")
     * - "telegram search 01712345678" -> SearchCommandParsed("01712345678", "org.telegram.messenger")
     * - "হোয়াটসঅ্যাপে আলি খুঁজো" -> SearchCommandParsed("আলি", "com.whatsapp")
     * - "search Rahim" -> SearchCommandParsed("Rahim", null)
     */
    fun parseSearchCommand(cleanedLower: String, rawPreserved: String): SearchCommandParsed? {
        val hasSearchSignal = listOf(
            "search", "find", "lookup", "searchbar", "search bar",
            "সার্চ", "খুঁজ", "খুজ", "খুঁজে", "খুজে", "সার্চবার"
        ).any { cleanedLower.contains(it) }
        if (!hasSearchSignal) return null

        val targetPkg = when {
            cleanedLower.contains("whatsapp") || cleanedLower.contains("হোয়াটসঅ্যাপ") || cleanedLower.contains("হোয়াটসঅ্যাপ") ->
                "com.whatsapp"
            cleanedLower.contains("telegram") || cleanedLower.contains("টেলিগ্রাম") ->
                "org.telegram.messenger"
            else -> null
        }

        var candidate = rawPreserved.trim()
        val noisePatterns = listOf(
            Regex("(?i)\\b(open\\s+whatsapp\\s+and|in\\s+whatsapp\\s+searchbar|on\\s+whatsapp\\s+searchbar|in\\s+whatsapp|on\\s+whatsapp|for\\s+whatsapp|whatsapp\\s+e|whatsapp)\\b"),
            Regex("(?i)\\b(open\\s+telegram\\s+and|in\\s+telegram\\s+searchbar|on\\s+telegram\\s+searchbar|in\\s+telegram|on\\s+telegram|for\\s+telegram|telegram\\s+e|telegram)\\b"),
            Regex("(?i)\\b(in\\s+the\\s+searchbar|in\\s+searchbar|in\\s+search\\s+bar|searchbar|search\\s+bar)\\b"),
            Regex("(?i)\\b(search\\s+contact|search\\s+number|search\\s+for|search\\s+koro|search|find\\s+contact|find|lookup|type|kor|koro|khujo)\\b"),
            Regex("হোয়াটসঅ্যাপে|হোয়াটসঅ্যাপে|হোয়াটসঅ্যাপ|হোয়াটসঅ্যাপ|টেলিগ্রামে|টেলিগ্রাম"),
            Regex("সার্চবারে|সার্চবার|সার্চ\\s*করো|সার্চ\\s*কর|সার্চ|খুঁজে\\s*বের\\s*করো|খুঁজো|খুজো|খুঁজে|খুজে|নম্বর|কন্ট্যাক্ট|লিখো|দাও|করো"),
            Regex("(?i)\\b(in|on|for|at|to|and|the|name|number|contact)\\b")
        )
        for (rx in noisePatterns) {
            candidate = rx.replace(candidate, " ")
        }
        val finalQuery = candidate.replace(Regex("\\s+"), " ").trim(' ', ',', '.', '?', '!', '-', ':')
        return if (finalQuery.isNotEmpty()) SearchCommandParsed(finalQuery, targetPkg) else null
    }
}
