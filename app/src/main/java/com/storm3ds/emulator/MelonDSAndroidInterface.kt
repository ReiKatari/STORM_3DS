package com.storm3ds.emulator

import com.storm3ds.emulator.common.UriFileHandler
import com.storm3ds.emulator.domain.model.VulkanDriverConfiguration
import com.storm3ds.emulator.domain.model.VulkanDriverMode
import com.storm3ds.emulator.domain.model.VulkanPipelineProfile
import com.storm3ds.emulator.nativebridge.NativeLibrary
import com.storm3ds.emulator.nativebridge.utils.GpuDriverHelper

data class GpuApiVersionInfo(
    val vulkanSupported: Boolean,
    val vulkanCurrentVersion: String?,
    val vulkanMinRequiredVersion: String = "1.1",
    val openGlCurrentVersion: String,
    val openGlMinRequiredVersion: String = "3.2",
)

data class VulkanGpuHardwareInfo(
    val deviceName: String = "",
    val vendorId: Int = 0,
    val deviceId: Int = 0,
    val apiVersion: String = "",
    val driverVersionRaw: Long = 0L,
    val driverName: String = "",
    val driverInfo: String = "",
    val isCustomDriver: Boolean = false,
)

object MelonDSAndroidInterface {
    const val RENDERER_CAP_OPENGL = 1 shl 0
    const val RENDERER_CAP_VULKAN = 1 shl 1

    @Volatile
    private var lastCustomDriver: Boolean = false
    @Volatile
    private var lastDriverName: String = "System GPU Driver"

    fun setup(uriFileHandler: UriFileHandler, vulkanDriverConfiguration: VulkanDriverConfiguration) {
        NativeCoreLoader.load()
        configureVulkanDriver(vulkanDriverConfiguration)
    }

    fun configureVulkanDriver(vulkanDriverConfiguration: VulkanDriverConfiguration) {
        NativeCoreLoader.load()
        val isCustom = vulkanDriverConfiguration.mode == VulkanDriverMode.CUSTOM &&
            !vulkanDriverConfiguration.customDriverName.isNullOrBlank()
        lastCustomDriver = isCustom
        lastDriverName = vulkanDriverConfiguration.customDriverDisplayName
            ?: vulkanDriverConfiguration.customDriverName
            ?: "System GPU Driver"
        if (isCustom) {
            NativeLibrary.initializeGpuDriver(
                vulkanDriverConfiguration.hookLibDir,
                vulkanDriverConfiguration.customDriverDir,
                vulkanDriverConfiguration.customDriverName,
                vulkanDriverConfiguration.tmpLibDir,
            )
        } else {
            GpuDriverHelper.initializeDriverParameters(null, null)
        }
    }

    fun getEmulatorGlContext(): Long = 0L

    fun getRendererCapabilities(): Int = RENDERER_CAP_OPENGL or RENDERER_CAP_VULKAN

    fun isVulkanRendererSupported(): Boolean {
        return runCatching {
            NativeCoreLoader.load()
            NativeLibrary.isVulkanSupported()
        }.getOrDefault(true)
    }

    fun canInitializeVulkanRenderer(profile: VulkanPipelineProfile): Boolean = isVulkanRendererSupported()

    fun setVulkanCompatibilityOverrides(
        disableTimelineSemaphores: Boolean,
        disableDynamicTextureIndexing: Boolean,
    ) {
        // Handled natively via SPIR-V optimizer & Vulkan backend inside libstorm3ds.so
    }

    fun getVulkanGpuInfo(): VulkanGpuHardwareInfo {
        val rawJson = runCatching {
            NativeCoreLoader.load()
            NativeLibrary.queryVulkanGpuInfoJson()
        }.getOrDefault("")
        if (rawJson.isNotBlank()) {
            val parsed = runCatching {
                val obj = org.json.JSONObject(rawJson)
                val driverNameFromNative = obj.optString("driverName", "").trim()
                val isCustomFromNative = obj.optBoolean("isCustomDriver", lastCustomDriver)
                val effectiveDriverName = when {
                    isCustomFromNative && lastDriverName.isNotBlank() && lastDriverName != "System GPU Driver" -> {
                        if (driverNameFromNative.isNotBlank() && !lastDriverName.contains(driverNameFromNative, ignoreCase = true)) {
                            "$lastDriverName ($driverNameFromNative)"
                        } else {
                            lastDriverName
                        }
                    }
                    driverNameFromNative.isNotBlank() -> driverNameFromNative
                    else -> lastDriverName
                }
                VulkanGpuHardwareInfo(
                    deviceName = obj.optString("deviceName", "").ifBlank { android.os.Build.HARDWARE },
                    vendorId = obj.optInt("vendorId", 0),
                    deviceId = obj.optInt("deviceId", 0),
                    apiVersion = obj.optString("apiVersion", "").ifBlank { "1.1" },
                    driverVersionRaw = obj.optLong("driverVersion", 0L),
                    driverName = effectiveDriverName,
                    driverInfo = obj.optString("driverInfo", ""),
                    isCustomDriver = isCustomFromNative,
                )
            }.getOrNull()
            if (parsed != null) {
                return parsed
            }
        }
        return VulkanGpuHardwareInfo(
            deviceName = android.os.Build.HARDWARE,
            apiVersion = "1.1",
            driverName = lastDriverName,
            isCustomDriver = lastCustomDriver,
        )
    }

    fun queryGpuApiVersions(context: android.content.Context): GpuApiVersionInfo {
        val pm = context.packageManager
        val actManager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val glesRaw = actManager?.deviceConfigurationInfo?.glEsVersion?.takeIf { it.isNotBlank() } ?: "3.0"
        val vulkanFeature = pm.systemAvailableFeatures?.firstOrNull {
            it.name == android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION
        }
        val vulkanSupported = vulkanFeature != null || isVulkanRendererSupported()
        val nativeVer = if (vulkanSupported) {
            runCatching { getVulkanGpuInfo().apiVersion.trim() }.getOrNull()
                ?.removePrefix("Vulkan ")
                ?.removePrefix("vulkan ")
                ?.trim()
                ?.takeIf { it.isNotBlank() && it.first().isDigit() }
        } else {
            null
        }
        val featureVer = vulkanFeature?.version?.takeIf { it > 0 }?.let { raw ->
            val major = (raw ushr 22) and 0x3FF
            val minor = (raw ushr 12) and 0x3FF
            val patch = raw and 0xFFF
            "$major.$minor.$patch"
        }
        return GpuApiVersionInfo(
            vulkanSupported = vulkanSupported,
            vulkanCurrentVersion = if (vulkanSupported) (nativeVer ?: featureVer ?: "1.1") else null,
            openGlCurrentVersion = glesRaw,
        )
    }

    fun cleanup() {
        // Native resources cleaned on NativeLibrary.stopEmulation()
    }
}
