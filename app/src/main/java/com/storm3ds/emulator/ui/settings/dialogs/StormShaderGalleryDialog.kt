package com.storm3ds.emulator.ui.settings.dialogs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader as AndroidShader
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import com.storm3ds.emulator.R
import com.storm3ds.emulator.domain.model.VideoFiltering
import com.storm3ds.emulator.domain.model.VideoRenderer
import com.storm3ds.emulator.ui.common.StormDropdownOption
import com.storm3ds.emulator.ui.common.StormPlatformDropdown
import com.storm3ds.emulator.ui.settings.RetroArchShaderDialogs
import com.storm3ds.emulator.ui.theme.LocalWatermelonColors
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.WatermelonMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ShaderGalleryItem(
    val id: String,
    val name: String,
    val group: String,
    val filteringKey: String,
    val presetPath: String?,
    val dsBuiltin: String,
    val passes: Int,
    val featured: Boolean,
    val isBuiltin: Boolean,
    val isCustom: Boolean,
)

enum class ShaderGalleryCategory(val key: String, val labelRes: Int) {
    ALL("all", R.string.shader_gallery_cat_all),
    BUILTIN("builtin", R.string.shader_gallery_cat_builtin),
    FEATURED("featured", R.string.shader_gallery_cat_featured),
    HANDHELD("handheld", R.string.shader_gallery_cat_handheld),
    CRT("crt", R.string.shader_gallery_cat_crt),
    PIXEL("pixel", R.string.shader_gallery_cat_pixel),
    UPSCALE_AA("upscale_aa", R.string.shader_gallery_cat_upscale),
    ANALOG_FX("analog_fx", R.string.shader_gallery_cat_analog),
    CUSTOM("custom", R.string.shader_gallery_cat_custom),
}

private enum class PreviewCompareMode(val labelRes: Int) {
    SPLIT(R.string.shader_gallery_mode_split),
    AFTER(R.string.shader_gallery_mode_after),
    BEFORE(R.string.shader_gallery_mode_before),
}

object StormShaderGalleryLoader {

    private val BUNDLED_ALIAS_STEMS = setOf(
        "dot",
        "lcd3x",
        "lcd3x-sharp",
        "lcd-grid-v2",
        "crt-lottes",
        "crt-lottes-fast",
        "crt-geom",
        "crt-geom-mini",
        "crt-easymode",
        "zfast-crt",
        "crt-scanlines",
        "vhs-retro",
        "sabr-v3",
        "xbrz-smooth",
        "saturn-ntsc-composite",
        "nearest",
        "bilinear",
        "scale2x",
        "fsr1-easu-rcas",
        "fsr3-temporal-rcas",
        "stock",
    )

    internal fun normalizeShaderPath(rawPath: String?): String {
        return rawPath
            ?.trim()
            ?.replace('\\', '/')
            ?.removePrefix("./")
            ?.removePrefix("internal:")
            ?.removePrefix("folder:")
            ?.trimStart('/')
            ?.lowercase()
            .orEmpty()
    }

    internal fun extractPresetStem(normalizedPath: String): String {
        val fileName = normalizedPath.substringAfterLast('/')
        return fileName
            .removeSuffix(".slangp")
            .removeSuffix(".glslp")
            .removeSuffix(".slang")
            .removeSuffix(".glsl")
    }

    internal fun resolveInitialSelectedId(
        items: List<ShaderGalleryItem>,
        initialFiltering: String,
        initialPresetPath: String?,
    ): String? {
        if (items.isEmpty()) return null
        if (initialFiltering.equals("__use_global__", ignoreCase = true)) {
            return items.firstOrNull { it.id == "__use_global__" }?.id ?: items.first().id
        }
        val normPreset = normalizeShaderPath(initialPresetPath)
        val usePresetMatch = normPreset.isNotEmpty() &&
            normPreset != "none" &&
            (initialFiltering.equals("retroarch", ignoreCase = true) || initialFiltering.isBlank())
        if (usePresetMatch) {
            val exactPresetMatch = items.firstOrNull { item ->
                val itemNorm = normalizeShaderPath(item.presetPath)
                itemNorm.isNotEmpty() && (
                    itemNorm == normPreset ||
                        normPreset.endsWith("/$itemNorm") ||
                        itemNorm.endsWith("/$normPreset")
                    )
            }
            if (exactPresetMatch != null) {
                return exactPresetMatch.id
            }
        }
        val builtinMatch = items.firstOrNull { item ->
            item.isBuiltin && item.filteringKey.equals(initialFiltering, ignoreCase = true)
        }
        return (builtinMatch ?: items.first()).id
    }

    internal fun isItemSelected(selectedItemId: String?, item: ShaderGalleryItem): Boolean {
        return !selectedItemId.isNullOrEmpty() && item.id == selectedItemId
    }

    internal fun deduplicateGalleryItems(rawItems: List<ShaderGalleryItem>): List<ShaderGalleryItem> {
        val result = ArrayList<ShaderGalleryItem>(rawItems.size)
        val seenIds = mutableSetOf<String>()
        val seenPresetKeys = mutableSetOf<String>()
        val seenBuiltinFilteringKeys = mutableSetOf<String>()

        for (item in rawItems) {
            val idKey = item.id.trim().lowercase()
            if (idKey.isEmpty() || !seenIds.add(idKey)) {
                continue
            }
            val normPreset = normalizeShaderPath(item.presetPath)
            if (normPreset.isNotEmpty() && normPreset != "none") {
                val fileName = normPreset.substringAfterLast('/')
                val stem = extractPresetStem(normPreset)
                if (!seenPresetKeys.add(normPreset)) {
                    continue
                }
                seenPresetKeys += fileName
                if (stem.isNotEmpty()) {
                    if (item.isCustom && stem in BUNDLED_ALIAS_STEMS) {
                        continue
                    }
                    seenPresetKeys += stem
                }
            }
            if (item.isBuiltin && item.filteringKey != "retroarch") {
                val fk = item.filteringKey.lowercase()
                if (!seenBuiltinFilteringKeys.add(fk)) {
                    continue
                }
            }
            result += item
        }
        return result
    }

    fun loadGalleryItems(
        context: Context,
        renderer: VideoRenderer,
        allowUseGlobal: Boolean,
        customFolderUri: Uri? = null,
    ): List<ShaderGalleryItem> {
        val items = mutableListOf<ShaderGalleryItem>()
        val seenPresetKeys = mutableSetOf<String>()
        val coveredBuiltinKeys = mutableSetOf<String>()

        fun registerSeenPreset(rawPath: String?) {
            val norm = normalizeShaderPath(rawPath)
            if (norm.isNotEmpty() && norm != "none") {
                seenPresetKeys += norm
                seenPresetKeys += norm.substringAfterLast('/')
                val stem = extractPresetStem(norm)
                if (stem.isNotEmpty()) {
                    seenPresetKeys += stem
                }
            }
        }

        if (allowUseGlobal) {
            items += ShaderGalleryItem(
                id = "__use_global__",
                name = context.getString(R.string.use_global_preference),
                group = "builtin",
                filteringKey = "__use_global__",
                presetPath = null,
                dsBuiltin = "USE_GLOBAL",
                passes = 0,
                featured = false,
                isBuiltin = true,
                isCustom = false,
            )
        }

        // 1. Built-in display filters
        val filteringOptions = context.resources.getStringArray(R.array.video_filtering_options)
        VideoFiltering.entries
            .filter { it != VideoFiltering.RETROARCH && it.isSupportedByRenderer(renderer) }
            .forEach { filtering ->
                val label = filteringOptions.getOrNull(filtering.ordinal) ?: filtering.name
                val group = when (filtering) {
                    VideoFiltering.LCD -> "handheld"
                    VideoFiltering.SCANLINES -> "crt"
                    VideoFiltering.AI_UPSCALE, VideoFiltering.FSR1, VideoFiltering.FSR3 -> "upscale_aa"
                    else -> "pixel"
                }
                val fk = filtering.name.lowercase()
                coveredBuiltinKeys += fk
                items += ShaderGalleryItem(
                    id = "builtin_$fk",
                    name = label,
                    group = group,
                    filteringKey = fk,
                    presetPath = if (filtering == VideoFiltering.NONE) "none" else null,
                    dsBuiltin = filtering.name,
                    passes = 1,
                    featured = filtering == VideoFiltering.QUILEZ || filtering == VideoFiltering.XBR2 || filtering == VideoFiltering.FSR3,
                    isBuiltin = true,
                    isCustom = false,
                )
            }

        // 2. Bundled shaders_catalog.json
        runCatching {
            val raw = context.assets.open("shaders/shaders_catalog.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id")
                val name = obj.optString("name")
                val group = obj.optString("group", obj.optString("category", "pixel"))
                val presetPath = obj.optString("presetPath")
                val fallback = obj.optString("slangpFallback")
                val dsBuiltin = obj.optString("dsBuiltin")
                val passes = obj.optInt("passes", 1)
                val featured = obj.optBoolean("featured", false)

                val effectivePreset = resolveBundledOrFallbackPath(context, presetPath, fallback)
                val targetFiltering = mapBuiltinToFiltering(dsBuiltin)
                val isBuiltinEntry = targetFiltering != "retroarch"

                registerSeenPreset(effectivePreset)
                registerSeenPreset(presetPath)
                registerSeenPreset(fallback)

                // Avoid duplicating built-in VideoFiltering items already added in step 1
                if (isBuiltinEntry && targetFiltering in coveredBuiltinKeys) {
                    continue
                }

                items += ShaderGalleryItem(
                    id = id.ifBlank { "cat_$i" },
                    name = name,
                    group = group,
                    filteringKey = if (isBuiltinEntry) targetFiltering else "retroarch",
                    presetPath = effectivePreset.ifBlank { null },
                    dsBuiltin = dsBuiltin,
                    passes = passes,
                    featured = featured,
                    isBuiltin = isBuiltinEntry,
                    isCustom = false,
                )
            }
        }

        // 3. Installed / user custom .slangp / .glslp presets not already in catalog
        val installedPresets = runCatching {
            RetroArchShaderDialogs.listInstalledPresetRelativePaths(context)
        }.getOrDefault(emptyList())
        installedPresets.forEach { rel ->
            val lower = normalizeShaderPath(rel)
            if (!(lower.endsWith(".slangp") || lower.endsWith(".glslp"))) return@forEach
            val fileName = lower.substringAfterLast('/')
            val stem = extractPresetStem(lower)
            if (lower in seenPresetKeys || fileName in seenPresetKeys || stem in seenPresetKeys || stem in BUNDLED_ALIAS_STEMS) {
                return@forEach
            }
            registerSeenPreset(lower)
            val displayName = rel.removeSuffix(".slangp").removeSuffix(".glslp")
            items += ShaderGalleryItem(
                id = "custom_$lower",
                name = displayName,
                group = guessGroupFromPath(lower),
                filteringKey = "retroarch",
                presetPath = rel,
                dsBuiltin = "",
                passes = 1,
                featured = false,
                isBuiltin = false,
                isCustom = true,
            )
        }

        // 4. SAF custom folder .slangp / .glslp presets
        if (customFolderUri != null) {
            runCatching {
                val rootDoc = DocumentFile.fromTreeUri(context, customFolderUri)
                if (rootDoc != null && rootDoc.isDirectory) {
                    collectSafPresets(rootDoc, "", 0, 3).forEach { rel ->
                        val lower = normalizeShaderPath(rel)
                        val fileName = lower.substringAfterLast('/')
                        val stem = extractPresetStem(lower)
                        if (lower !in seenPresetKeys && fileName !in seenPresetKeys && stem !in seenPresetKeys) {
                            registerSeenPreset(lower)
                            items += ShaderGalleryItem(
                                id = "saf_$lower",
                                name = rel.removeSuffix(".slangp").removeSuffix(".glslp"),
                                group = guessGroupFromPath(lower),
                                filteringKey = "retroarch",
                                presetPath = rel,
                                dsBuiltin = "",
                                passes = 1,
                                featured = false,
                                isBuiltin = false,
                                isCustom = true,
                            )
                        }
                    }
                }
            }
        }

        return deduplicateGalleryItems(items)
    }

    private fun resolveBundledOrFallbackPath(
        context: Context,
        presetPath: String,
        fallback: String,
    ): String {
        if (presetPath.isNotBlank() && RetroArchShaderDialogs.resolvePresetFilePath(context, presetPath) != null) {
            return presetPath
        }
        if (fallback.isNotBlank() && RetroArchShaderDialogs.resolvePresetFilePath(context, fallback) != null) {
            return fallback
        }
        return presetPath.ifBlank { fallback }
    }

    private fun collectSafPresets(
        dir: DocumentFile,
        prefix: String,
        depth: Int,
        maxDepth: Int,
    ): List<String> {
        if (depth > maxDepth) return emptyList()
        val out = mutableListOf<String>()
        dir.listFiles().forEach { child ->
            val name = child.name ?: return@forEach
            val rel = if (prefix.isEmpty()) name else "$prefix/$name"
            if (child.isDirectory) {
                out += collectSafPresets(child, rel, depth + 1, maxDepth)
            } else {
                val lower = name.lowercase()
                if (lower.endsWith(".slangp") || lower.endsWith(".glslp")) {
                    out += rel
                }
            }
        }
        return out
    }

    private fun guessGroupFromPath(lowerPath: String): String = when {
        lowerPath.contains("crt") || lowerPath.contains("scanline") -> "crt"
        lowerPath.contains("lcd") || lowerPath.contains("handheld") || lowerPath.contains("dot") -> "handheld"
        lowerPath.contains("xbr") || lowerPath.contains("hq") || lowerPath.contains("sabr") || lowerPath.contains("scale") -> "pixel"
        lowerPath.contains("fsr") || lowerPath.contains("fxaa") || lowerPath.contains("smaa") || lowerPath.contains("sharp") -> "upscale_aa"
        lowerPath.contains("ntsc") || lowerPath.contains("vhs") || lowerPath.contains("color") -> "analog_fx"
        else -> "custom"
    }

    private fun mapBuiltinToFiltering(dsBuiltin: String): String = when (dsBuiltin.uppercase()) {
        "NONE" -> "none"
        "LINEAR" -> "linear"
        "QUILEZ" -> "quilez"
        "XBR2" -> "xbr2"
        "HQ2X" -> "hq2x"
        "HQ4X" -> "hq4x"
        "LCD" -> "lcd"
        "SCANLINES" -> "scanlines"
        "SCALE2X" -> "scale2x"
        "AI_UPSCALE" -> "ai_upscale"
        "FSR1" -> "fsr1"
        "FSR3" -> "fsr3"
        else -> "retroarch"
    }
}

private object ShaderPreviewProcessor {

    private const val PREVIEW_W = 360
    private const val PREVIEW_H = 200

    fun createSampleScene(): Bitmap {
        val bmp = Bitmap.createBitmap(PREVIEW_W, PREVIEW_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Sky gradient
        p.shader = LinearGradient(
            0f, 0f, 0f, PREVIEW_H * 0.68f,
            intArrayOf(0xFF0E2954.toInt(), 0xFF1F6E8C.toInt(), 0xFF84A7A1.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            AndroidShader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, PREVIEW_W.toFloat(), PREVIEW_H * 0.68f, p)
        p.shader = null

        // Sun / glowing orb
        p.color = 0xFFFFD166.toInt()
        c.drawCircle(282f, 44f, 20f, p)
        p.color = 0x55FFD166
        c.drawCircle(282f, 44f, 30f, p)

        // Pixelated mountains (hard edges to show xBRZ / CRT / Sharp effects clearly)
        p.isAntiAlias = false
        p.color = 0xFF2B4162.toInt()
        val mtnX = intArrayOf(0, 48, 96, 152, 224, 290, 360)
        val mtnH = intArrayOf(120, 74, 108, 60, 114, 78, 126)
        for (x in 0 until PREVIEW_W step 4) {
            var seg = 0
            while (seg < mtnX.size - 2 && x > mtnX[seg + 1]) seg++
            val t = (x - mtnX[seg]).toFloat() / max(1, mtnX[seg + 1] - mtnX[seg])
            val topY = mtnH[seg] + (mtnH[seg + 1] - mtnH[seg]) * t
            c.drawRect(x.toFloat(), topY, (x + 4).toFloat(), PREVIEW_H * 0.68f, p)
        }

        // Ground & grass blocks
        p.color = 0xFF2EC4B6.toInt()
        c.drawRect(0f, 134f, PREVIEW_W.toFloat(), 146f, p)
        p.color = 0xFF3A5A40.toInt()
        c.drawRect(0f, 146f, PREVIEW_W.toFloat(), PREVIEW_H.toFloat(), p)
        for (gx in 0 until PREVIEW_W step 16) {
            p.color = if ((gx / 16) % 2 == 0) 0xFF588157.toInt() else 0xFF344E41.toInt()
            c.drawRect(gx.toFloat(), 146f, (gx + 16).toFloat(), 162f, p)
        }

        // Floating brick & question blocks
        val blockY = 82f
        for (i in 0 until 4) {
            val bx = 136f + i * 22f
            p.color = if (i == 1) 0xFFF4A261.toInt() else 0xFF9C4A1A.toInt()
            c.drawRect(bx, blockY, bx + 20f, blockY + 20f, p)
            p.color = 0xFF2B1B12.toInt()
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f
            c.drawRect(bx, blockY, bx + 20f, blockY + 20f, p)
            p.style = Paint.Style.FILL
        }

        // Hero sprite (crisp pixel blocks with diagonal edges)
        val sx = 64f
        val sy = 96f
        p.color = 0xFFE63946.toInt()
        c.drawRect(sx + 4f, sy, sx + 22f, sy + 10f, p)
        p.color = 0xFFFFDDB3.toInt()
        c.drawRect(sx + 6f, sy + 10f, sx + 20f, sy + 20f, p)
        p.color = 0xFF1D3557.toInt()
        c.drawRect(sx + 4f, sy + 20f, sx + 22f, sy + 32f, p)
        p.color = 0xFF00E5FF.toInt()
        c.drawRect(sx + 10f, sy + 12f, sx + 14f, sy + 16f, p)

        // Color & sharpness calibration bar + diagonal line
        val swatches = intArrayOf(
            0xFFFF2E55.toInt(), 0xFFFF9F1C.toInt(), 0xFFFFD166.toInt(),
            0xFF06D6A0.toInt(), 0xFF00E5FF.toInt(), 0xFFA855F7.toInt(), 0xFFFFFFFF.toInt(),
        )
        swatches.forEachIndexed { idx, col ->
            p.color = col
            c.drawRect(14f + idx * 14f, 14f, 26f + idx * 14f, 26f, p)
        }
        p.color = 0xFFFFFFFF.toInt()
        p.strokeWidth = 2f
        c.drawLine(210f, 128f, 258f, 80f, p)
        p.color = 0xFF00E5FF.toInt()
        c.drawLine(218f, 128f, 266f, 80f, p)

        // HUD text
        p.isAntiAlias = true
        p.color = 0xFF0B101A.toInt()
        c.drawRoundRect(RectF(12f, 168f, 348f, 192f), 6f, 6f, p)
        p.color = 0xFFFFFFFF.toInt()
        p.textSize = 13f
        p.isFakeBoldText = true
        c.drawText("3DS 60 FPS  |  RGB  |  SHARP EDGE", 22f, 185f, p)

        return bmp
    }

    fun prepareBaseBitmap(source: Bitmap?): Bitmap {
        if (source == null || source.isRecycled || source.width <= 0 || source.height <= 0) {
            return createSampleScene()
        }
        val aspect = source.width.toFloat() / source.height.toFloat()
        val w = PREVIEW_W
        val h = (w / aspect).roundToInt().coerceIn(120, 260)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }

    fun applyPreviewEffect(base: Bitmap, item: ShaderGalleryItem): Bitmap {
        val key = "${item.id}|${item.presetPath.orEmpty()}|${item.dsBuiltin}|${item.group}".lowercase()
        val w = base.width
        val h = base.height
        val src = IntArray(w * h)
        base.getPixels(src, 0, w, 0, 0, w, h)
        val dst = IntArray(w * h)

        when {
            key.contains("none") || key.contains("nearest") || key.contains("pixellate") -> {
                // Crisp pixelated nearest-neighbor quantization (3x3 block feel)
                val step = 3
                for (y in 0 until h) {
                    val sy = (y / step) * step
                    for (x in 0 until w) {
                        val sx = (x / step) * step
                        dst[y * w + x] = src[sy * w + sx]
                    }
                }
            }
            key.contains("crt") || key.contains("lottes") || key.contains("geom") ||
                key.contains("easymode") || key.contains("hyllian") || key.contains("aperture") ||
                key.contains("mattias") || key.contains("consumer") || key.contains("caligari") ||
                key.contains("scanline") -> {
                val cx = w * 0.5f
                val cy = h * 0.5f
                for (y in 0 until h) {
                    val scan = if (y % 3 == 0) 0.58f else if (y % 3 == 1) 1.06f else 0.90f
                    val dy = (y - cy) / cy
                    for (x in 0 until w) {
                        val dx = (x - cx) / cx
                        val vig = (1f - 0.22f * (dx * dx + dy * dy)).coerceIn(0.65f, 1.05f)
                        val px = src[y * w + x]
                        val triad = x % 3
                        val rBoost = if (triad == 0) 1.12f else 0.92f
                        val gBoost = if (triad == 1) 1.12f else 0.92f
                        val bBoost = if (triad == 2) 1.12f else 0.92f
                        val r = (((px ushr 16) and 0xFF) * scan * vig * rBoost).roundToInt().coerceIn(0, 255)
                        val g = (((px ushr 8) and 0xFF) * scan * vig * gBoost).roundToInt().coerceIn(0, 255)
                        val b = ((px and 0xFF) * scan * vig * bBoost).roundToInt().coerceIn(0, 255)
                        dst[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
            key.contains("lcd") || key.contains("dot") || key.contains("gba") ||
                key.contains("gbc") || key.contains("olive") || key.contains("grayscale") ||
                key.contains("pocket") -> {
                val isOlive = key.contains("olive") || key.contains("dmg")
                val isMono = key.contains("grayscale") || key.contains("pocket")
                val isWarm = key.contains("ags101")
                for (y in 0 until h) {
                    val rowDim = if (y % 3 == 0) 0.72f else 1.04f
                    for (x in 0 until w) {
                        val colDim = if (x % 3 == 0) 0.78f else 1.04f
                        val px = src[y * w + x]
                        var r = ((px ushr 16) and 0xFF).toFloat()
                        var g = ((px ushr 8) and 0xFF).toFloat()
                        var b = (px and 0xFF).toFloat()
                        if (isOlive) {
                            val lum = 0.299f * r + 0.587f * g + 0.114f * b
                            r = lum * 0.62f + 22f
                            g = lum * 0.82f + 36f
                            b = lum * 0.26f + 10f
                        } else if (isMono) {
                            val lum = 0.299f * r + 0.587f * g + 0.114f * b
                            r = lum
                            g = lum * 1.02f
                            b = lum * 0.96f
                        } else if (isWarm) {
                            r *= 1.06f
                            g *= 1.01f
                            b *= 0.88f
                        } else {
                            val sub = x % 3
                            if (sub == 0) r *= 1.12f else if (sub == 1) g *= 1.12f else b *= 1.12f
                        }
                        val factor = rowDim * colDim
                        val ri = (r * factor).roundToInt().coerceIn(0, 255)
                        val gi = (g * factor).roundToInt().coerceIn(0, 255)
                        val bi = (b * factor).roundToInt().coerceIn(0, 255)
                        dst[y * w + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
                    }
                }
            }
            key.contains("xbr") || key.contains("hq2x") || key.contains("hq4x") ||
                key.contains("sabr") || key.contains("scalefx") || key.contains("scale2x") -> {
                // Edge-preserving directional smoothing
                for (y in 0 until h) {
                    val ym = max(0, y - 1)
                    val yp = min(h - 1, y + 1)
                    for (x in 0 until w) {
                        val xm = max(0, x - 1)
                        val xp = min(w - 1, x + 1)
                        val c = src[y * w + x]
                        val n = src[ym * w + x]
                        val s = src[yp * w + x]
                        val wpx = src[y * w + xm]
                        val e = src[y * w + xp]
                        val nw = src[ym * w + xm]
                        val ne = src[ym * w + xp]
                        val sw = src[yp * w + xm]
                        val se = src[yp * w + xp]
                        val blend1 = if (colorDist(n, wpx) < 42 && colorDist(n, c) > 25) n else c
                        val blend2 = if (colorDist(s, e) < 42 && colorDist(s, c) > 25) s else c
                        val avgDiag = averageColors(nw, ne, sw, se)
                        val smoothed = lerpColor(c, averageColors(blend1, blend2, avgDiag, c), 0.55f)
                        dst[y * w + x] = boostContrast(smoothed, 1.08f)
                    }
                }
            }
            key.contains("fsr") || key.contains("sharpen") || key.contains("ai_upscale") ||
                key.contains("fxaa") || key.contains("smaa") -> {
                // RCAS / unsharp edge enhancement
                val amount = if (key.contains("fxaa") || key.contains("smaa")) 0.45f else 0.95f
                for (y in 0 until h) {
                    val ym = max(0, y - 1)
                    val yp = min(h - 1, y + 1)
                    for (x in 0 until w) {
                        val xm = max(0, x - 1)
                        val xp = min(w - 1, x + 1)
                        val c = src[y * w + x]
                        val n = src[ym * w + x]
                        val s = src[yp * w + x]
                        val wpx = src[y * w + xm]
                        val e = src[y * w + xp]
                        val cr = (c ushr 16) and 0xFF
                        val cg = (c ushr 8) and 0xFF
                        val cb = c and 0xFF
                        val ar = (((n ushr 16) and 0xFF) + ((s ushr 16) and 0xFF) + ((wpx ushr 16) and 0xFF) + ((e ushr 16) and 0xFF)) / 4f
                        val ag = (((n ushr 8) and 0xFF) + ((s ushr 8) and 0xFF) + ((wpx ushr 8) and 0xFF) + ((e ushr 8) and 0xFF)) / 4f
                        val ab = ((n and 0xFF) + (s and 0xFF) + (wpx and 0xFF) + (e and 0xFF)) / 4f
                        val r = (cr + (cr - ar) * amount).roundToInt().coerceIn(0, 255)
                        val g = (cg + (cg - ag) * amount).roundToInt().coerceIn(0, 255)
                        val b = (cb + (cb - ab) * amount).roundToInt().coerceIn(0, 255)
                        dst[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
            key.contains("vhs") -> {
                for (y in 0 until h) {
                    val jitter = if ((y / 7) % 11 == 0) 4 else if (y % 5 == 0) -2 else 0
                    val scanNoise = if (y % 4 == 0) 0.88f else 1.0f
                    for (x in 0 until w) {
                        val rx = (x + jitter + 2).coerceIn(0, w - 1)
                        val gx = (x + jitter).coerceIn(0, w - 1)
                        val bx = (x + jitter - 2).coerceIn(0, w - 1)
                        val r = (((src[y * w + rx] ushr 16) and 0xFF) * 1.06f * scanNoise).roundToInt().coerceIn(0, 255)
                        val g = (((src[y * w + gx] ushr 8) and 0xFF) * 0.96f * scanNoise).roundToInt().coerceIn(0, 255)
                        val b = ((src[y * w + bx] and 0xFF) * 1.08f * scanNoise).roundToInt().coerceIn(0, 255)
                        dst[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
            key.contains("ntsc") || key.contains("dither") -> {
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val rx = (x + 1).coerceIn(0, w - 1)
                        val bx = (x - 1).coerceIn(0, w - 1)
                        val c = src[y * w + x]
                        val r = ((((c ushr 16) and 0xFF) * 0.7f + ((src[y * w + rx] ushr 16) and 0xFF) * 0.3f) * 1.04f).roundToInt().coerceIn(0, 255)
                        val g = ((c ushr 8) and 0xFF)
                        val b = (((c and 0xFF) * 0.7f + (src[y * w + bx] and 0xFF) * 0.3f) * 0.96f).roundToInt().coerceIn(0, 255)
                        dst[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
            key.contains("vibrant") -> {
                for (i in src.indices) {
                    val px = src[i]
                    val r = (px ushr 16) and 0xFF
                    val g = (px ushr 8) and 0xFF
                    val b = px and 0xFF
                    val avg = (r + g + b) / 3f
                    val nr = (avg + (r - avg) * 1.38f).roundToInt().coerceIn(0, 255)
                    val ng = (avg + (g - avg) * 1.38f).roundToInt().coerceIn(0, 255)
                    val nb = (avg + (b - avg) * 1.38f).roundToInt().coerceIn(0, 255)
                    dst[i] = boostContrast((0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb, 1.08f)
                }
            }
            else -> {
                // Linear / Bilinear / Sharp Bilinear / Quilez
                val softWeight = if (key.contains("sharp") || key.contains("quilez")) 0.25f else 0.55f
                for (y in 0 until h) {
                    val ym = max(0, y - 1)
                    val yp = min(h - 1, y + 1)
                    for (x in 0 until w) {
                        val xm = max(0, x - 1)
                        val xp = min(w - 1, x + 1)
                        val c = src[y * w + x]
                        val avg = averageColors(src[ym * w + x], src[yp * w + x], src[y * w + xm], src[y * w + xp])
                        dst[y * w + x] = lerpColor(c, avg, softWeight)
                    }
                }
            }
        }

        return Bitmap.createBitmap(dst, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun colorDist(a: Int, b: Int): Int {
        val dr = abs(((a ushr 16) and 0xFF) - ((b ushr 16) and 0xFF))
        val dg = abs(((a ushr 8) and 0xFF) - ((b ushr 8) and 0xFF))
        val db = abs((a and 0xFF) - (b and 0xFF))
        return dr + dg + db
    }

    private fun averageColors(c1: Int, c2: Int, c3: Int, c4: Int): Int {
        val r = (((c1 ushr 16) and 0xFF) + ((c2 ushr 16) and 0xFF) + ((c3 ushr 16) and 0xFF) + ((c4 ushr 16) and 0xFF)) / 4
        val g = (((c1 ushr 8) and 0xFF) + ((c2 ushr 8) and 0xFF) + ((c3 ushr 8) and 0xFF) + ((c4 ushr 8) and 0xFF)) / 4
        val b = ((c1 and 0xFF) + (c2 and 0xFF) + (c3 and 0xFF) + (c4 and 0xFF)) / 4
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        val inv = 1f - t
        val r = (((a ushr 16) and 0xFF) * inv + ((b ushr 16) and 0xFF) * t).roundToInt().coerceIn(0, 255)
        val g = (((a ushr 8) and 0xFF) * inv + ((b ushr 8) and 0xFF) * t).roundToInt().coerceIn(0, 255)
        val bl = ((a and 0xFF) * inv + (b and 0xFF) * t).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    private fun boostContrast(c: Int, factor: Float): Int {
        val r = (128f + (((c ushr 16) and 0xFF) - 128f) * factor).roundToInt().coerceIn(0, 255)
        val g = (128f + (((c ushr 8) and 0xFF) - 128f) * factor).roundToInt().coerceIn(0, 255)
        val b = (128f + ((c and 0xFF) - 128f) * factor).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

@Composable
fun StormShaderGalleryDialogContent(
    renderer: VideoRenderer,
    initialFiltering: String,
    initialPresetPath: String?,
    allowUseGlobal: Boolean = false,
    customFolderUri: Uri? = null,
    liveGameBitmap: Bitmap? = null,
    onLivePreview: ((filtering: String, presetPath: String?) -> Unit)? = null,
    onCancelPreview: (() -> Unit)? = null,
    onApply: (filtering: String, presetPath: String?, displayName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalWatermelonColors.current

    val allItems = remember(renderer, allowUseGlobal, customFolderUri) {
        StormShaderGalleryLoader.loadGalleryItems(
            context = context,
            renderer = renderer,
            allowUseGlobal = allowUseGlobal,
            customFolderUri = customFolderUri,
        )
    }

    var selectedCategory by remember { mutableStateOf(ShaderGalleryCategory.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var splitRatio by remember { mutableFloatStateOf(0.5f) }
    var previewMode by remember { mutableStateOf(PreviewCompareMode.SPLIT) }

    var selectedItemId by remember(allItems, initialFiltering, initialPresetPath) {
        mutableStateOf(
            StormShaderGalleryLoader.resolveInitialSelectedId(
                items = allItems,
                initialFiltering = initialFiltering,
                initialPresetPath = initialPresetPath,
            ),
        )
    }
    val selectedItem = remember(allItems, selectedItemId) {
        allItems.firstOrNull { it.id == selectedItemId }
    }

    val baseBitmap = remember(liveGameBitmap) {
        ShaderPreviewProcessor.prepareBaseBitmap(liveGameBitmap)
    }
    val beforeImage: ImageBitmap = remember(baseBitmap) { baseBitmap.asImageBitmap() }
    val afterImage: ImageBitmap by produceState(initialValue = beforeImage, selectedItem, baseBitmap) {
        val item = selectedItem
        value = if (item == null) {
            beforeImage
        } else {
            withContext(Dispatchers.Default) {
                ShaderPreviewProcessor.applyPreviewEffect(baseBitmap, item).asImageBitmap()
            }
        }
    }

    val filteredItems = remember(allItems, selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase()
        allItems.filter { item ->
            val catOk = when (selectedCategory) {
                ShaderGalleryCategory.ALL -> true
                ShaderGalleryCategory.BUILTIN -> item.isBuiltin
                ShaderGalleryCategory.FEATURED -> item.featured
                ShaderGalleryCategory.CUSTOM -> item.isCustom
                else -> item.group == selectedCategory.key
            }
            val qOk = q.isEmpty() ||
                item.name.lowercase().contains(q) ||
                (item.presetPath?.lowercase()?.contains(q) == true)
            catOk && qOk
        }
    }

    fun handleCancel() {
        onCancelPreview?.invoke()
        onDismiss()
    }

    SettingsDialogScaffold(
        title = stringResource(R.string.shader_gallery_title),
        subtitle = stringResource(R.string.shader_gallery_subtitle),
        icon = Icons.Filled.AutoAwesome,
        onDismiss = ::handleCancel,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 180.dp interactive Before / After live preview canvas
            BeforeAfterPreviewCard(
                beforeImage = beforeImage,
                afterImage = afterImage,
                activeName = selectedItem?.name.orEmpty(),
                splitRatio = splitRatio,
                previewMode = previewMode,
                onSplitChanged = { splitRatio = it.coerceIn(0f, 1f) },
                onModeChanged = { previewMode = it },
            )

            // Search box
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface2)
                    .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = colors.text2,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.shader_gallery_search_hint),
                            color = colors.text3,
                            fontFamily = SpaceGrotesk,
                            fontSize = 13.sp,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 13.sp,
                        ),
                        cursorBrush = SolidColor(colors.green),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        tint = colors.text2,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { searchQuery = "" },
                    )
                }
            }

            // Category Dropdown
            val catOptions = ShaderGalleryCategory.entries.map { cat ->
                StormDropdownOption(cat, stringResource(cat.labelRes), null)
            }
            StormPlatformDropdown(
                selected = selectedCategory,
                options = catOptions,
                onSelected = { selectedCategory = it },
                modifier = Modifier.fillMaxWidth(),
            )

            // Preset list
            if (filteredItems.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                ) {
                    Text(
                        text = stringResource(R.string.shader_gallery_empty),
                        color = colors.text3,
                        fontFamily = SpaceGrotesk,
                        fontSize = 13.sp,
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 230.dp),
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        val isSelected = StormShaderGalleryLoader.isItemSelected(selectedItemId, item)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) colors.green.copy(alpha = 0.14f) else colors.surface2)
                                .border(
                                    1.dp,
                                    if (isSelected) colors.green else colors.line,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    selectedItemId = item.id
                                    if (item.filteringKey != "__use_global__") {
                                        onLivePreview?.invoke(item.filteringKey, item.presetPath)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (item.featured) {
                                        Icon(
                                            imageVector = Icons.Filled.Star,
                                            contentDescription = null,
                                            tint = colors.green,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Spacer(Modifier.width(5.dp))
                                    }
                                    Text(
                                        text = item.name,
                                        color = if (isSelected) colors.green else colors.text,
                                        fontFamily = SpaceGrotesk,
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val subText = buildString {
                                    if (!item.presetPath.isNullOrBlank()) {
                                        append(item.presetPath)
                                    } else {
                                        append(item.filteringKey.uppercase())
                                    }
                                    if (item.passes > 1) {
                                        append(" - ")
                                        append(context.getString(R.string.shader_gallery_passes_fmt, item.passes))
                                    }
                                }
                                Text(
                                    text = subText,
                                    color = colors.text3,
                                    fontFamily = WatermelonMono,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = colors.green,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Bottom action buttons: Cancel | Apply
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surface2)
                        .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                        .clickable { handleCancel() }
                        .padding(vertical = 11.dp),
                ) {
                    Text(
                        text = stringResource(R.string.shader_gallery_cancel),
                        color = colors.text,
                        fontFamily = SpaceGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.green)
                        .clickable {
                            val chosen = selectedItem
                            if (chosen != null) {
                                onApply(chosen.filteringKey, chosen.presetPath, chosen.name)
                            }
                            onDismiss()
                        }
                        .padding(vertical = 11.dp),
                ) {
                    Text(
                        text = stringResource(R.string.shader_gallery_apply),
                        color = if (colors.isDark) Color(0xFF041016) else Color.White,
                        fontFamily = SpaceGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun BeforeAfterPreviewCard(
    beforeImage: ImageBitmap,
    afterImage: ImageBitmap,
    activeName: String,
    splitRatio: Float,
    previewMode: PreviewCompareMode,
    onSplitChanged: (Float) -> Unit,
    onModeChanged: (PreviewCompareMode) -> Unit,
) {
    val colors = LocalWatermelonColors.current
    var canvasWidthPx by remember { mutableIntStateOf(1) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF06090E))
            .border(1.dp, colors.line, RoundedCornerShape(14.dp)),
    ) {
        // 180.dp interactive split-slider preview canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .onSizeChanged { canvasWidthPx = it.width.coerceAtLeast(1) }
                .pointerInput(previewMode) {
                    detectTapGestures { offset ->
                        if (previewMode == PreviewCompareMode.SPLIT) {
                            onSplitChanged(offset.x / canvasWidthPx.toFloat())
                        }
                    }
                }
                .pointerInput(previewMode) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        if (previewMode != PreviewCompareMode.SPLIT) {
                            onModeChanged(PreviewCompareMode.SPLIT)
                        }
                        onSplitChanged(change.position.x / canvasWidthPx.toFloat())
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
                val effectiveRatio = when (previewMode) {
                    PreviewCompareMode.BEFORE -> 1f
                    PreviewCompareMode.AFTER -> 0f
                    PreviewCompareMode.SPLIT -> splitRatio
                }
                val splitX = size.width * effectiveRatio

                // Right side (or full): Preview (After)
                drawImage(
                    image = afterImage,
                    dstOffset = IntOffset.Zero,
                    dstSize = dstSize,
                )

                // Left side: Original (Before)
                if (splitX > 0.5f) {
                    clipRect(left = 0f, top = 0f, right = splitX, bottom = size.height) {
                        drawImage(
                            image = beforeImage,
                            dstOffset = IntOffset.Zero,
                            dstSize = dstSize,
                        )
                    }
                }

                if (previewMode == PreviewCompareMode.SPLIT) {
                    drawLine(
                        color = colors.green,
                        start = Offset(splitX, 0f),
                        end = Offset(splitX, size.height),
                        strokeWidth = 3f,
                    )
                    drawCircle(
                        color = colors.green,
                        radius = 12f,
                        center = Offset(splitX, size.height / 2f),
                    )
                }
            }

            // Corner badges: Original | Preview
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(8.dp),
            ) {
                if (previewMode != PreviewCompareMode.AFTER) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.shader_gallery_before_label),
                            color = Color.White,
                            fontFamily = SpaceGrotesk,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                if (previewMode != PreviewCompareMode.BEFORE) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.green.copy(alpha = 0.88f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.shader_gallery_after_label),
                            color = Color(0xFF041016),
                            fontFamily = SpaceGrotesk,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // Bottom strip: active preset + Split / After / Before toggles
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface2)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = activeName,
                color = colors.text,
                fontFamily = SpaceGrotesk,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PreviewCompareMode.entries.forEach { mode ->
                    val active = previewMode == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) colors.green.copy(alpha = 0.22f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (active) colors.green else colors.line,
                                RoundedCornerShape(6.dp),
                            )
                            .clickable { onModeChanged(mode) }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = stringResource(mode.labelRes),
                            color = if (active) colors.green else colors.text2,
                            fontFamily = SpaceGrotesk,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
