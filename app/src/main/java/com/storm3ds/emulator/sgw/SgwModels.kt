package com.storm3ds.emulator.sgw

import kotlinx.serialization.Serializable

enum class SgwPlatform(val platformId: Int, val label: String) {
    THREEDS(180, "Nintendo 3DS"),
    NEW_THREEDS(519, "New Nintendo 3DS");

    companion object {
        fun fromPlatformIdOrName(platformId: Int, platformName: String?): SgwPlatform? {
            return when (platformId) {
                180 -> THREEDS
                519 -> NEW_THREEDS
                else -> {
                    val norm = platformName?.trim().orEmpty()
                    when {
                        norm.equals("New Nintendo 3DS", ignoreCase = true) -> NEW_THREEDS
                        norm.equals("Nintendo 3DS", ignoreCase = true) -> THREEDS
                        norm.contains("New", ignoreCase = true) && norm.contains("3DS", ignoreCase = true) -> NEW_THREEDS
                        norm.contains("3DS", ignoreCase = true) && !norm.contains("Android", ignoreCase = true) -> THREEDS
                        else -> null
                    }
                }
            }
        }
    }
}

@Serializable
data class SgwDownloadVariant(
    val format: String = "",
    val fileName: String = "",
    val sizeBytes: Long = 0L,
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
    val author: String = "",
    val title: String = "",
    val changelog: String = "",
    val fileUrl: String = "",
    val fileName: String = "",
    val fileSize: String = "",
    val fileSizeBytes: Long = 0L,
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
)

data class SgwStoreItem(
    val key: String,
    val gameId: Int,
    val title: String,
    val rawTitle: String,
    val platform: SgwPlatform,
    val platformName: String,
    val isNew3ds: Boolean,
    val version: String,
    val codeName: String = "",
    val sizeLabel: String,
    val fileSizeBytes: Long = 0L,
    val coverUrl: String?,
    val regions: List<String>,
    val textLangs: List<String>,
    val hasRetroAchievements: Boolean,
    val serialId: String,
    val downloads: Int,
    val isRecommended: Boolean,
    val catalogGame: SgwCatalogGame?,
    val translations: List<SgwTranslationRelease> = emptyList(),
    val isStandaloneTranslation: Boolean = false,
    val isTranslationRus: Boolean = false,
    val translator: String = "",
    val translationVersion: String = "",
    val translationType: String = "",
    val translationProgress: String = "",
    val translationNotes: String = "",
    val isStormTeam: Boolean = false,
    val downloadUrls: List<String> = emptyList(),
) {
    val latestTranslation: SgwTranslationRelease?
        get() = translations.maxWithOrNull(
            compareBy<SgwTranslationRelease> { it.isCurrent }
                .thenComparator { a, b -> SgwVersionComparator.compareVersions(a.version, b.version) }
                .thenBy { it.internalBuild }
                .thenBy { it.id },
        )

    val effectiveVersion: String
        get() = translationVersion.takeIf { it.isNotBlank() }
            ?: latestTranslation?.version?.takeIf { it.isNotBlank() }?.let { SgwVersionComparator.cleanVersionString(it) }
            ?: version

    val effectiveTranslationVersion: String
        get() = translationVersion.takeIf { it.isNotBlank() }
            ?: latestTranslation?.version?.takeIf { it.isNotBlank() }?.let { SgwVersionComparator.cleanVersionString(it) }
            ?: ""

    val effectiveTranslator: String
        get() = translator.takeIf { it.isNotBlank() }
            ?: latestTranslation?.author?.takeIf { it.isNotBlank() }
            ?: ""

    val hasRussian: Boolean
        get() = isTranslationRus || translations.isNotEmpty() || translator.isNotBlank() ||
            textLangs.any { it.contains("RUS", ignoreCase = true) || it.contains("РУС", ignoreCase = true) }

    val canDownload: Boolean
        get() = downloadUrls.isNotEmpty() ||
            (catalogGame?.fileExists == true || catalogGame?.hasFile == true) ||
            (latestTranslation?.fileUrl?.isNotBlank() == true)
}

@Serializable
data class SgwInstalledRecord(
    val romUri: String,
    val fileName: String,
    val gameId: Int = 0,
    val translationReleaseId: Int = 0,
    val installedVersion: String = "",
    val installedTranslationBuild: Int = 0,
    val platformName: String = "",
    val isRussian: Boolean = false,
    val fileSizeBytes: Long = 0L,
    val installedAtEpochMs: Long = 0L,
)

enum class SgwUpdateKind {
    CATALOG_VERSION,
    TRANSLATION_UPDATE,
    TRANSLATION_AVAILABLE,
}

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
    val currentVersion: String,
    val latestVersion: String,
    val updateKind: SgwUpdateKind,
    val changelog: String = "",
    val downloadChoices: List<SgwDownloadSourceChoice> = emptyList(),
)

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
