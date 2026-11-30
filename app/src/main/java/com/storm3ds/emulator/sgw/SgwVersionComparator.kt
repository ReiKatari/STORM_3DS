package com.storm3ds.emulator.sgw

import java.text.Normalizer
import java.util.Locale

object SgwVersionComparator {

    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")
    private val PAREN_OR_BRACKET = Regex("""\([^)]*\)|\[[^\]]*]""")
    private val EXTENSION_REGEX = Regex(
        """\.(3ds|cci|cxi|app|cia|3dsx|elf|axf|z3ds|zcci|zcxi|zcia|z3dsx|bcci|bcxi|bcia|zip|7z|rar)$""",
        RegexOption.IGNORE_CASE,
    )
    private val EXPLICIT_VERSION_STRIP_REGEX = Regex(
        """(?i)(?:^|[\s._\-\[\(])(?:v|ver|version|rev|build)[\s._-]*(?:\d+(?:\.\d+)*|[A-Za-z])(?=$|[\s._\-\]\)])"""
    )
    private val TRANSLATION_VERSION_REGEX = Regex(
        """(?i)(?:^|[\s._\-\[\(])(?:rus|ru|russian|rusub|m\.?\s*rus|перевод|русификатор|рус|storm[\s._-]*team)(?:\s*[\]\)]\s*[\(\[]?)?[\s._-]*(?:v|ver|rev)?[\s._-]*(\d+\.\d+(?:\.\d+)*)(?:$|[\s._\-\]\)])"""
    )
    private val EXTRACT_EXPLICIT_VERSION_REGEX = Regex(
        """(?i)(?:^|[\s._\-\[\(])(?:v|ver|version|rev)[\s._-]*(\d+(?:\.\d+)*|[A-Za-z])(?:$|[\s._\-\]\)])"""
    )
    private val PAREN_BRACKET_DOTTED_VERSION_REGEX = Regex("""[\(\[]\s*(\d+\.\d+(?:\.\d+)*)\s*[\)\]]""")
    private val EXTRACT_DOTTED_VERSION_REGEX = Regex("""(?:^|[\s._\-\[\(])(\d+\.\d+(?:\.\d+)*)(?:$|[\s._\-\]\)])""")
    private val BUILD_EXTRACT_REGEX = Regex("""\bb(?:uild)?\s*([0-9]+)\b""", RegexOption.IGNORE_CASE)
    private val TRANSLATION_TAG_REGEX = Regex(
        """(?i)(?:^|[\s._\-\[\(\{+,/])(?:rus|ru|russian|rusub|m\.?\s*rus|перевод|русификатор|рус|storm[\s._-]*team)(?:$|[\s._\-\]\)\}+,/])"""
    )
    private val CYRILLIC_REGEX = Regex("""[\u0400-\u04FF]""")
    private val SERIAL_3DS_PRODUCT_REGEX = Regex("""(?:CTR|KTR)-[A-Z0-9]{1,2}-([A-Z0-9]{4})""", RegexOption.IGNORE_CASE)

    fun is3dsPlatform(platformName: String?): Boolean {
        val norm = platformName?.trim().orEmpty()
        return norm.equals("Nintendo 3DS", ignoreCase = true) ||
            norm.equals("New Nintendo 3DS", ignoreCase = true) ||
            (norm.contains("3DS", ignoreCase = true) && !norm.contains("Android", ignoreCase = true))
    }

    fun normalizeGameTitle(raw: String): String {
        var text = raw.trim()
        text = EXTENSION_REGEX.replace(text, "")
        text = PAREN_OR_BRACKET.replace(text, " ")
        text = EXPLICIT_VERSION_STRIP_REGEX.replace(text, " ")
        text = Normalizer.normalize(text, Normalizer.Form.NFKD)
            .replace(Regex("""\p{M}+"""), "")
            .lowercase(Locale.ROOT)
        text = text.replace("&", " and ")
        text = NON_ALNUM_REGEX.replace(text, " ").trim()
        if (text.startsWith("the ") && text.length > 6) {
            text = text.removePrefix("the ").trim()
        }
        return text
    }

    fun titlesMatch(
        localTitle: String,
        localFileName: String,
        siteTitle: String,
        siteAltTitles: List<String> = emptyList(),
    ): Boolean {
        val localCandidates = listOf(
            normalizeGameTitle(localTitle),
            normalizeGameTitle(localFileName),
        ).filter { it.length >= 2 }
        if (localCandidates.isEmpty()) return false

        val siteCandidates = (listOf(siteTitle) + siteAltTitles)
            .map { normalizeGameTitle(it) }
            .filter { it.length >= 2 }
        if (siteCandidates.isEmpty()) return false

        for (localNorm in localCandidates) {
            for (siteNorm in siteCandidates) {
                if (localNorm == siteNorm) return true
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

    fun hasTranslationMarker(rawName: String): Boolean {
        return TRANSLATION_TAG_REGEX.containsMatchIn(rawName) || CYRILLIC_REGEX.containsMatchIn(rawName)
    }

    fun hasStormTeamMarker(rawName: String?): Boolean {
        if (rawName.isNullOrBlank()) return false
        val lower = rawName.lowercase(Locale.ROOT)
        return "storm team" in lower || "storm_team" in lower || "storm-team" in lower || "stormteam" in lower
    }

    fun hasRussianHint(fileName: String, title: String = ""): Boolean {
        return hasTranslationMarker(fileName) || hasTranslationMarker(title)
    }

    fun extractVersion(rawNameOrTitle: String): String? {
        if (rawNameOrTitle.isBlank()) return null
        val m = TRANSLATION_VERSION_REGEX.find(rawNameOrTitle)
            ?: EXTRACT_EXPLICIT_VERSION_REGEX.find(rawNameOrTitle)
            ?: PAREN_BRACKET_DOTTED_VERSION_REGEX.find(rawNameOrTitle)
            ?: EXTRACT_DOTTED_VERSION_REGEX.find(rawNameOrTitle)
        val raw = m?.groupValues?.getOrNull(1)?.trim() ?: return null
        val cleaned = cleanVersionString(raw)
        return cleaned.takeIf { it.isNotBlank() }
    }

    fun extractVersionFromFileName(fileName: String): String {
        return extractVersion(fileName).orEmpty()
    }

    fun extractBuildNumber(text: String): Int {
        val match = BUILD_EXTRACT_REGEX.find(text) ?: return 0
        return match.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
    }

    fun cleanVersionString(version: String?): String {
        val trimmed = version?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return trimmed.replaceFirst(Regex("""^[vV]+\s*"""), "").trim()
    }

    fun effectiveVersion(entry: SgwStoreItem): String {
        return entry.effectiveVersion
    }

    fun extractRegionsFromRom(gameCode: String, fileName: String, name: String): Set<String> {
        val out = LinkedHashSet<String>()
        for (source in listOf(fileName, name)) {
            if (source.isBlank()) continue
            for (match in PAREN_OR_BRACKET.findAll(source)) {
                val inner = match.value
                for (token in Regex("""[A-Za-z]+""").findAll(inner).map { it.value.uppercase(Locale.ROOT) }) {
                    when (token) {
                        "US", "USA", "U" -> out.add("US")
                        "EU", "EUR", "EUROPE", "E" -> out.add("EU")
                        "JP", "JPN", "JAPAN", "J" -> out.add("JP")
                        "WW", "WORLD", "W" -> out.add("WW")
                        "KR", "KOR", "KOREA" -> out.add("KR")
                        "CN", "CHN", "CHINA" -> out.add("CN")
                        "AU", "AUS", "AUSTRALIA" -> out.add("AU")
                        "DE", "DEU", "GER", "GERMANY" -> out.add("DE")
                        "FR", "FRA", "FRANCE" -> out.add("FR")
                        "IT", "ITA", "ITALY" -> out.add("IT")
                        "ES", "ESP", "SPAIN" -> out.add("ES")
                        "RUSSIA" -> out.add("RU")
                    }
                }
            }
        }
        val cleanCode = gameCode.trim().uppercase(Locale.ROOT)
        val fourChar = SERIAL_3DS_PRODUCT_REGEX.find(cleanCode)?.groupValues?.getOrNull(1)
            ?: cleanCode.takeIf { it.length == 4 }
        if (fourChar != null && fourChar.length == 4) {
            when (fourChar[3]) {
                'E' -> out.add("US")
                'P', 'D', 'F', 'I', 'S', 'U', 'X', 'Y', 'H', 'V', 'Z' -> out.add("EU")
                'J' -> out.add("JP")
                'K' -> out.add("KR")
                'C' -> out.add("CN")
                'W' -> out.add("WW")
            }
        }
        return out
    }

    fun normalizeRegionTag(raw: String): String? {
        val u = raw.trim().uppercase(Locale.ROOT)
        return when {
            u == "US" || u == "USA" || u == "U" || "USA" in u -> "US"
            u == "EU" || u == "EUR" || u == "EUROPE" || u == "E" || "EUROPE" in u -> "EU"
            u == "JP" || u == "JPN" || u == "JAPAN" || u == "J" || "JAPAN" in u -> "JP"
            u == "WW" || u == "WORLD" || u == "W" || "WORLD" in u -> "WW"
            u == "RU" || u == "RUS" || u == "RUSSIA" || "RUSSIA" in u -> "RU"
            u == "KR" || u == "KOR" || u == "KOREA" || "KOREA" in u -> "KR"
            u == "CN" || u == "CHN" || u == "CHINA" || "CHINA" in u -> "CN"
            u == "AU" || u == "AUS" || u == "AUSTRALIA" || "AUSTRALIA" in u -> "AU"
            u == "DE" || u == "DEU" || u == "GER" || u == "GERMANY" || "GERMANY" in u -> "DE"
            u == "FR" || u == "FRA" || u == "FRANCE" || "FRANCE" in u -> "FR"
            u == "IT" || u == "ITA" || u == "ITALY" || "ITALY" in u -> "IT"
            u == "ES" || u == "ESP" || u == "SPAIN" || "SPAIN" in u -> "ES"
            else -> null
        }
    }

    /**
     * Standard comparator semantics: returns < 0 if [a] < [b], 0 if equal, > 0 if [a] > [b].
     */
    fun compareVersions(a: String?, b: String?): Int {
        val aClean = cleanVersionString(a)
        val bClean = cleanVersionString(b)
        val aParts = parseVersionParts(aClean)
        val bParts = parseVersionParts(bClean)

        if (aParts.isEmpty() && bParts.isEmpty()) {
            if (aClean.isEmpty() && bClean.isEmpty()) return 0
            if (aClean.isEmpty()) return -1
            if (bClean.isEmpty()) return 1
            return aClean.lowercase(Locale.ROOT).compareTo(bClean.lowercase(Locale.ROOT))
        }
        if (aParts.isEmpty()) return -1
        if (bParts.isEmpty()) return 1

        val len = maxOf(aParts.size, bParts.size)
        for (i in 0 until len) {
            val av = aParts.getOrElse(i) { 0 }
            val bv = bParts.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun isRemoteNewer(localVer: String?, remoteVer: String?): Boolean {
        if (parseVersionParts(remoteVer).isEmpty()) return false
        if (localVer.isNullOrBlank()) {
            return compareVersions("1.0", remoteVer) < 0
        }
        return compareVersions(localVer, remoteVer) < 0
    }

    private fun parseVersionParts(ver: String?): List<Int> {
        if (ver.isNullOrBlank()) return emptyList()
        val clean = cleanVersionString(ver)
        val digits = Regex("""\d+""").findAll(clean).mapNotNull { it.value.toIntOrNull() }.toList()
        if (digits.isNotEmpty()) return digits
        val norm = clean.lowercase(Locale.ROOT).removePrefix("rev").removePrefix("revision").trim()
        if (norm.length == 1 && norm[0] in 'a'..'z') {
            return listOf((norm[0] - 'a') + 1)
        }
        return emptyList()
    }
}
