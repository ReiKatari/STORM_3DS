package com.storm3ds.emulator.sgw

import android.net.Uri
import androidx.annotation.DrawableRes
import com.storm3ds.emulator.R
import kotlinx.serialization.Serializable
import java.util.Locale

enum class SgwPlatform(
    val platformId: Int,
    val label: String,
    val linkedGroup: String = "",
    val queryApi: Boolean = true,
) {
    THREEDS(180, "Nintendo 3DS", "n3ds_family", true),
    TWO_DS(179, "Nintendo 2DS", "n3ds_family", false),
    NEW_THREEDS(519, "New Nintendo 3DS", "n3ds_family", true),
    VIRTUAL_BOY(320, "Nintendo Virtual Boy", "virtual_boy", true);

    fun matchesFilter(filterPlatform: SgwPlatform): Boolean =
        this == filterPlatform || (linkedGroup.isNotEmpty() && linkedGroup == filterPlatform.linkedGroup)

    companion object {
        fun fromPlatformId(id: Int): SgwPlatform = when (id) {
            519 -> NEW_THREEDS
            320 -> VIRTUAL_BOY
            else -> THREEDS
        }

        fun fromPlatformIdOrName(platformId: Int, platformName: String?): SgwPlatform? {
            return when (platformId) {
                180, 179 -> THREEDS
                519 -> NEW_THREEDS
                320 -> VIRTUAL_BOY
                else -> {
                    val norm = platformName?.trim().orEmpty()
                    when {
                        norm.equals("Nintendo Virtual Boy", ignoreCase = true) ||
                            norm.contains("Virtual Boy", ignoreCase = true) -> VIRTUAL_BOY
                        norm.equals("New Nintendo 3DS", ignoreCase = true) ||
                            norm.equals("New Nintendo 2DS XL", ignoreCase = true) -> NEW_THREEDS
                        norm.equals("Nintendo 3DS", ignoreCase = true) ||
                            norm.equals("Nintendo 2DS", ignoreCase = true) -> THREEDS
                        norm.contains("New", ignoreCase = true) &&
                            (norm.contains("3DS", ignoreCase = true) || norm.contains("2DS", ignoreCase = true)) -> NEW_THREEDS
                        (norm.contains("3DS", ignoreCase = true) || norm.contains("2DS", ignoreCase = true)) &&
                            !norm.contains("Android", ignoreCase = true) -> THREEDS
                        else -> null
                    }
                }
            }
        }
    }
}

enum class SgwSourceKind {
    MAIN_CATALOG,
    TRANSLATION,
}

enum class SgwEntryInstallStatus {
    NOT_INSTALLED,
    INSTALLED,
    UPDATE_AVAILABLE,
}

enum class SgwUpdateReason {
    NEWER_VERSION,
    RUSSIAN_TRANSLATION_AVAILABLE,
    TRANSLATION_UPDATE,
}

enum class SgwUpdateKind {
    CATALOG_VERSION,
    TRANSLATION_UPDATE,
    TRANSLATION_AVAILABLE,
}

enum class SgwCatalogFilter {
    ALL,
    THREEDS,
    TWO_DS,
    NEW_THREEDS,
    VIRTUAL_BOY,
    TRANSLATIONS,
    UPDATES,
}

enum class SgwQuickFilter {
    ALL,
    STORM_TEAM,
    TRANSLATIONS,
    INSTALLED,
    OTHER_TEAM,
}

enum class SgwRegionFilter(val tag: String?, val labelRes: Int?) {
    ALL(null, R.string.sgw_filter_all_regions),
    USA("USA", null),
    EUR("EUR", null),
    JPN("JPN", null),
    WW("WW", null),
    BRA("BRA", null),
    KOR("KOR", null),
}

sealed interface SgwSourceFilterOption {
    data class Quick(val filter: SgwQuickFilter) : SgwSourceFilterOption
    data class Team(val teamName: String) : SgwSourceFilterOption
}

object SgwFilterIcons {
    @DrawableRes
    fun regionIconRes(regionCode: String?): Int {
        val norm = regionCode?.trim()?.uppercase(Locale.ROOT)
        return when (norm) {
            null, "", "ALL" -> R.drawable.ic_reg_all
            "US", "USA" -> R.drawable.ic_reg_usa
            "EU", "EUR" -> R.drawable.ic_reg_eur
            "JP", "JPN" -> R.drawable.ic_reg_jpn
            "WW", "WLD", "WORLD", "WORLDWIDE" -> R.drawable.ic_reg_ww
            "BR", "BRA", "BRAZIL" -> R.drawable.ic_reg_bra
            "KR", "KOR", "KOREA" -> R.drawable.ic_reg_kor
            else -> R.drawable.ic_reg_ww
        }
    }

    @DrawableRes
    fun regionIconRes(filter: SgwRegionFilter): Int = regionIconRes(filter.tag)

    @DrawableRes
    fun sourceIconRes(quickFilter: SgwQuickFilter, teamName: String? = null): Int {
        if (!teamName.isNullOrBlank()) {
            return if (teamName.contains("STORM", ignoreCase = true)) {
                R.drawable.ic_src_storm_team
            } else {
                R.drawable.ic_src_other_team
            }
        }
        return when (quickFilter) {
            SgwQuickFilter.ALL -> R.drawable.ic_src_all
            SgwQuickFilter.STORM_TEAM -> R.drawable.ic_src_storm_team
            SgwQuickFilter.TRANSLATIONS -> R.drawable.ic_cat_translations
            SgwQuickFilter.INSTALLED -> R.drawable.ic_src_installed
            SgwQuickFilter.OTHER_TEAM -> R.drawable.ic_src_other_team
        }
    }

    @DrawableRes
    fun sourceIconRes(option: SgwSourceFilterOption): Int = when (option) {
        is SgwSourceFilterOption.Quick -> sourceIconRes(option.filter)
        is SgwSourceFilterOption.Team -> sourceIconRes(SgwQuickFilter.OTHER_TEAM, option.teamName)
    }
}

@Serializable
data class SgwDownloadVariant(
    val format: String = "",
    val fileName: String = "",
    val sizeBytes: Long = 0L,
    val downloadUrl: String = "",
)

@Serializable
data class SgwTranslationGameRef(
    val id: Int = 0,
    val title: String = "",
    val correctTitle: String? = null,
    val correctTitle2: String? = null,
    val finalTitle: String? = null,
    val serialId: String? = null,
    val codeName: String? = null,
    val cover: String? = null,
    val platformId: Int = 0,
    val platformName: String? = null,
    val version: String? = null,
    val gameVersion: String? = null,
    val regions: List<String> = emptyList(),
    val developer: String? = null,
    val publisher: String? = null,
    val franchise: String? = null,
    val releaseDate: String? = null,
    val genres: List<String> = emptyList(),
    val playersCount: String? = null,
    val description: String? = null,
    val textLangs: List<String> = emptyList(),
    val voiceLangs: List<String> = emptyList(),
    val retroachievements: Boolean = false,
)

@Serializable
data class SgwTranslationRelease(
    val id: Int = 0,
    val gameId: Int = 0,
    val platformId: Int = 0,
    val platformName: String = "",
    val version: String = "",
    val internalBuild: Int = 0,
    val gameVersion: String = "",
    val translationType: String = "",
    val progress: String = "",
    val progressPercent: Int? = null,
    val author: String = "",
    val title: String = "",
    val changelog: String = "",
    val fileUrl: String = "",
    val fileName: String = "",
    val fileSize: String = "",
    val fileSizeBytes: Long = 0L,
    val md5: String? = null,
    val crc: String? = null,
    val chdSha1: String? = null,
    val latestVersion: String? = null,
    val latestReleaseId: Int? = null,
    val downloads: Int = 0,
    val isCurrent: Boolean = true,
    val isDeleted: Boolean = false,
    val updatedAt: String = "",
    val game: SgwTranslationGameRef? = null,
)

@Serializable
data class SgwCatalogGame(
    val id: Int,
    val title: String,
    val correctTitle: String? = null,
    val correctTitle2: String? = null,
    val finalTitle: String? = null,
    val version: String? = null,
    val gameVersion: String? = null,
    val codeName: String? = null,
    val cover: String? = null,
    val size: String? = null,
    val fileSizeBytes: Long = 0L,
    val downloads: Int = 0,
    val isRecommended: Boolean = false,
    val platformId: Int = 0,
    val platformName: String = "",
    val developer: String? = null,
    val publisher: String? = null,
    val franchise: String? = null,
    val releaseDate: String? = null,
    val genres: List<String> = emptyList(),
    val playersCount: String? = null,
    val description: String? = null,
    val averageRating: Double? = null,
    val updatedAt: String? = null,
    val regions: List<String> = emptyList(),
    val textLangs: List<String> = emptyList(),
    val voiceLangs: List<String> = emptyList(),
    val retroachievements: Boolean = false,
    val serialId: String? = null,
    val fileExists: Boolean = false,
    val hasFile: Boolean = false,
    val modNames: List<String> = emptyList(),
    val translator: String? = null,
    val translationVersion: String? = null,
    val isStormTeam: Boolean = false,
    val md5: String? = null,
    val crc: String? = null,
    val chdSha1: String? = null,
    val latestVersion: String? = null,
    val latestReleaseId: Int? = null,
    val fileName: String? = null,
    val variants: List<SgwDownloadVariant> = emptyList(),
    val variantsExplicitlyEmpty: Boolean = false,
)

data class SgwStoreItem(
    val key: String,
    val gameId: Int,
    val title: String,
    val rawTitle: String = title,
    val normalizedTitle: String = SgwVersionComparator.normalizeGameTitle(title),
    val platform: SgwPlatform,
    val platformName: String = platform.label,
    val isNew3ds: Boolean = platform == SgwPlatform.NEW_THREEDS,
    val version: String = "",
    val gameVersion: String? = version.takeIf { it.isNotBlank() },
    val codeName: String = "",
    val sizeLabel: String = "",
    val fileSizeBytes: Long = 0L,
    val coverUrl: String? = null,
    val developer: String = "",
    val publisher: String = "",
    val franchise: String = "",
    val releaseDate: String = "",
    val genres: List<String> = emptyList(),
    val playersCount: String = "",
    val description: String = "",
    val averageRating: Double? = null,
    val updatedAt: String = "",
    val regions: List<String> = emptyList(),
    val textLangs: List<String> = emptyList(),
    val voiceLangs: List<String> = emptyList(),
    val hasRetroAchievements: Boolean = false,
    val serialId: String = "",
    val downloads: Int = 0,
    val isRecommended: Boolean = false,
    val catalogGame: SgwCatalogGame? = null,
    val translations: List<SgwTranslationRelease> = emptyList(),
    val sourceKind: SgwSourceKind = SgwSourceKind.MAIN_CATALOG,
    val isStandaloneTranslation: Boolean = false,
    val hasTranslation: Boolean = false,
    val isTranslationRus: Boolean = hasTranslation,
    val translator: String = "",
    val translationReleaseId: Int? = null,
    val translationVersion: String = "",
    val translationType: String = "",
    val translationProgress: Int? = null,
    val translationNotes: String = "",
    val isStormTeam: Boolean = false,
    val downloadUrls: List<String> = emptyList(),
    val md5: String? = null,
    val crc: String? = null,
    val chdSha1: String? = null,
    val fileName: String? = null,
) {
    val latestTranslation: SgwTranslationRelease?
        get() = translations.maxWithOrNull(
            compareBy<SgwTranslationRelease> { it.isCurrent }
                .thenComparator { a, b -> SgwVersionComparator.compareVersions(a.version, b.version) }
                .thenBy { it.internalBuild }
                .thenBy { it.id },
        )

    val effectiveVersion: String
        get() = translationVersion.let(SgwApiClient::stripVersionPrefix).takeIf { it.isNotBlank() }
            ?: latestTranslation?.version?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
            ?: SgwApiClient.stripVersionPrefix(version)

    val effectiveTranslationVersion: String
        get() = translationVersion.let(SgwApiClient::stripVersionPrefix).takeIf { it.isNotBlank() }
            ?: latestTranslation?.version?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
            ?: ""

    val effectiveTranslator: String
        get() = translator.takeIf { it.isNotBlank() }
            ?: latestTranslation?.author?.takeIf { it.isNotBlank() }
            ?: ""

    val hasRussian: Boolean
        get() = hasTranslation || isTranslationRus || translations.isNotEmpty() || translator.isNotBlank() ||
            textLangs.any { it.contains("RUS", ignoreCase = true) || it.contains("РУС", ignoreCase = true) }

    val canDownload: Boolean
        get() = downloadUrls.isNotEmpty() ||
            (catalogGame?.fileExists == true || catalogGame?.hasFile == true) ||
            (latestTranslation?.fileUrl?.isNotBlank() == true)
}

@Serializable
data class SgwInstalledEntry(
    val romUri: String,
    val fileName: String,
    val gameId: Int = 0,
    val translationReleaseId: Int = 0,
    val platformId: Int = SgwPlatform.THREEDS.platformId,
    val platformName: String? = null,
    val version: String = "",
    val translationVersion: String? = null,
    val regions: List<String> = emptyList(),
    val isTranslated: Boolean = false,
    val translator: String = "",
    val isStormTeam: Boolean = false,
    val md5: String? = null,
    val crc: String? = null,
    val chdSha1: String? = null,
    val serialId: String? = null,
    val title: String? = null,
    val coverUrl: String? = null,
    val installedTranslationBuild: Int = 0,
    val fileSizeBytes: Long = 0L,
    val installedAtEpochMs: Long = 0L,
) {
    val platform: SgwPlatform
        get() = SgwPlatform.fromPlatformIdOrName(platformId, platformName)
            ?: SgwPlatform.fromPlatformId(platformId)
}

typealias SgwInstalledRecord = SgwInstalledEntry

data class SgwDownloadSourceChoice(
    val id: String,
    val label: String,
    val version: String,
    val sizeLabel: String,
    val translationRelease: SgwTranslationRelease? = null,
    val isCatalogDownload: Boolean = false,
)

data class SgwGameUpdateInfo(
    val romUri: String,
    val romName: String,
    val storeItem: SgwStoreItem,
    val currentVersion: String?,
    val latestVersion: String,
    val reason: SgwUpdateReason,
    val changelog: String = "",
    val downloadChoices: List<SgwDownloadSourceChoice> = emptyList(),
) {
    val updateKind: SgwUpdateKind
        get() = when (reason) {
            SgwUpdateReason.NEWER_VERSION -> SgwUpdateKind.CATALOG_VERSION
            SgwUpdateReason.TRANSLATION_UPDATE -> SgwUpdateKind.TRANSLATION_UPDATE
            SgwUpdateReason.RUSSIAN_TRANSLATION_AVAILABLE -> SgwUpdateKind.TRANSLATION_AVAILABLE
        }
}

data class SgwDownloadProgress(
    val itemKey: String,
    val title: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val stageLabel: String,
) {
    val percent: Int
        get() = if (totalBytes > 0L) ((bytesDownloaded * 100L) / totalBytes).toInt().coerceIn(0, 100) else -1
}

data class SgwReplaceResult(
    val success: Boolean,
    val newRomUri: Uri? = null,
    val newFileName: String? = null,
    val migratedSavesCount: Int = 0,
    val migratedStatesCount: Int = 0,
    val errorMessage: String? = null,
    val httpStatusCode: Int? = null,
)
