package com.example.brain

import java.util.Locale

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
     * Fuzzy token match supporting English, Bangla Unicode, and Banglish pronunciation drift.
     */
    fun fuzzyMatchesKeyword(text: String, keywords: List<String>, maxDistance: Int = 1): Boolean {
        val cleaned = text.lowercase(Locale.ROOT).trim()
        if (keywords.any { cleaned == it || cleaned.contains(it) }) return true
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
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
        "হোয়াটসঅ্যাপ" to "whatsapp",
        "হোয়াটসঅ্যাপ" to "whatsapp",
        "টেলিগ্রাম" to "telegram",
        "ইউটিউব" to "youtube",
        "ক্রোম" to "chrome",
        "ক্যামেরা" to "camera",
        "সেটিংস" to "settings",
        "মেসেজ" to "messages",
        "ফোন" to "phone",
        "ক্যালকুলেটর" to "calculator",
        "গ্যালারি" to "gallery",
        "স্পটিফাই" to "spotify",
        "ফেসবুক" to "facebook",
        "মেসেঞ্জার" to "messenger",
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
}
