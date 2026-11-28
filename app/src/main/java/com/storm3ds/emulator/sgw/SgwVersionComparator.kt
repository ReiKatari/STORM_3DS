package com.storm3ds.emulator.sgw

import java.text.Normalizer
import java.util.Locale

object SgwVersionComparator {

    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\u0400-\\u04FF]+")
    private val PAREN_TAG_REGEX = Regex("\\s*[\\[(]([^\\])]*)[\\])]")
    private val EXTENSION_REGEX = Regex("\\.(3ds|cci|cxi|cia|zcci|z3ds|3dsx|zip|7z|rar)$", RegexOption.IGNORE_CASE)
    private val VERSION_EXTRACT_REGEX = Regex(
        "(?:\\b(?:rev|ver|version|v)\\s*([0-9]+(?:\\.[0-9]+)*|[A-Za-z])|\\bv?([0-9]+\\.[0-9]+(?:\\.[0-9]+)*)\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val BUILD_EXTRACT_REGEX = Regex("\\bb(?:uild)?\\s*([0-9]+)\\b", RegexOption.IGNORE_CASE)
    private val RUS_HINT_REGEX = Regex("(?:\\[rus\\]|\\(rus\\)|\\brus\\b|\\bm\\.\\s*rus\\b|\\u0440\\u0443\\u0441|storm\\s*team)", RegexOption.IGNORE_CASE)

    fun is3dsPlatform(platformName: String?): Boolean {
        val norm = platformName?.trim().orEmpty()
        return norm.equals("Nintendo 3DS", ignoreCase = true) ||
            norm.equals("New Nintendo 3DS", ignoreCase = true) ||
            (norm.contains("3DS", ignoreCase = true) && !norm.contains("Android", ignoreCase = true))
    }

    fun normalizeGameTitle(raw: String): String {
        var text = raw.trim()
        text = EXTENSION_REGEX.replace(text, "")
        text = PAREN_TAG_REGEX.replace(text, " ")
        text = Normalizer.normalize(text, Normalizer.Form.NFKD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
        text = text.replace("&", " and ")
        text = NON_ALNUM_REGEX.replace(text, " ").trim()
        // Drop leading article "the" for cross-region comparison
        if (text.startsWith("the ") && text.length > 6) {
            text = text.removePrefix("the ").trim()
        }
        return text
    }

    fun titlesMatch(localTitle: String, localFileName: String, siteTitle: String, siteAltTitles: List<String> = emptyList()): Boolean {
        val localCandidates = listOf(
            normalizeGameTitle(localTitle),
            normalizeGameTitle(localFileName),
        ).filter { it.length >= 3 }
        if (localCandidates.isEmpty()) return false

        val siteCandidates = (listOf(siteTitle) + siteAltTitles)
            .map { normalizeGameTitle(it) }
            .filter { it.length >= 3 }
        if (siteCandidates.isEmpty()) return false

        for (localNorm in localCandidates) {
            for (siteNorm in siteCandidates) {
                if (localNorm == siteNorm) return true
                // Allow prefix match when subtitle differs slightly (e.g. Xenoblade Chronicles vs Xenoblade Chronicles 3D)
                if (localNorm.length >= 12 && siteNorm.length >= 12) {
                    val shorter = if (localNorm.length <= siteNorm.length) localNorm else siteNorm
                    val longer = if (localNorm.length > siteNorm.length) localNorm else siteNorm
                    if (longer.startsWith(shorter) && (longer.length - shorter.length) <= 6) {
                        return true
                    }
                }
            }
        }
        return false
    }

    fun hasRussianHint(fileName: String, title: String = ""): Boolean {
        return RUS_HINT_REGEX.containsMatchIn(fileName) || RUS_HINT_REGEX.containsMatchIn(title)
    }

    fun extractVersionFromFileName(fileName: String): String {
        val match = VERSION_EXTRACT_REGEX.find(fileName) ?: return ""
        val raw = (match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: match.groupValues.getOrNull(2).orEmpty()).trim()
        return cleanVersionString(raw)
    }

    fun extractBuildNumber(text: String): Int {
        val match = BUILD_EXTRACT_REGEX.find(text) ?: return 0
        return match.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
    }

    fun cleanVersionString(version: String?): String {
        val trimmed = version?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return trimmed.removePrefix("v").removePrefix("V").trim()
    }

    /**
     * Returns > 0 if [remote] is newer than [local], 0 if equal/unknown, < 0 if [local] is newer.
     */
    fun compareVersions(remote: String?, local: String?): Int {
        val rClean = cleanVersionString(remote)
        val lClean = cleanVersionString(local)
        if (rClean.isEmpty() || lClean.isEmpty()) return 0
        if (rClean.equals(lClean, ignoreCase = true)) return 0

        val rTokens = tokenizeVersion(rClean)
        val lTokens = tokenizeVersion(lClean)
        val maxLen = maxOf(rTokens.size, lTokens.size)
        for (i in 0 until maxLen) {
            val rTok = rTokens.getOrNull(i)
            val lTok = lTokens.getOrNull(i)
            if (rTok == null && lTok == null) return 0
            val rNum = rTok?.toLongOrNull()
            val lNum = lTok?.toLongOrNull()
            if (rNum != null && lNum != null) {
                if (rNum != lNum) return rNum.compareTo(lNum)
                continue
            }
            if (rNum != null && lTok == null) {
                if (rNum > 0L) return 1
                continue
            }
            if (lNum != null && rTok == null) {
                if (lNum > 0L) return -1
                continue
            }
            val rStr = rTok.orEmpty().lowercase(Locale.ROOT)
            val lStr = lTok.orEmpty().lowercase(Locale.ROOT)
            val cmp = rStr.compareTo(lStr)
            if (cmp != 0) return cmp
        }
        return 0
    }

    private fun tokenizeVersion(text: String): List<String> {
        var norm = text.lowercase(Locale.ROOT)
            .replace("rev", "")
            .replace("revision", "")
            .replace("build", ".")
            .trim()
        if (norm.length == 1 && norm[0] in 'a'..'z') {
            return listOf(((norm[0] - 'a') + 1).toString())
        }
        val tokens = mutableListOf<String>()
        val cur = StringBuilder()
        var curIsDigit: Boolean? = null
        for (ch in norm) {
            when {
                ch.isDigit() -> {
                    if (curIsDigit == false && cur.isNotEmpty()) {
                        tokens.add(cur.toString())
                        cur.clear()
                    }
                    curIsDigit = true
                    cur.append(ch)
                }
                ch in 'a'..'z' -> {
                    if (curIsDigit == true && cur.isNotEmpty()) {
                        tokens.add(cur.toString())
                        cur.clear()
                    }
                    curIsDigit = false
                    cur.append(ch)
                }
                else -> {
                    if (cur.isNotEmpty()) {
                        tokens.add(cur.toString())
                        cur.clear()
                    }
                    curIsDigit = null
                }
            }
        }
        if (cur.isNotEmpty()) {
            tokens.add(cur.toString())
        }
        return tokens
    }
}
