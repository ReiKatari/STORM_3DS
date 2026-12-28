package com.storm3ds.emulator.ui.emulator.bezel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.storm3ds.emulator.domain.model.Rect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class BezelSystem(
    val id: String,
    val brandTop: String,
    val brandBottom: String,
    val shortCode: String,
    val defaultStyleKey: String,
) {
    THREEDS("3ds", "Nintendo", "3DS", "Nintendo 3DS", "bezel_3ds_classic"),
    NEW_THREEDS("new_3ds", "New Nintendo", "3DS", "New Nintendo 3DS", "bezel_n3ds_classic"),
    VIRTUAL_BOY("virtual_boy", "Nintendo", "VIRTUAL BOY", "VIRTUAL BOY", "bezel_vb_classic");

    companion object {
        fun detect(isVirtualBoy: Boolean, isNew3ds: Boolean, consoleModel: Int): BezelSystem {
            if (isVirtualBoy) return VIRTUAL_BOY
            return when (consoleModel) {
                2, 4, 5 -> NEW_THREEDS
                0, 1, 3 -> THREEDS
                else -> if (isNew3ds) NEW_THREEDS else THREEDS
            }
        }
    }
}

fun readCustomBezelImageUri(prefs: android.content.SharedPreferences?): String? {
    val raw = prefs?.all?.get("video_bezel_custom_image") ?: return null
    return when (raw) {
        is Set<*> -> raw.firstOrNull()?.toString()?.takeIf { it.isNotBlank() }
        is String -> raw.takeIf { it.isNotBlank() }
        else -> null
    }
}

enum class BezelArtMode {
    CLASSIC_SIDE_ART,
    RETRO_ARCADE,
    BLUEPRINT,
    COLLECTOR_CRIMSON,
    CARBON_PRO,
    CRYSTAL_SMOKED,
    VINTAGE_POSTER,
    CYBER_1995,
    CUSTOM_PNG,
}

enum class ConsoleBezelStyle(
    val key: String,
    val system: BezelSystem?,
    val artMode: BezelArtMode,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val ribbonBg: Color,
    val ribbonBorder: Color,
    val ribbonText: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val hardwareBody: Color,
    val hardwareDark: Color,
    val hardwareHighlight: Color,
) {
    AUTO_SYSTEM(
        key = "auto_system",
        system = null,
        artMode = BezelArtMode.CLASSIC_SIDE_ART,
        bgTop = Color(0xFF1A2230),
        bgMid = Color(0xFF0E141E),
        bgBottom = Color(0xFF090D14),
        ribbonBg = Color(0xFFCBD5E1),
        ribbonBorder = Color(0xFFE11D48),
        ribbonText = Color(0xFF0F172A),
        accentPrimary = Color(0xFF38BDF8),
        accentSecondary = Color(0xFFE11D48),
        hardwareBody = Color(0xFF1F2937),
        hardwareDark = Color(0xFF0B0F17),
        hardwareHighlight = Color(0xFF475569),
    ),

    // --- Nintendo 3DS ---
    THREEDS_CLASSIC(
        key = "bezel_3ds_classic",
        system = BezelSystem.THREEDS,
        artMode = BezelArtMode.CLASSIC_SIDE_ART,
        bgTop = Color(0xFF132C3C),
        bgMid = Color(0xFF0C1A24),
        bgBottom = Color(0xFF071018),
        ribbonBg = Color(0xFFDCE4EC),
        ribbonBorder = Color(0xFF009AC7),
        ribbonText = Color(0xFF0D1B2A),
        accentPrimary = Color(0xFF00B4D8),
        accentSecondary = Color(0xFF38BDF8),
        hardwareBody = Color(0xFF125A6F),
        hardwareDark = Color(0xFF09222C),
        hardwareHighlight = Color(0xFF36A3BF),
    ),
    THREEDS_ARCADE(
        key = "bezel_3ds_arcade",
        system = BezelSystem.THREEDS,
        artMode = BezelArtMode.RETRO_ARCADE,
        bgTop = Color(0xFF1E1338),
        bgMid = Color(0xFF140C28),
        bgBottom = Color(0xFF090616),
        ribbonBg = Color(0xFF111827),
        ribbonBorder = Color(0xFFEC4899),
        ribbonText = Color(0xFFF8FAFC),
        accentPrimary = Color(0xFFEC4899),
        accentSecondary = Color(0xFF22D3EE),
        hardwareBody = Color(0xFF281B4A),
        hardwareDark = Color(0xFF120B24),
        hardwareHighlight = Color(0xFF6366F1),
    ),
    THREEDS_BLUEPRINT(
        key = "bezel_3ds_blueprint",
        system = BezelSystem.THREEDS,
        artMode = BezelArtMode.BLUEPRINT,
        bgTop = Color(0xFF0D325A),
        bgMid = Color(0xFF0A2748),
        bgBottom = Color(0xFF061B35),
        ribbonBg = Color(0xFF0A2544),
        ribbonBorder = Color(0xFF7DD3FC),
        ribbonText = Color(0xFFE0F2FE),
        accentPrimary = Color(0xFF7DD3FC),
        accentSecondary = Color(0xFFBAE6FD),
        hardwareBody = Color(0xFF0E3A6A),
        hardwareDark = Color(0xFF071E38),
        hardwareHighlight = Color(0xFF93C5FD),
    ),
    THREEDS_CRIMSON(
        key = "bezel_3ds_crimson",
        system = BezelSystem.THREEDS,
        artMode = BezelArtMode.COLLECTOR_CRIMSON,
        bgTop = Color(0xFF470D17),
        bgMid = Color(0xFF2B080F),
        bgBottom = Color(0xFF160408),
        ribbonBg = Color(0xFFF3E8D2),
        ribbonBorder = Color(0xFFD4AF37),
        ribbonText = Color(0xFF2B080F),
        accentPrimary = Color(0xFFE11D48),
        accentSecondary = Color(0xFFF59E0B),
        hardwareBody = Color(0xFF881337),
        hardwareDark = Color(0xFF330612),
        hardwareHighlight = Color(0xFFFB7185),
    ),

    // --- New Nintendo 3DS ---
    NEW_THREEDS_CLASSIC(
        key = "bezel_n3ds_classic",
        system = BezelSystem.NEW_THREEDS,
        artMode = BezelArtMode.CLASSIC_SIDE_ART,
        bgTop = Color(0xFF252831),
        bgMid = Color(0xFF181A22),
        bgBottom = Color(0xFF0F1016),
        ribbonBg = Color(0xFFE5E7EB),
        ribbonBorder = Color(0xFFE11D48),
        ribbonText = Color(0xFF111827),
        accentPrimary = Color(0xFFEF4444),
        accentSecondary = Color(0xFF22C55E),
        hardwareBody = Color(0xFF303440),
        hardwareDark = Color(0xFF161820),
        hardwareHighlight = Color(0xFF6B7280),
    ),
    NEW_THREEDS_CARBON(
        key = "bezel_n3ds_carbon",
        system = BezelSystem.NEW_THREEDS,
        artMode = BezelArtMode.CARBON_PRO,
        bgTop = Color(0xFF191B20),
        bgMid = Color(0xFF111317),
        bgBottom = Color(0xFF090A0D),
        ribbonBg = Color(0xFF1F242D),
        ribbonBorder = Color(0xFF10B981),
        ribbonText = Color(0xFFECFEFF),
        accentPrimary = Color(0xFF10B981),
        accentSecondary = Color(0xFF38BDF8),
        hardwareBody = Color(0xFF232730),
        hardwareDark = Color(0xFF0C0E12),
        hardwareHighlight = Color(0xFF4B5563),
    ),
    NEW_THREEDS_BLUEPRINT(
        key = "bezel_n3ds_blueprint",
        system = BezelSystem.NEW_THREEDS,
        artMode = BezelArtMode.BLUEPRINT,
        bgTop = Color(0xFF0C2E52),
        bgMid = Color(0xFF082240),
        bgBottom = Color(0xFF05182F),
        ribbonBg = Color(0xFF092340),
        ribbonBorder = Color(0xFF38BDF8),
        ribbonText = Color(0xFFE0F2FE),
        accentPrimary = Color(0xFF38BDF8),
        accentSecondary = Color(0xFFFACC15),
        hardwareBody = Color(0xFF0E3A63),
        hardwareDark = Color(0xFF061B32),
        hardwareHighlight = Color(0xFF7DD3FC),
    ),

    // --- Nintendo Virtual Boy ---
    VB_CLASSIC(
        key = "bezel_vb_classic",
        system = BezelSystem.VIRTUAL_BOY,
        artMode = BezelArtMode.CLASSIC_SIDE_ART,
        bgTop = Color(0xFF33060A),
        bgMid = Color(0xFF1E0407),
        bgBottom = Color(0xFF0F0203),
        ribbonBg = Color(0xFF18181B),
        ribbonBorder = Color(0xFFEF4444),
        ribbonText = Color(0xFFFCA5A5),
        accentPrimary = Color(0xFFEF4444),
        accentSecondary = Color(0xFFF87171),
        hardwareBody = Color(0xFFB91C1C),
        hardwareDark = Color(0xFF18181B),
        hardwareHighlight = Color(0xFFEF4444),
    ),
    VB_CYBER(
        key = "bezel_vb_cyber",
        system = BezelSystem.VIRTUAL_BOY,
        artMode = BezelArtMode.CYBER_1995,
        bgTop = Color(0xFF240308),
        bgMid = Color(0xFF140205),
        bgBottom = Color(0xFF090102),
        ribbonBg = Color(0xFF0F0407),
        ribbonBorder = Color(0xFFFF1E42),
        ribbonText = Color(0xFFFF5573),
        accentPrimary = Color(0xFFFF1E42),
        accentSecondary = Color(0xFFFF7A90),
        hardwareBody = Color(0xFF991B1B),
        hardwareDark = Color(0xFF120306),
        hardwareHighlight = Color(0xFFFF4D6A),
    ),
    VB_BLUEPRINT(
        key = "bezel_vb_blueprint",
        system = BezelSystem.VIRTUAL_BOY,
        artMode = BezelArtMode.BLUEPRINT,
        bgTop = Color(0xFF300811),
        bgMid = Color(0xFF20050B),
        bgBottom = Color(0xFF120206),
        ribbonBg = Color(0xFF1C040A),
        ribbonBorder = Color(0xFFFCA5A5),
        ribbonText = Color(0xFFFEE2E2),
        accentPrimary = Color(0xFFF87171),
        accentSecondary = Color(0xFFFCA5A5),
        hardwareBody = Color(0xFF4C0D1A),
        hardwareDark = Color(0xFF1D0409),
        hardwareHighlight = Color(0xFFFCA5A5),
    ),

    // --- Custom PNG ---
    CUSTOM_PNG(
        key = "bezel_custom_png",
        system = null,
        artMode = BezelArtMode.CUSTOM_PNG,
        bgTop = Color(0xFF181C24),
        bgMid = Color(0xFF10131A),
        bgBottom = Color(0xFF090B10),
        ribbonBg = Color(0xFF1E293B),
        ribbonBorder = Color(0xFF38BDF8),
        ribbonText = Color(0xFFF8FAFC),
        accentPrimary = Color(0xFF38BDF8),
        accentSecondary = Color(0xFF22C55E),
        hardwareBody = Color(0xFF1F2937),
        hardwareDark = Color(0xFF0F172A),
        hardwareHighlight = Color(0xFF64748B),
    );

    fun resolveForSystem(activeSystem: BezelSystem): ConsoleBezelStyle {
        if (this != AUTO_SYSTEM) return this
        return fromKey(activeSystem.defaultStyleKey)
    }

    companion object {
        fun fromKey(key: String?): ConsoleBezelStyle {
            if (key.isNullOrBlank()) return AUTO_SYSTEM
            val trimmed = key.trim().lowercase()
            if (trimmed == "hardware_art") return AUTO_SYSTEM
            if (trimmed.startsWith("bezel_2ds_")) return THREEDS_CLASSIC
            if (trimmed.startsWith("bezel_n2dsxl_")) return NEW_THREEDS_CLASSIC
            return entries.firstOrNull { it.key.equals(trimmed, ignoreCase = true) } ?: AUTO_SYSTEM
        }
    }
}

data class BezelManifestCutout(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

data class BezelManifestSpec(
    val id: String,
    val platform: String,
    val style: String,
    val assetFile: String,
    val portraitAssetFile: String,
    val landscapeCutout: BezelManifestCutout,
    val portraitCutout: BezelManifestCutout,
)

data class LoadedStudioBezel(
    val bitmap: ImageBitmap,
    val cutout: BezelManifestCutout,
)

object BezelRepository {
    private val DEFAULT_LANDSCAPE_CUTOUT = BezelManifestCutout(0.1719f, 0.0622f, 0.8281f, 0.9378f)
    private val DEFAULT_PORTRAIT_CUTOUT = BezelManifestCutout(0.0597f, 0.17f, 0.9403f, 0.4675f)

    private val bitmapCache = object : android.util.LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }

    @Volatile
    private var manifestCache: List<BezelManifestSpec>? = null

    fun platformAssetDir(system: BezelSystem): String = when (system) {
        BezelSystem.NEW_THREEDS -> "new3ds"
        BezelSystem.VIRTUAL_BOY -> "virtual_boy"
        BezelSystem.THREEDS -> "3ds"
    }

    fun getManifest(context: android.content.Context): List<BezelManifestSpec> {
        manifestCache?.let { return it }
        synchronized(this) {
            manifestCache?.let { return it }
            val parsed = runCatching {
                val jsonText = context.assets.open("bezels/bezel_manifest.json").bufferedReader().use { it.readText() }
                val arr = JSONObject(jsonText).optJSONArray("bezels") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id")
                        val platform = obj.optString("platform", "")
                        val style = obj.optString("style", id)
                        val assetFile = obj.optString("assetFile")
                        val portraitAssetFile = obj.optString("portraitAssetFile")
                        val landCut = BezelManifestCutout(
                            left = obj.optDouble("cutoutLeft", DEFAULT_LANDSCAPE_CUTOUT.left.toDouble()).toFloat(),
                            top = obj.optDouble("cutoutTop", DEFAULT_LANDSCAPE_CUTOUT.top.toDouble()).toFloat(),
                            right = obj.optDouble("cutoutRight", DEFAULT_LANDSCAPE_CUTOUT.right.toDouble()).toFloat(),
                            bottom = obj.optDouble("cutoutBottom", DEFAULT_LANDSCAPE_CUTOUT.bottom.toDouble()).toFloat(),
                        )
                        val portCut = BezelManifestCutout(
                            left = obj.optDouble("portraitCutoutLeft", DEFAULT_PORTRAIT_CUTOUT.left.toDouble()).toFloat(),
                            top = obj.optDouble("portraitCutoutTop", DEFAULT_PORTRAIT_CUTOUT.top.toDouble()).toFloat(),
                            right = obj.optDouble("portraitCutoutRight", DEFAULT_PORTRAIT_CUTOUT.right.toDouble()).toFloat(),
                            bottom = obj.optDouble("portraitCutoutBottom", DEFAULT_PORTRAIT_CUTOUT.bottom.toDouble()).toFloat(),
                        )
                        if (assetFile.isNotBlank()) {
                            add(BezelManifestSpec(id, platform, style, assetFile, portraitAssetFile, landCut, portCut))
                        }
                    }
                }
            }.getOrElse { emptyList() }
            manifestCache = parsed
            return parsed
        }
    }

    fun resolveManifestSpec(context: android.content.Context, platformDir: String, assetKey: String): BezelManifestSpec? {
        val manifest = getManifest(context)
        return manifest.firstOrNull {
            it.platform.equals(platformDir, ignoreCase = true) && it.style.equals(assetKey, ignoreCase = true)
        } ?: manifest.firstOrNull {
            it.id.equals(assetKey, ignoreCase = true) || it.style.equals(assetKey, ignoreCase = true)
        }
    }

    fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfH = height / 2
            val halfW = width / 2
            while ((halfH / inSampleSize) >= reqHeight && (halfW / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    fun getCached(platformDir: String, assetKey: String, isPortrait: Boolean, reqWidth: Int = 1280, reqHeight: Int = 720): ImageBitmap? {
        val cKey = "${platformDir}_${assetKey}_${if (isPortrait) "p" else "l"}_${reqWidth}x$reqHeight"
        return bitmapCache.get(cKey)
    }

    fun loadStudioBezelWithManifest(
        context: android.content.Context,
        system: BezelSystem,
        assetKey: String,
        isPortrait: Boolean,
        reqWidth: Int = 1280,
        reqHeight: Int = 720,
    ): LoadedStudioBezel? {
        val platformDir = platformAssetDir(system)
        val safeW = reqWidth.coerceAtLeast(320)
        val safeH = reqHeight.coerceAtLeast(320)
        val spec = resolveManifestSpec(context, platformDir, assetKey)
        val cutout = if (isPortrait) {
            spec?.portraitCutout ?: DEFAULT_PORTRAIT_CUTOUT
        } else {
            spec?.landscapeCutout ?: DEFAULT_LANDSCAPE_CUTOUT
        }

        val cKey = "${platformDir}_${assetKey}_${if (isPortrait) "p" else "l"}_${safeW}x$safeH"
        bitmapCache.get(cKey)?.let { cached ->
            return LoadedStudioBezel(cached, cutout)
        }

        val manifestRel = if (isPortrait) spec?.portraitAssetFile?.takeIf { it.isNotBlank() } else spec?.assetFile?.takeIf { it.isNotBlank() }
        val candidates = listOfNotNull(
            manifestRel?.let { "bezels/$it" },
            if (isPortrait) "bezels/$platformDir/${assetKey}_portrait.webp" else null,
            "bezels/$platformDir/${assetKey}.webp",
            if (isPortrait) "bezels/${assetKey}_portrait.webp" else null,
            "bezels/${assetKey}.webp",
        ).distinct()

        val decoded = candidates.firstNotNullOfOrNull { rel ->
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.assets.open(rel).use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = calculateInSampleSize(bounds, safeW, safeH)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.assets.open(rel).use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap()
                }
            }.getOrNull()
        } ?: return null
        decoded.prepareToDraw()
        bitmapCache.put(cKey, decoded)
        return LoadedStudioBezel(decoded, cutout)
    }

    fun loadStudioBezel(
        context: android.content.Context,
        system: BezelSystem,
        assetKey: String,
        isPortrait: Boolean,
        reqWidth: Int = 1280,
        reqHeight: Int = 720,
    ): ImageBitmap? = loadStudioBezelWithManifest(context, system, assetKey, isPortrait, reqWidth, reqHeight)?.bitmap
}

@Composable
fun ConsoleBezelFullFrame(
    bezelStyle: ConsoleBezelStyle,
    activeSystem: BezelSystem,
    topScreenRect: Rect?,
    bottomScreenRect: Rect?,
    hybridTopScreenRect: Rect? = null,
    hybridBottomScreenRect: Rect? = null,
    surfaceWidth: Int,
    surfaceHeight: Int,
    opacityPercent: Int = 100,
    customImageUri: String? = null,
    modifier: Modifier = Modifier,
) {
    val resolvedStyle = remember(bezelStyle, activeSystem) {
        bezelStyle.resolveForSystem(activeSystem)
    }
    val effectiveSystem = resolvedStyle.system ?: activeSystem
    val alpha = (opacityPercent.coerceIn(30, 100) / 100f)

    val context = LocalContext.current
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val dm = context.resources.displayMetrics
    val targetW = (if (viewportSize.width > 0) viewportSize.width else if (surfaceWidth > 0) surfaceWidth else dm.widthPixels).coerceAtLeast(320)
    val targetH = (if (viewportSize.height > 0) viewportSize.height else if (surfaceHeight > 0) surfaceHeight else dm.heightPixels).coerceAtLeast(320)
    val isPortraitLayout = targetH > targetW
    val studioAssetKey = remember(resolvedStyle) {
        when {
            resolvedStyle == ConsoleBezelStyle.THREEDS_CLASSIC -> "classic_cartridge"
            resolvedStyle.artMode == BezelArtMode.RETRO_ARCADE || resolvedStyle.artMode == BezelArtMode.CYBER_1995 -> "cyber_arcade"
            resolvedStyle.artMode == BezelArtMode.COLLECTOR_CRIMSON || resolvedStyle.artMode == BezelArtMode.VINTAGE_POSTER -> "retro_magazine"
            resolvedStyle.artMode == BezelArtMode.CARBON_PRO || resolvedStyle.artMode == BezelArtMode.CRYSTAL_SMOKED -> "museum_dark"
            resolvedStyle.artMode == BezelArtMode.BLUEPRINT -> "super_border"
            else -> "hardware_art"
        }
    }
    val platformAssetDir = remember(effectiveSystem) { BezelRepository.platformAssetDir(effectiveSystem) }
    var studioBezelAsset by remember(platformAssetDir, studioAssetKey, isPortraitLayout, targetW, targetH) {
        mutableStateOf<LoadedStudioBezel?>(
            BezelRepository.getCached(platformAssetDir, studioAssetKey, isPortraitLayout, targetW, targetH)?.let {
                LoadedStudioBezel(
                    it,
                    BezelRepository.resolveManifestSpec(context, platformAssetDir, studioAssetKey)?.let { s ->
                        if (isPortraitLayout) s.portraitCutout else s.landscapeCutout
                    } ?: BezelManifestCutout(0.1719f, 0.0622f, 0.8281f, 0.9378f)
                )
            }
        )
    }
    LaunchedEffect(platformAssetDir, studioAssetKey, isPortraitLayout, targetW, targetH) {
        studioBezelAsset = withContext(Dispatchers.IO) {
            BezelRepository.loadStudioBezelWithManifest(
                context = context,
                system = effectiveSystem,
                assetKey = studioAssetKey,
                isPortrait = isPortraitLayout,
                reqWidth = targetW,
                reqHeight = targetH,
            )
        }
    }
    var customBitmap by remember(resolvedStyle, customImageUri, targetW, targetH) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(resolvedStyle, customImageUri, targetW, targetH) {
        if (resolvedStyle == ConsoleBezelStyle.CUSTOM_PNG && !customImageUri.isNullOrBlank()) {
            customBitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(customImageUri)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, bounds)
                    }
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = BezelRepository.calculateInSampleSize(bounds, targetW, targetH)
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap()
                    }
                }.getOrNull()
            }
        } else {
            customBitmap = null
        }
    }

    val screenRects = remember(topScreenRect, bottomScreenRect, hybridTopScreenRect, hybridBottomScreenRect) {
        listOfNotNull(topScreenRect, bottomScreenRect, hybridTopScreenRect, hybridBottomScreenRect)
            .filter { it.width > 0 && it.height > 0 }
    }

    Box(modifier = modifier.onSizeChanged { viewportSize = it }) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val sx = if (surfaceWidth > 0) w / surfaceWidth.toFloat() else 1f
            val sy = if (surfaceHeight > 0) h / surfaceHeight.toFloat() else 1f

            val mappedScreens = screenRects.map { r ->
                androidx.compose.ui.geometry.Rect(
                    left = r.x * sx,
                    top = r.y * sy,
                    right = (r.x + r.width) * sx,
                    bottom = (r.y + r.height) * sy,
                )
            }

            // Cut out all active game screens so zero game pixels are ever covered
            val cutoutPath = Path().apply {
                for (sr in mappedScreens) {
                    addRoundRect(
                        RoundRect(
                            left = sr.left,
                            top = sr.top,
                            right = sr.right,
                            bottom = sr.bottom,
                            cornerRadius = CornerRadius(2f, 2f),
                        )
                    )
                }
            }

            clipPath(path = cutoutPath, clipOp = ClipOp.Difference) {
                val bmp = customBitmap ?: studioBezelAsset?.bitmap
                if (bmp != null) {
                    drawRect(color = resolvedStyle.bgBottom.copy(alpha = alpha), size = size)
                    val studioCutout = if (customBitmap == null) studioBezelAsset?.cutout else null
                    if (studioCutout != null && mappedScreens.isNotEmpty()) {
                        drawNineSliceFittedBezel(
                            image = bmp,
                            cutout = studioCutout,
                            mappedScreens = mappedScreens,
                            canvasW = w,
                            canvasH = h,
                            alpha = alpha * 0.94f,
                        )
                    } else {
                        drawAspectFittedBezel(
                            image = bmp,
                            canvasW = w,
                            canvasH = h,
                            alpha = alpha * 0.94f,
                        )
                    }
                } else {
                    drawProceduralBezel(
                        style = resolvedStyle,
                        system = effectiveSystem,
                        screens = mappedScreens,
                        alpha = alpha,
                    )
                }
            }

            // Crisp thin bezel lip framing each screen (drawn on the outer edge only)
            for (sr in mappedScreens) {
                val rim = max(1.5f, min(w, h) * 0.004f)
                drawRoundRect(
                    color = resolvedStyle.hardwareDark.copy(alpha = 0.85f * alpha),
                    topLeft = Offset(sr.left - rim, sr.top - rim),
                    size = Size(sr.width + rim * 2f, sr.height + rim * 2f),
                    cornerRadius = CornerRadius(rim * 1.5f, rim * 1.5f),
                    style = Stroke(width = rim * 1.4f),
                )
                drawRoundRect(
                    color = resolvedStyle.accentPrimary.copy(alpha = 0.42f * alpha),
                    topLeft = Offset(sr.left - rim * 1.8f, sr.top - rim * 1.8f),
                    size = Size(sr.width + rim * 3.6f, sr.height + rim * 3.6f),
                    cornerRadius = CornerRadius(rim * 2f, rim * 2f),
                    style = Stroke(width = max(1f, rim * 0.55f)),
                )
            }
        }
    }
}

private fun DrawScope.drawAspectFittedBezel(
    image: ImageBitmap,
    canvasW: Float,
    canvasH: Float,
    alpha: Float,
) {
    val imgW = image.width.toFloat().coerceAtLeast(1f)
    val imgH = image.height.toFloat().coerceAtLeast(1f)
    val scale = max(canvasW / imgW, canvasH / imgH)
    val dstW = (imgW * scale).roundToInt().coerceAtLeast(1)
    val dstH = (imgH * scale).roundToInt().coerceAtLeast(1)
    val dstX = ((canvasW - dstW) * 0.5f).roundToInt()
    val dstY = ((canvasH - dstH) * 0.5f).roundToInt()
    drawImage(
        image = image,
        dstOffset = IntOffset(dstX, dstY),
        dstSize = IntSize(dstW, dstH),
        alpha = alpha,
    )
}

private fun DrawScope.drawNineSliceFittedBezel(
    image: ImageBitmap,
    cutout: BezelManifestCutout,
    mappedScreens: List<androidx.compose.ui.geometry.Rect>,
    canvasW: Float,
    canvasH: Float,
    alpha: Float,
) {
    val imgW = image.width
    val imgH = image.height
    if (imgW <= 4 || imgH <= 4 || mappedScreens.isEmpty()) return

    if (mappedScreens.size >= 2) {
        val primary = mappedScreens[0]
        val secondary = mappedScreens[1]
        val dx = kotlin.math.abs(primary.center.x - secondary.center.x)
        val dy = kotlin.math.abs(primary.center.y - secondary.center.y)
        if (dy >= dx) {
            val (topScr, botScr) = if (primary.top <= secondary.top) primary to secondary else secondary to primary
            val midY = ((topScr.bottom + botScr.top) * 0.5f).coerceIn(0f, canvasH)
            clipRect(left = 0f, top = 0f, right = canvasW, bottom = midY) {
                drawSingleScreenNineSliceBezel(image, cutout, topScr, canvasW, canvasH, alpha)
            }
            clipRect(left = 0f, top = midY, right = canvasW, bottom = canvasH) {
                drawSingleScreenNineSliceBezel(image, cutout, botScr, canvasW, canvasH, alpha)
            }
        } else {
            val (leftScr, rightScr) = if (primary.left <= secondary.left) primary to secondary else secondary to primary
            val midX = ((leftScr.right + rightScr.left) * 0.5f).coerceIn(0f, canvasW)
            clipRect(left = 0f, top = 0f, right = midX, bottom = canvasH) {
                drawSingleScreenNineSliceBezel(image, cutout, leftScr, canvasW, canvasH, alpha)
            }
            clipRect(left = midX, top = 0f, right = canvasW, bottom = canvasH) {
                drawSingleScreenNineSliceBezel(image, cutout, rightScr, canvasW, canvasH, alpha)
            }
        }
        return
    }

    drawSingleScreenNineSliceBezel(image, cutout, mappedScreens[0], canvasW, canvasH, alpha)
}

private fun DrawScope.drawSingleScreenNineSliceBezel(
    image: ImageBitmap,
    cutout: BezelManifestCutout,
    screenRect: androidx.compose.ui.geometry.Rect,
    canvasW: Float,
    canvasH: Float,
    alpha: Float,
) {
    val imgW = image.width
    val imgH = image.height
    val uLeft = screenRect.left.roundToInt().coerceIn(0, canvasW.roundToInt())
    val uTop = screenRect.top.roundToInt().coerceIn(0, canvasH.roundToInt())
    val uRight = screenRect.right.roundToInt().coerceIn(uLeft, canvasW.roundToInt())
    val uBottom = screenRect.bottom.roundToInt().coerceIn(uTop, canvasH.roundToInt())

    val sx1 = (imgW * cutout.left).roundToInt().coerceIn(1, imgW - 2)
    val sx2 = (imgW * cutout.right).roundToInt().coerceIn(sx1 + 1, imgW - 1)
    val sy1 = (imgH * cutout.top).roundToInt().coerceIn(1, imgH - 2)
    val sy2 = (imgH * cutout.bottom).roundToInt().coerceIn(sy1 + 1, imgH - 1)

    val srcX = intArrayOf(0, sx1, sx2, imgW)
    val srcY = intArrayOf(0, sy1, sy2, imgH)
    val dstX = intArrayOf(0, uLeft, uRight, canvasW.roundToInt().coerceAtLeast(uRight))
    val dstY = intArrayOf(0, uTop, uBottom, canvasH.roundToInt().coerceAtLeast(uBottom))

    for (row in 0 until 3) {
        val sh = srcY[row + 1] - srcY[row]
        val dh = dstY[row + 1] - dstY[row]
        if (sh <= 0 || dh <= 0) continue
        for (col in 0 until 3) {
            if (row == 1 && col == 1) continue
            val sw = srcX[col + 1] - srcX[col]
            val dw = dstX[col + 1] - dstX[col]
            if (sw <= 0 || dw <= 0) continue
            drawImage(
                image = image,
                srcOffset = IntOffset(srcX[col], srcY[row]),
                srcSize = IntSize(sw, sh),
                dstOffset = IntOffset(dstX[col], dstY[row]),
                dstSize = IntSize(dw, dh),
                alpha = alpha,
            )
        }
    }
}

private fun DrawScope.drawProceduralBezel(
    style: ConsoleBezelStyle,
    system: BezelSystem,
    screens: List<androidx.compose.ui.geometry.Rect>,
    alpha: Float,
) {
    val w = size.width
    val h = size.height
    val isLandscape = w >= h

    // 1. Rich ambient studio backdrop
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                style.bgTop.copy(alpha = alpha),
                style.bgMid.copy(alpha = alpha),
                style.bgBottom.copy(alpha = alpha),
            )
        ),
        topLeft = Offset.Zero,
        size = size,
    )

    // 2. Art-mode signature pattern (blueprint grid, arcade scanlines, carbon weave, cyber 1995 grid, etc.)
    drawArtModePattern(style, alpha)

    // Bounding box of all active screens
    val unionLeft = screens.minOfOrNull { it.left } ?: (w * 0.18f)
    val unionRight = screens.maxOfOrNull { it.right } ?: (w * 0.82f)
    val unionTop = screens.minOfOrNull { it.top } ?: (h * 0.14f)
    val unionBottom = screens.maxOfOrNull { it.bottom } ?: (h * 0.86f)

    if (isLandscape) {
        drawLandscapeSideArtBezel(
            style = style,
            system = system,
            leftEdge = unionLeft,
            rightEdge = unionRight,
            alpha = alpha,
        )
    } else {
        drawPortraitBannerBezel(
            style = style,
            system = system,
            screens = screens,
            unionTop = unionTop,
            unionBottom = unionBottom,
            alpha = alpha,
        )
    }
}

private fun DrawScope.drawArtModePattern(style: ConsoleBezelStyle, alpha: Float) {
    val w = size.width
    val h = size.height
    val step = max(14f, min(w, h) * 0.045f)

    when (style.artMode) {
        BezelArtMode.BLUEPRINT -> {
            val minor = style.accentPrimary.copy(alpha = 0.11f * alpha)
            val major = style.accentPrimary.copy(alpha = 0.24f * alpha)
            var x = 0f
            var col = 0
            while (x <= w) {
                drawLine(if (col % 4 == 0) major else minor, Offset(x, 0f), Offset(x, h), strokeWidth = if (col % 4 == 0) 1.3f else 0.7f)
                x += step
                col++
            }
            var y = 0f
            var row = 0
            while (y <= h) {
                drawLine(if (row % 4 == 0) major else minor, Offset(0f, y), Offset(w, y), strokeWidth = if (row % 4 == 0) 1.3f else 0.7f)
                y += step
                row++
            }
        }
        BezelArtMode.RETRO_ARCADE -> {
            val scan = Color.Black.copy(alpha = 0.24f * alpha)
            var y = 0f
            val gap = max(4f, h * 0.012f)
            while (y < h) {
                drawLine(scan, Offset(0f, y), Offset(w, y), strokeWidth = gap * 0.4f)
                y += gap
            }
            // Diagonal neon accent bars
            drawLine(
                color = style.accentPrimary.copy(alpha = 0.28f * alpha),
                start = Offset(0f, h * 0.18f),
                end = Offset(w * 0.25f, 0f),
                strokeWidth = max(3f, min(w, h) * 0.014f),
            )
            drawLine(
                color = style.accentSecondary.copy(alpha = 0.28f * alpha),
                start = Offset(w * 0.75f, h),
                end = Offset(w, h * 0.82f),
                strokeWidth = max(3f, min(w, h) * 0.014f),
            )
        }
        BezelArtMode.CARBON_PRO -> {
            val lineCol = Color.White.copy(alpha = 0.055f * alpha)
            val diagStep = max(10f, min(w, h) * 0.025f)
            var d = -h
            while (d < w + h) {
                drawLine(lineCol, Offset(d, 0f), Offset(d + h, h), strokeWidth = diagStep * 0.22f)
                drawLine(Color.Black.copy(alpha = 0.20f * alpha), Offset(d + diagStep * 0.5f, 0f), Offset(d - h + diagStep * 0.5f, h), strokeWidth = diagStep * 0.22f)
                d += diagStep
            }
        }
        BezelArtMode.CRYSTAL_SMOKED -> {
            val sheen = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.14f * alpha),
                    Color.Transparent,
                    style.accentPrimary.copy(alpha = 0.12f * alpha),
                    Color.Transparent,
                ),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            )
            drawRect(brush = sheen, topLeft = Offset.Zero, size = size)
        }
        BezelArtMode.VINTAGE_POSTER -> {
            val dotCol = style.hardwareHighlight.copy(alpha = 0.12f * alpha)
            val r = max(1.2f, step * 0.08f)
            var y = step * 0.5f
            while (y < h) {
                var x = step * 0.5f
                while (x < w) {
                    drawCircle(dotCol, radius = r, center = Offset(x, y))
                    x += step
                }
                y += step
            }
        }
        BezelArtMode.CYBER_1995 -> {
            val grid = style.accentPrimary.copy(alpha = 0.28f * alpha)
            val horizon = h * 0.52f
            for (i in 0..8) {
                val t = i / 8f
                val y = horizon + (h - horizon) * t * t
                drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1.2f)
                val yTop = horizon - horizon * t * t
                drawLine(grid.copy(alpha = 0.14f * alpha), Offset(0f, yTop), Offset(w, yTop), strokeWidth = 1f)
            }
            for (i in -6..6) {
                val xBottom = w * 0.5f + i * (w * 0.16f)
                drawLine(grid, Offset(w * 0.5f, horizon), Offset(xBottom, h), strokeWidth = 1.1f)
            }
        }
        BezelArtMode.COLLECTOR_CRIMSON -> {
            // Subtle metallic gold framing stripes
            val gold = style.accentSecondary.copy(alpha = 0.30f * alpha)
            val inset = max(6f, min(w, h) * 0.02f)
            drawRect(gold, topLeft = Offset(inset, inset), size = Size(w - inset * 2f, h - inset * 2f), style = Stroke(width = 1.5f))
        }
        else -> {
            // Subtle brushed studio glow
            val glow = Brush.radialGradient(
                colors = listOf(style.accentPrimary.copy(alpha = 0.14f * alpha), Color.Transparent),
                center = Offset(w * 0.5f, h * 0.5f),
                radius = max(w, h) * 0.72f,
            )
            drawRect(brush = glow, topLeft = Offset.Zero, size = size)
        }
    }
}

internal const val bezelInvariantRailMinPx = 0f

private fun DrawScope.drawLandscapeSideArtBezel(
    style: ConsoleBezelStyle,
    system: BezelSystem,
    leftEdge: Float,
    rightEdge: Float,
    alpha: Float,
) {
    val w = size.width
    val h = size.height
    val leftPanelWidth = leftEdge.coerceAtLeast(bezelInvariantRailMinPx)
    val rightW = (w - rightEdge).coerceAtLeast(0f)

    // Left panel: controller hardware art + inner vertical brand ribbon (Screenshot-1 layout)
    if (leftPanelWidth >= 18f) {
        val ribbonW = (leftPanelWidth * 0.34f).coerceIn(14f, min(58f, leftPanelWidth * 0.55f))
        val artW = (leftPanelWidth - ribbonW).coerceAtLeast(0f)

        // Subtle panel sheen
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    style.bgTop.copy(alpha = 0.55f * alpha),
                    style.bgBottom.copy(alpha = 0.85f * alpha),
                ),
                startX = 0f,
                endX = leftPanelWidth,
            ),
            topLeft = Offset.Zero,
            size = Size(leftPanelWidth, h),
        )

        if (artW >= 10f) {
            drawLeftControllerIllustration(style, system, artW, h, alpha)
        }

        // Inner vertical brand ribbon (along right side of left bezel, touching screen edge)
        val ribbonX = leftPanelWidth - ribbonW
        drawVerticalBrandRibbon(
            style = style,
            system = system,
            x = ribbonX,
            width = ribbonW,
            height = h,
            rotateCounterClockwise = true,
            alpha = alpha,
        )
    }

    // Right panel: inner vertical brand ribbon + right console hardware art (Screenshot-1 layout)
    if (rightW >= 18f) {
        val ribbonW = (rightW * 0.34f).coerceIn(14f, min(58f, rightW * 0.55f))
        val artStartX = rightEdge + ribbonW
        val artW = (rightW - ribbonW).coerceAtLeast(0f)

        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    style.bgBottom.copy(alpha = 0.85f * alpha),
                    style.bgTop.copy(alpha = 0.55f * alpha),
                ),
                startX = rightEdge,
                endX = w,
            ),
            topLeft = Offset(rightEdge, 0f),
            size = Size(rightW, h),
        )

        if (artW >= 10f) {
            drawRightConsoleIllustration(style, system, artStartX, artW, h, alpha)
        }

        // Inner vertical brand ribbon (along left side of right bezel, touching screen edge)
        drawVerticalBrandRibbon(
            style = style,
            system = system,
            x = rightEdge,
            width = ribbonW,
            height = h,
            rotateCounterClockwise = false,
            alpha = alpha,
        )
    }
}

private fun DrawScope.drawVerticalBrandRibbon(
    style: ConsoleBezelStyle,
    system: BezelSystem,
    x: Float,
    width: Float,
    height: Float,
    rotateCounterClockwise: Boolean,
    alpha: Float,
) {
    // Ribbon backdrop strip
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                style.ribbonBg.copy(alpha = 0.92f * alpha),
                style.ribbonBg.copy(alpha = 0.78f * alpha),
                style.ribbonBg.copy(alpha = 0.92f * alpha),
            )
        ),
        topLeft = Offset(x, 0f),
        size = Size(width, height),
    )

    // Thin contrasting border on both sides of the ribbon
    val borderCol = style.ribbonBorder.copy(alpha = 0.85f * alpha)
    drawLine(borderCol, Offset(x, 0f), Offset(x, height), strokeWidth = max(1.2f, width * 0.055f))
    drawLine(borderCol, Offset(x + width, 0f), Offset(x + width, height), strokeWidth = max(1.2f, width * 0.055f))

    // Centered pill emblem inside the ribbon (like the red/white Nintendo oval in Screenshot 1)
    val cx = x + width * 0.5f
    val cy = height * 0.34f
    val pillW = width * 0.62f
    val pillH = min(height * 0.34f, width * 3.1f)
    drawRoundRect(
        color = style.ribbonBorder.copy(alpha = 0.94f * alpha),
        topLeft = Offset(cx - pillW * 0.5f, cy - pillH * 0.5f),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(pillW * 0.5f, pillW * 0.5f),
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.92f * alpha),
        topLeft = Offset(cx - pillW * 0.42f, cy - pillH * 0.46f),
        size = Size(pillW * 0.84f, pillH * 0.92f),
        cornerRadius = CornerRadius(pillW * 0.42f, pillW * 0.42f),
        style = Stroke(width = max(1f, width * 0.04f)),
    )

    // Rotated brand typography inside ribbon via nativeCanvas
    val nc = drawContext.canvas.nativeCanvas
    val brandTextSize = (width * 0.28f).coerceIn(7f, 18f)
    val subTextSize = (width * 0.24f).coerceIn(6.5f, 15f)

    val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.White.copy(alpha = alpha).toArgb()
        textSize = brandTextSize
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val systemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = style.ribbonText.copy(alpha = alpha).toArgb()
        textSize = subTextSize
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.08f
    }

    nc.save()
    nc.translate(cx, cy)
    nc.rotate(if (rotateCounterClockwise) -90f else 90f)
    val fm1 = brandPaint.fontMetrics
    nc.drawText(system.brandTop, 0f, -(fm1.ascent + fm1.descent) * 0.5f, brandPaint)
    nc.restore()

    // System model name below the pill
    val subCy = height * 0.68f
    nc.save()
    nc.translate(cx, subCy)
    nc.rotate(if (rotateCounterClockwise) -90f else 90f)
    val fm2 = systemPaint.fontMetrics
    nc.drawText(system.brandBottom, 0f, -(fm2.ascent + fm2.descent) * 0.5f, systemPaint)
    nc.restore()
}

private fun DrawScope.drawLeftControllerIllustration(
    style: ConsoleBezelStyle,
    system: BezelSystem,
    artW: Float,
    h: Float,
    alpha: Float,
) {
    // Angled handheld left side / controller silhouette just like Screenshot 1's left NES controller
    val cx = artW * 0.45f
    val cy = h * 0.56f
    val bodyW = artW * 1.15f
    val bodyH = h * 0.72f

    rotate(degrees = -12f, pivot = Offset(cx, cy)) {
        // Drop shadow
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.42f * alpha),
            topLeft = Offset(cx - bodyW * 0.52f + 4f, cy - bodyH * 0.48f + 6f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(bodyW * 0.16f, bodyW * 0.16f),
        )
        // Outer hardware body
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    style.hardwareHighlight.copy(alpha = 0.90f * alpha),
                    style.hardwareBody.copy(alpha = 0.95f * alpha),
                    style.hardwareDark.copy(alpha = 0.95f * alpha),
                ),
                start = Offset(cx - bodyW * 0.5f, cy - bodyH * 0.5f),
                end = Offset(cx + bodyW * 0.5f, cy + bodyH * 0.5f),
            ),
            topLeft = Offset(cx - bodyW * 0.55f, cy - bodyH * 0.5f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(bodyW * 0.16f, bodyW * 0.16f),
        )
        drawRoundRect(
            color = style.accentPrimary.copy(alpha = 0.45f * alpha),
            topLeft = Offset(cx - bodyW * 0.55f, cy - bodyH * 0.5f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(bodyW * 0.16f, bodyW * 0.16f),
            style = Stroke(width = max(1.2f, artW * 0.025f)),
        )

        if (system == BezelSystem.VIRTUAL_BOY) {
            // Virtual Boy dual-grip left controller with iconic twin D-Pad & red accent ring
            val padY = cy - bodyH * 0.12f
            val padR = min(artW, h) * 0.22f
            drawCircle(style.hardwareDark.copy(alpha = 0.92f * alpha), radius = padR * 1.15f, center = Offset(cx, padY))
            drawDpad(Offset(cx, padY), padR * 0.85f, style.accentPrimary.copy(alpha = 0.9f * alpha), style.hardwareDark.copy(alpha = alpha))
            // SELECT / START diagonal pills
            drawRoundRect(
                color = style.accentPrimary.copy(alpha = 0.85f * alpha),
                topLeft = Offset(cx - padR * 0.65f, cy + bodyH * 0.14f),
                size = Size(padR * 1.3f, padR * 0.34f),
                cornerRadius = CornerRadius(padR * 0.17f, padR * 0.17f),
            )
            drawRoundRect(
                color = style.hardwareDark.copy(alpha = 0.9f * alpha),
                topLeft = Offset(cx - padR * 0.55f, cy + bodyH * 0.24f),
                size = Size(padR * 1.1f, padR * 0.30f),
                cornerRadius = CornerRadius(padR * 0.15f, padR * 0.15f),
            )
        } else {
            // Circle Pad on top + D-Pad below
            val circleCenter = Offset(cx + bodyW * 0.04f, cy - bodyH * 0.18f)
            val circleR = min(artW * 0.28f, h * 0.11f).coerceAtLeast(6f)
            drawCircle(style.hardwareDark.copy(alpha = 0.85f * alpha), radius = circleR * 1.24f, center = circleCenter)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        style.hardwareHighlight.copy(alpha = 0.95f * alpha),
                        style.hardwareBody.copy(alpha = 0.95f * alpha),
                    ),
                    center = Offset(circleCenter.x - circleR * 0.25f, circleCenter.y - circleR * 0.25f),
                    radius = circleR * 1.4f,
                ),
                radius = circleR,
                center = circleCenter,
            )
            drawCircle(
                color = style.accentPrimary.copy(alpha = 0.5f * alpha),
                radius = circleR * 0.68f,
                center = circleCenter,
                style = Stroke(width = max(1f, circleR * 0.09f)),
            )

            // D-Pad below Circle Pad
            val dpadCenter = Offset(cx + bodyW * 0.04f, cy + bodyH * 0.16f)
            val dpadSize = circleR * 0.95f
            drawDpad(dpadCenter, dpadSize, style.hardwareDark.copy(alpha = 0.95f * alpha), style.hardwareHighlight.copy(alpha = 0.5f * alpha))

            // Power / Wireless LED dot
            drawCircle(
                color = style.accentPrimary.copy(alpha = 0.95f * alpha),
                radius = max(2f, circleR * 0.16f),
                center = Offset(cx - bodyW * 0.22f, cy + bodyH * 0.36f),
            )
        }
    }
}

private fun DrawScope.drawRightConsoleIllustration(
    style: ConsoleBezelStyle,
    system: BezelSystem,
    startX: Float,
    artW: Float,
    h: Float,
    alpha: Float,
) {
    val cx = startX + artW * 0.55f
    val cy = h * 0.55f
    val bodyW = artW * 1.15f
    val bodyH = h * 0.72f

    rotate(degrees = 11f, pivot = Offset(cx, cy)) {
        // Shadow
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.42f * alpha),
            topLeft = Offset(cx - bodyW * 0.48f - 4f, cy - bodyH * 0.48f + 6f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(bodyW * 0.15f, bodyW * 0.15f),
        )
        // Main console shell
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    style.hardwareBody.copy(alpha = 0.96f * alpha),
                    style.hardwareDark.copy(alpha = 0.96f * alpha),
                ),
                start = Offset(cx - bodyW * 0.5f, cy - bodyH * 0.5f),
                end = Offset(cx + bodyW * 0.5f, cy + bodyH * 0.5f),
            ),
            topLeft = Offset(cx - bodyW * 0.45f, cy - bodyH * 0.5f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(bodyW * 0.15f, bodyW * 0.15f),
        )
        drawRoundRect(
            color = style.accentPrimary.copy(alpha = 0.5f * alpha),
            topLeft = Offset(cx - bodyW * 0.45f, cy - bodyH * 0.5f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(bodyW * 0.15f, bodyW * 0.15f),
            style = Stroke(width = max(1.2f, artW * 0.025f)),
        )

        when (system) {
            BezelSystem.VIRTUAL_BOY -> {
                // Iconic Virtual Boy red optical goggle visor + metallic bipod legs
                val visorW = bodyW * 0.78f
                val visorH = bodyH * 0.34f
                drawRoundRect(
                    color = style.accentPrimary.copy(alpha = 0.9f * alpha),
                    topLeft = Offset(cx - visorW * 0.42f, cy - bodyH * 0.34f),
                    size = Size(visorW, visorH),
                    cornerRadius = CornerRadius(visorH * 0.25f, visorH * 0.25f),
                )
                // Eyepiece rubber shade
                drawRoundRect(
                    color = Color(0xFF0A0A0D).copy(alpha = 0.95f * alpha),
                    topLeft = Offset(cx - visorW * 0.32f, cy - bodyH * 0.26f),
                    size = Size(visorW * 0.64f, visorH * 0.52f),
                    cornerRadius = CornerRadius(visorH * 0.2f, visorH * 0.2f),
                )
                // Bipod stand legs
                val legCol = Color(0xFFCBD5E1).copy(alpha = 0.85f * alpha)
                val legW = max(2.5f, artW * 0.06f)
                drawLine(legCol, Offset(cx - visorW * 0.10f, cy), Offset(cx - visorW * 0.28f, cy + bodyH * 0.36f), strokeWidth = legW, cap = StrokeCap.Round)
                drawLine(legCol, Offset(cx + visorW * 0.10f, cy), Offset(cx + visorW * 0.26f, cy + bodyH * 0.36f), strokeWidth = legW, cap = StrokeCap.Round)
            }
            BezelSystem.NEW_THREEDS -> {
                // C-Stick nub + classic Super Famicom 4-color ABXY buttons
                val cPos = Offset(cx - bodyW * 0.12f, cy - bodyH * 0.20f)
                val cR = max(3.5f, min(artW, h) * 0.06f)
                drawCircle(style.hardwareHighlight.copy(alpha = 0.9f * alpha), radius = cR, center = cPos)
                drawAbxyDiamond(
                    center = Offset(cx - bodyW * 0.04f, cy + bodyH * 0.06f),
                    spread = min(artW * 0.24f, h * 0.09f).coerceAtLeast(5f),
                    sfcColors = true,
                    accent = style.accentPrimary,
                    dark = style.hardwareDark,
                    alpha = alpha,
                )
            }
            else -> {
                // Classic 3DS / 2DS ABXY cluster + 3D/volume accent ridge
                drawRoundRect(
                    color = style.accentPrimary.copy(alpha = 0.72f * alpha),
                    topLeft = Offset(cx - bodyW * 0.32f, cy - bodyH * 0.32f),
                    size = Size(max(4f, bodyW * 0.09f), bodyH * 0.24f),
                    cornerRadius = CornerRadius(4f, 4f),
                )
                drawAbxyDiamond(
                    center = Offset(cx - bodyW * 0.04f, cy + bodyH * 0.06f),
                    spread = min(artW * 0.24f, h * 0.09f).coerceAtLeast(5f),
                    sfcColors = false,
                    accent = style.accentPrimary,
                    dark = style.hardwareDark,
                    alpha = alpha,
                )
            }
        }
    }
}

private fun DrawScope.drawPortraitBannerBezel(
    style: ConsoleBezelStyle,
    system: BezelSystem,
    screens: List<androidx.compose.ui.geometry.Rect>,
    unionTop: Float,
    unionBottom: Float,
    alpha: Float,
) {
    val w = size.width
    val h = size.height

    // 1. Top decorative header banner (auto-scaled to available top bezel height)
    if (unionTop >= 18f) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    style.bgTop.copy(alpha = 0.92f * alpha),
                    style.bgBottom.copy(alpha = 0.78f * alpha),
                ),
                startY = 0f,
                endY = unionTop,
            ),
            topLeft = Offset.Zero,
            size = Size(w, unionTop),
        )

        val bannerH = (unionTop * 0.56f).coerceIn(14f, 44f)
        val bannerW = (w * 0.76f).coerceIn(90f, w - 16f)
        val bx = (w - bannerW) * 0.5f
        val by = (unionTop - bannerH) * 0.5f

        drawRoundRect(
            color = style.ribbonBg.copy(alpha = 0.92f * alpha),
            topLeft = Offset(bx, by),
            size = Size(bannerW, bannerH),
            cornerRadius = CornerRadius(bannerH * 0.5f, bannerH * 0.5f),
        )
        drawRoundRect(
            color = style.ribbonBorder.copy(alpha = 0.92f * alpha),
            topLeft = Offset(bx, by),
            size = Size(bannerW, bannerH),
            cornerRadius = CornerRadius(bannerH * 0.5f, bannerH * 0.5f),
            style = Stroke(width = max(1.2f, bannerH * 0.07f)),
        )

        // Decorative speaker grille dots flanking the top banner
        val dotR = max(1.2f, bannerH * 0.07f)
        for (side in listOf(-1, 1)) {
            val baseX = if (side < 0) bx * 0.5f else w - bx * 0.5f
            if (bx >= 16f) {
                for (i in -1..1) {
                    drawCircle(
                        color = style.accentPrimary.copy(alpha = 0.6f * alpha),
                        radius = dotR,
                        center = Offset(baseX, unionTop * 0.5f + i * dotR * 3.4f),
                    )
                }
            }
        }

        // Crisp system title inside top banner
        val nc = drawContext.canvas.nativeCanvas
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = style.ribbonText.copy(alpha = alpha).toArgb()
            textSize = (bannerH * 0.52f).coerceIn(8f, 18f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.06f
        }
        val fm = paint.fontMetrics
        nc.drawText(
            "${system.brandTop} ${system.brandBottom}",
            w * 0.5f,
            by + bannerH * 0.5f - (fm.ascent + fm.descent) * 0.5f,
            paint,
        )
    }

    // 2. Center hinge strip between top and bottom screens if dual-screen vertical layout has a gap
    if (screens.size >= 2) {
        val sorted = screens.sortedBy { it.top }
        val gapTop = sorted[0].bottom
        val gapBottom = sorted[1].top
        val gapH = gapBottom - gapTop
        if (gapH >= 8f) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        style.hardwareDark.copy(alpha = 0.90f * alpha),
                        style.hardwareHighlight.copy(alpha = 0.52f * alpha),
                        style.hardwareDark.copy(alpha = 0.90f * alpha),
                    ),
                    startY = gapTop,
                    endY = gapBottom,
                ),
                topLeft = Offset(0f, gapTop),
                size = Size(w, gapH),
            )
            // Center LED / hinge accent bar
            val barW = w * 0.34f
            drawRoundRect(
                color = style.accentPrimary.copy(alpha = 0.65f * alpha),
                topLeft = Offset((w - barW) * 0.5f, gapTop + gapH * 0.38f),
                size = Size(barW, max(2f, gapH * 0.24f)),
                cornerRadius = CornerRadius(4f, 4f),
            )
        }
    }

    // 3. Bottom hardware art deck below the lower screen (subtle so touch controls stay readable!)
    val bottomH = (h - unionBottom).coerceAtLeast(0f)
    if (bottomH >= 24f) {
        val deckY = unionBottom + bottomH * 0.14f
        val deckH = bottomH * 0.72f
        val emblemScale = min(w * 0.13f, deckH * 0.36f).coerceIn(8f, 38f)

        // Left decorative subtle D-pad emblem
        drawDpad(
            center = Offset(w * 0.18f, deckY + deckH * 0.5f),
            armSize = emblemScale,
            fill = style.hardwareHighlight.copy(alpha = 0.22f * alpha),
            stroke = style.accentPrimary.copy(alpha = 0.30f * alpha),
        )
        // Right decorative subtle ABXY emblem
        drawAbxyDiamond(
            center = Offset(w * 0.82f, deckY + deckH * 0.5f),
            spread = emblemScale * 0.72f,
            sfcColors = system == BezelSystem.NEW_THREEDS,
            accent = style.accentPrimary,
            dark = style.hardwareHighlight,
            alpha = 0.32f * alpha,
        )
        // Center metallic system nameplate along bottom edge
        val pillH = min(22f, deckH * 0.28f).coerceAtLeast(10f)
        val pillW = min(w * 0.42f, 180f)
        val px = (w - pillW) * 0.5f
        val py = h - pillH - max(6f, bottomH * 0.08f)
        drawRoundRect(
            color = style.ribbonBg.copy(alpha = 0.25f * alpha),
            topLeft = Offset(px, py),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillH * 0.5f, pillH * 0.5f),
        )
        drawRoundRect(
            color = style.accentPrimary.copy(alpha = 0.45f * alpha),
            topLeft = Offset(px, py),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillH * 0.5f, pillH * 0.5f),
            style = Stroke(width = 1f),
        )
        val nc = drawContext.canvas.nativeCanvas
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = style.accentPrimary.copy(alpha = 0.85f * alpha).toArgb()
            textSize = (pillH * 0.56f).coerceIn(7f, 13f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.12f
        }
        val fm = paint.fontMetrics
        nc.drawText(system.shortCode, w * 0.5f, py + pillH * 0.5f - (fm.ascent + fm.descent) * 0.5f, paint)
    }

    // 4. Thin glowing vertical side accent rails
    val railW = max(2f, w * 0.012f)
    drawRect(
        color = style.accentPrimary.copy(alpha = 0.28f * alpha),
        topLeft = Offset(0f, 0f),
        size = Size(railW, h),
    )
    drawRect(
        color = style.accentPrimary.copy(alpha = 0.28f * alpha),
        topLeft = Offset(w - railW, 0f),
        size = Size(railW, h),
    )
}

private fun DrawScope.drawDpad(center: Offset, armSize: Float, fill: Color, stroke: Color) {
    val t = armSize * 0.36f
    drawRoundRect(
        color = fill,
        topLeft = Offset(center.x - armSize, center.y - t),
        size = Size(armSize * 2f, t * 2f),
        cornerRadius = CornerRadius(t * 0.35f, t * 0.35f),
    )
    drawRoundRect(
        color = fill,
        topLeft = Offset(center.x - t, center.y - armSize),
        size = Size(t * 2f, armSize * 2f),
        cornerRadius = CornerRadius(t * 0.35f, t * 0.35f),
    )
    drawCircle(color = stroke, radius = t * 0.55f, center = center, style = Stroke(width = max(1f, t * 0.15f)))
}

private fun DrawScope.drawAbxyDiamond(
    center: Offset,
    spread: Float,
    sfcColors: Boolean,
    accent: Color,
    dark: Color,
    alpha: Float,
) {
    val btnR = max(3f, spread * 0.38f)
    val positions = listOf(
        Offset(center.x, center.y - spread), // X (top)
        Offset(center.x + spread, center.y), // A (right)
        Offset(center.x, center.y + spread), // B (bottom)
        Offset(center.x - spread, center.y), // Y (left)
    )
    val fills = if (sfcColors) {
        listOf(Color(0xFF2563EB), Color(0xFFDC2626), Color(0xFFEAB308), Color(0xFF16A34A))
    } else {
        listOf(dark, accent, dark, dark)
    }
    for (i in positions.indices) {
        drawCircle(color = fills[i].copy(alpha = 0.92f * alpha), radius = btnR, center = positions[i])
        drawCircle(
            color = Color.White.copy(alpha = 0.35f * alpha),
            radius = btnR,
            center = positions[i],
            style = Stroke(width = max(0.8f, btnR * 0.16f)),
        )
    }
}
