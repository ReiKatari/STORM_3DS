package com.storm3ds.emulator.common.device

import android.content.SharedPreferences

object StormCompilerProfile {
    const val PREF_KEY = "3ds_jit_mode"

    const val AUTO = "auto"
    const val COMPATIBILITY = "compatibility"
    const val BALANCED = "balanced"
    const val PERFORMANCE = "performance"
    const val ULTRA = "ultra"

    val ALL_KEYS = listOf(AUTO, COMPATIBILITY, BALANCED, PERFORMANCE, ULTRA)

    fun labelResFor(rawProfile: String?): Int = when (normalize(rawProfile)) {
        AUTO -> com.storm3ds.emulator.R.string.storm_compiler_mode_auto
        COMPATIBILITY -> com.storm3ds.emulator.R.string.storm_compiler_mode_compatibility
        BALANCED -> com.storm3ds.emulator.R.string.storm_compiler_mode_balanced
        PERFORMANCE -> com.storm3ds.emulator.R.string.storm_compiler_mode_performance
        else -> com.storm3ds.emulator.R.string.storm_compiler_mode_ultra
    }

    data class ResolvedCompilerConfig(
        val profileKey: String,
        val effectiveKey: String,
        val nativeJitMode: Int,
        val adaptiveCacheMb: Int,
        val forceAsyncShaders: Boolean?,
        val forceDiskShaderCache: Boolean,
    )

    fun normalize(raw: String?): String = when (raw?.trim()?.lowercase()) {
        AUTO, "adaptive", "4" -> AUTO
        COMPATIBILITY, "0", "accurate", "safe" -> COMPATIBILITY
        BALANCED, "1", "fast" -> BALANCED
        PERFORMANCE, "2", "turbo" -> PERFORMANCE
        ULTRA, "3", "max", "maximum", "storm_compiler" -> ULTRA
        else -> AUTO
    }

    fun migratePreferenceIfNeeded(prefs: SharedPreferences): String {
        val raw = prefs.getString(PREF_KEY, null)
        val normalized = normalize(raw)
        if (raw != normalized) {
            prefs.edit().putString(PREF_KEY, normalized).apply()
        }
        return normalized
    }

    fun resolve(
        rawProfile: String?,
        deviceProfile: DevicePerformanceProfiler.DeviceProfile,
    ): ResolvedCompilerConfig {
        val profileKey = normalize(rawProfile)
        val effectiveKey = if (profileKey == AUTO) {
            when (deviceProfile.tier) {
                DevicePerformanceProfiler.DeviceTier.FLAGSHIP,
                DevicePerformanceProfiler.DeviceTier.HIGH_END -> ULTRA
                DevicePerformanceProfiler.DeviceTier.MID_RANGE -> BALANCED
                DevicePerformanceProfiler.DeviceTier.LEGACY_LOW -> PERFORMANCE
            }
        } else {
            profileKey
        }

        return when (effectiveKey) {
            COMPATIBILITY -> ResolvedCompilerConfig(
                profileKey = profileKey,
                effectiveKey = COMPATIBILITY,
                nativeJitMode = 0,
                adaptiveCacheMb = if (deviceProfile.totalRamMb <= 3500) 48 else 64,
                forceAsyncShaders = null,
                forceDiskShaderCache = true,
            )
            BALANCED -> ResolvedCompilerConfig(
                profileKey = profileKey,
                effectiveKey = BALANCED,
                nativeJitMode = 1,
                adaptiveCacheMb = (deviceProfile.recommendedDynarmicCacheMb * 3 / 4).coerceIn(64, 128),
                forceAsyncShaders = null,
                forceDiskShaderCache = true,
            )
            PERFORMANCE -> ResolvedCompilerConfig(
                profileKey = profileKey,
                effectiveKey = PERFORMANCE,
                nativeJitMode = 2,
                adaptiveCacheMb = if (deviceProfile.isLegacyOrLowEnd) 64 else deviceProfile.recommendedDynarmicCacheMb.coerceIn(64, 128),
                forceAsyncShaders = null,
                forceDiskShaderCache = true,
            )
            else -> ResolvedCompilerConfig(
                profileKey = profileKey,
                effectiveKey = ULTRA,
                nativeJitMode = 3,
                adaptiveCacheMb = maxOf(deviceProfile.recommendedDynarmicCacheMb, 128).coerceIn(128, 256),
                forceAsyncShaders = null,
                forceDiskShaderCache = true,
            )
        }
    }
}
