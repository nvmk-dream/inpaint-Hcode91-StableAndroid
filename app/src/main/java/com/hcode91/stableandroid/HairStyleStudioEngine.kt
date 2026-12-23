package com.hcode91.stableandroid

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Option 1 Offline AI Hairstyle Try-On engine:
 *  - Uses existing ONNX Runtime (1.28.0) with Xenova/face-parsing (SegFormer 19-class, ~85 MB).
 *  - Builds a dilated Hair Edit Mask (so long hair -> short bob erases old hair cleanly)
 *    minus a protected Face Mask (skin/eyes/brows/nose/mouth/lips stay locked).
 *  - Provides feathered Original-Face composite and an in-memory per-photo result cache
 *    so previously generated presets switch instantaneously.
 */
object HairStyleStudioEngine {

    private const val PARSE_SIDE = 512
    private const val MAX_CACHE_ENTRIES = 8

    // Exact id2label mapping from Xenova/face-parsing config.json
    private const val CLS_BACKGROUND = 0
    private const val CLS_SKIN = 1
    private const val CLS_NOSE = 2
    private const val CLS_EYE_G = 3
    private const val CLS_L_EYE = 4
    private const val CLS_R_EYE = 5
    private const val CLS_L_BROW = 6
    private const val CLS_R_BROW = 7
    private const val CLS_L_EAR = 8
    private const val CLS_R_EAR = 9
    private const val CLS_MOUTH = 10
    private const val CLS_U_LIP = 11
    private const val CLS_L_LIP = 12
    private const val CLS_HAIR = 13
    private const val CLS_HAT = 14
    private const val CLS_EAR_R = 15
    private const val CLS_NECK_L = 16
    private const val CLS_NECK = 17
    private const val CLS_CLOTH = 18

    data class HairPreset(
        val id: String,
        val label: String,
        val shortLabel: String,
        val emoji: String,
        val accentColor: Int,
        val prompt: String,
        val needsForeheadAccessory: Boolean = false,
        val expandForFlow: Boolean = false,
        val recommendedStrength: Float = 0.84f,
    )

    val presets: List<HairPreset> = listOf(
        HairPreset(
            id = "messy_bun",
            label = "Messy High Bun",
            shortLabel = "Bun",
            emoji = "🎀",
            accentColor = 0xFF6366F1.toInt(),
            prompt = "messy high bun updo hairstyle, loose wispy face-framing strands, natural silky dark hair, realistic hair texture and soft volume, matching original lighting, photorealistic",
            recommendedStrength = 0.84f,
        ),
        HairPreset(
            id = "wavy_jasmine",
            label = "Wavy + Jasmine",
            shortLabel = "Wavy",
            emoji = "🌸",
            accentColor = 0xFFEC4899.toInt(),
            prompt = "soft wavy flowing black hair with fresh white jasmine gajra flowers tucked neatly behind ears, natural glossy hair strands, matching original lighting, South Indian portrait, photorealistic",
            expandForFlow = true,
            recommendedStrength = 0.84f,
        ),
        HairPreset(
            id = "jasmine_jadai",
            label = "Jasmine Jadai",
            shortLabel = "Jadai",
            emoji = "🌼",
            accentColor = 0xFF10B981.toInt(),
            prompt = "long traditional South Indian braided hair jadai wrapped with thick fresh white jasmine flowers garland, neat center parting, silky natural black braid draping over shoulder, matching original lighting, photorealistic",
            expandForFlow = true,
            recommendedStrength = 0.86f,
        ),
        HairPreset(
            id = "bridal_gajra",
            label = "Bridal + Tikka",
            shortLabel = "Bridal",
            emoji = "👑",
            accentColor = 0xFFF59E0B.toInt(),
            prompt = "elaborate South Indian bridal hair updo bun decorated with lush white jasmine gajra flowers garland and delicate gold maang tikka jewelry at the forehead center parting, realistic natural hair, matching original lighting, photorealistic",
            needsForeheadAccessory = true,
            expandForFlow = true,
            recommendedStrength = 0.86f,
        ),
        HairPreset(
            id = "long_straight",
            label = "Long Straight",
            shortLabel = "Straight",
            emoji = "✨",
            accentColor = 0xFF0EA5E9.toInt(),
            prompt = "long sleek straight glossy black hair falling smoothly past shoulders, clean soft center part, natural realistic hair strands, matching original lighting, photorealistic",
            expandForFlow = true,
            recommendedStrength = 0.84f,
        ),
        HairPreset(
            id = "short_bob",
            label = "Layered Bob",
            shortLabel = "Bob",
            emoji = "💇",
            accentColor = 0xFF8B5CF6.toInt(),
            prompt = "chic shoulder-length layered bob haircut with soft inward curled ends, airy natural volume, clean natural background behind neck and shoulders, matching original lighting, photorealistic",
            expandForFlow = false,
            recommendedStrength = 0.88f,
        ),
    )

    const val NEGATIVE_PROMPT =
        "blurry, distorted face, altered facial features, different person, plastic hair, wig line, helmet hair, extra faces, deformed eyes, bad skin, watermark, text, low quality, cartoon, painting"

    data class HairMasks(
        val editMask: Bitmap,
        val faceProtectMask: Bitmap,
        val hairCoveragePercent: Float,
    ) {
        fun recycle() {
            if (!editMask.isRecycled) editMask.recycle()
            if (!faceProtectMask.isRecycled) faceProtectMask.recycle()
        }
    }

    private data class ParsedLabels(
        val key: String,
        val origW: Int,
        val origH: Int,
        val gridW: Int,
        val gridH: Int,
        val classes: ByteArray,
    )

    @Volatile
    private var lastParsed: ParsedLabels? = null

    private val resultCache = object : LinkedHashMap<String, Bitmap>(MAX_CACHE_ENTRIES + 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            if (size > MAX_CACHE_ENTRIES) {
                eldest?.value?.let { if (!it.isRecycled) it.recycle() }
                return true
            }
            return false
        }
    }

    fun isInstalled(ctx: Context): Boolean = ModelDownloader.isDownloaded(ctx, ModelDownloader.faceParser)

    fun photoKey(image: Bitmap): String =
        "${System.identityHashCode(image)}_${image.width}x${image.height}_${image.generationId}"

    fun getCachedResult(photoKey: String, presetId: String): Bitmap? {
        synchronized(resultCache) {
            val bmp = resultCache["$photoKey::$presetId"]
            return if (bmp != null && !bmp.isRecycled) bmp else null
        }
    }

    fun putCachedResult(photoKey: String, presetId: String, bmp: Bitmap) {
        synchronized(resultCache) {
            val copy = bmp.copy(Bitmap.Config.ARGB_8888, false)
            resultCache.put("$photoKey::$presetId", copy)?.let { old ->
                if (old !== copy && !old.isRecycled) old.recycle()
            }
        }
    }

    fun cachedPresetIds(photoKey: String): Set<String> {
        synchronized(resultCache) {
            val prefix = "$photoKey::"
            return resultCache.entries
                .filter { it.key.startsWith(prefix) && !it.value.isRecycled }
                .map { it.key.removePrefix(prefix) }
                .toSet()
        }
    }

    fun clearCache() {
        lastParsed = null
        synchronized(resultCache) {
            resultCache.values.forEach { if (!it.isRecycled) it.recycle() }
            resultCache.clear()
        }
    }

    /**
     * Parses hair/face/neck/cloth classes using Xenova/face-parsing ONNX (SegFormer quantized).
     * Result is cached per photo so switching presets does not re-run ONNX segmentation.
     */
    fun parseHairAndFace(
        ctx: Context,
        image: Bitmap,
        preset: HairPreset,
        threads: Int,
        onStage: (String) -> Unit = {},
    ): HairMasks {
        if (!isInstalled(ctx)) {
            throw IllegalStateException("Hair & Face Parser model not downloaded yet (85 MB)")
        }
        val key = photoKey(image)
        val parsed = lastParsed?.takeIf { it.key == key } ?: run {
            onStage("💇 Parsing hair & face (ONNX)…")
            runFaceParserOnnx(ctx, image, key, threads).also { lastParsed = it }
        }
        onStage("💇 Building Hair Mask & Face Lock…")
        return buildMasksFromLabels(parsed, preset)
    }

    private fun runFaceParserOnnx(
        ctx: Context,
        image: Bitmap,
        key: String,
        threads: Int,
    ): ParsedLabels {
        val modelFile = ModelDownloader.targetFile(ctx, ModelDownloader.faceParser)
        val resized = Bitmap.createScaledBitmap(image, PARSE_SIDE, PARSE_SIDE, true)
        val px = IntArray(PARSE_SIDE * PARSE_SIDE)
        resized.getPixels(px, 0, PARSE_SIDE, 0, 0, PARSE_SIDE, PARSE_SIDE)
        if (resized !== image) resized.recycle()

        val plane = PARSE_SIDE * PARSE_SIDE
        val input = FloatArray(3 * plane)
        val mR = 0.485f; val mG = 0.456f; val mB = 0.406f
        val sR = 0.229f; val sG = 0.224f; val sB = 0.225f
        for (i in 0 until plane) {
            val c = px[i]
            input[i] = (((c shr 16) and 0xFF) / 255f - mR) / sR
            input[plane + i] = (((c shr 8) and 0xFF) / 255f - mG) / sG
            input[2 * plane + i] = ((c and 0xFF) / 255f - mB) / sB
        }

        val env = OrtEnvironment.getEnvironment()
        var outH = 128
        var outW = 128
        val classes: ByteArray

        OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(threads.coerceIn(1, 6))
            env.createSession(modelFile.absolutePath, opts).use { sess ->
                val inName = sess.inputNames.firstOrNull() ?: "pixel_values"
                OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(input),
                    longArrayOf(1L, 3L, PARSE_SIDE.toLong(), PARSE_SIDE.toLong())
                ).use { t ->
                    sess.run(mapOf(inName to t)).use { res ->
                        val outTensor = res[0] as OnnxTensor
                        val shape = outTensor.info.shape
                        val numClasses = if (shape.size >= 4) shape[1].toInt() else 19
                        outH = if (shape.size >= 4) shape[2].toInt() else 128
                        outW = if (shape.size >= 4) shape[3].toInt() else 128
                        val spatial = outH * outW
                        val logits = FloatArray(numClasses * spatial)
                        outTensor.floatBuffer.get(logits)

                        classes = ByteArray(spatial)
                        for (i in 0 until spatial) {
                            var bestC = 0
                            var bestV = logits[i]
                            for (c in 1 until numClasses) {
                                val v = logits[c * spatial + i]
                                if (v > bestV) {
                                    bestV = v
                                    bestC = c
                                }
                            }
                            classes[i] = bestC.toByte()
                        }
                    }
                }
            }
        }
        return ParsedLabels(key, image.width, image.height, outW, outH, classes)
    }

    private fun buildMasksFromLabels(parsed: ParsedLabels, preset: HairPreset): HairMasks {
        val gw = parsed.gridW
        val gh = parsed.gridH
        val raw = parsed.classes
        val total = gw * gh

        val hairBin = BooleanArray(total)
        val faceBin = BooleanArray(total)
        val hardKeep = BooleanArray(total)
        var hairCount = 0

        for (i in 0 until total) {
            val c = raw[i].toInt() and 0xFF
            if (c == CLS_HAIR || c == CLS_HAT) {
                hairBin[i] = true
                hairCount++
            }
            // Core facial features (100% locked)
            if (c == CLS_SKIN || c == CLS_NOSE || c == CLS_EYE_G || c == CLS_L_EYE || c == CLS_R_EYE ||
                c == CLS_L_BROW || c == CLS_R_BROW || c == CLS_MOUTH || c == CLS_U_LIP || c == CLS_L_LIP
            ) {
                faceBin[i] = true
                hardKeep[i] = true
            }
            if (c == CLS_NECK_L || c == CLS_CLOTH || c == CLS_EAR_R) {
                hardKeep[i] = true
            }
            if (!preset.expandForFlow && c == CLS_NECK) {
                hardKeep[i] = true
            }
        }

        // If segmentation barely found hair, widen around upper-head perimeter safely
        val hairPct = (hairCount * 100f) / total.coerceAtLeast(1)
        val editRadius = max(3, (max(gw, gh) * if (preset.expandForFlow) 0.085f else 0.055f).roundToInt())
        val editDilated = dilate(hairBin, gw, gh, editRadius)

        // Slight top margin for buns/floral garlands above crown
        val crownLift = if (preset.expandForFlow || preset.id == "messy_bun") max(3, (gh * 0.06f).roundToInt()) else 0
        if (crownLift > 0) {
            val copy = editDilated.copyOf()
            for (y in crownLift until gh) {
                val srcRow = y * gw
                val dstRow = (y - crownLift) * gw
                for (x in 0 until gw) {
                    if (copy[srcRow + x]) editDilated[dstRow + x] = true
                }
            }
        }

        // Optional small upper-forehead allowance for maang tikka on bridal style
        var minFaceY = gh
        var maxFaceY = 0
        var minFaceX = gw
        var maxFaceX = 0
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                if (faceBin[y * gw + x]) {
                    if (y < minFaceY) minFaceY = y
                    if (y > maxFaceY) maxFaceY = y
                    if (x < minFaceX) minFaceX = x
                    if (x > maxFaceX) maxFaceX = x
                }
            }
        }
        val faceH = (maxFaceY - minFaceY).coerceAtLeast(1)
        val faceCenterX = (minFaceX + maxFaceX) / 2
        val tikkaHalfW = max(3, ((maxFaceX - minFaceX) * 0.14f).roundToInt())
        val tikkaBottomY = minFaceY + (faceH * 0.24f).roundToInt()

        // Slight erosion on faceProtect keeps hairline transition crisp while locking eyes/nose/lips/skin
        val faceProtect = BooleanArray(total)
        val editGrid = BooleanArray(total)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val idx = y * gw + x
                val inTikkaZone = preset.needsForeheadAccessory &&
                    y in max(0, minFaceY - 2)..tikkaBottomY &&
                    x in (faceCenterX - tikkaHalfW)..(faceCenterX + tikkaHalfW)
                val isHardFace = hardKeep[idx] && !inTikkaZone
                faceProtect[idx] = faceBin[idx] && !inTikkaZone
                editGrid[idx] = editDilated[idx] && !isHardFace
                if (inTikkaZone && minFaceY < gh) {
                    editGrid[idx] = true
                }
            }
        }

        // Soften the face protect mask for natural feathered compositing
        val faceAlphaFloat = blurBox(faceProtect, gw, gh, radius = max(1, (min(gw, gh) * 0.015f).roundToInt()))
        val editAlphaFloat = blurBox(editGrid, gw, gh, radius = max(1, (min(gw, gh) * 0.012f).roundToInt()))

        val editMask = floatGridToAlphaBitmap(editAlphaFloat, gw, gh, parsed.origW, parsed.origH, binarize = true)
        val faceProtectMask = floatGridToAlphaBitmap(faceAlphaFloat, gw, gh, parsed.origW, parsed.origH, binarize = false)
        return HairMasks(editMask, faceProtectMask, hairPct)
    }

    /**
     * Composites the original photo's locked facial features seamlessly back over the generated
     * hairstyle image using the soft-feathered faceProtectMask.
     */
    fun compositeFaceLock(original: Bitmap, generated: Bitmap, faceProtectMask: Bitmap): Bitmap {
        val w = original.width
        val h = original.height
        val out = generated.copy(Bitmap.Config.ARGB_8888, true)
        val srcScaled = if (original.width == w && original.height == h) original else Bitmap.createScaledBitmap(original, w, h, true)
        val maskScaled = if (faceProtectMask.width == w && faceProtectMask.height == h) faceProtectMask
        else Bitmap.createScaledBitmap(faceProtectMask, w, h, true)

        val faceLayer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val fc = Canvas(faceLayer)
        fc.drawBitmap(srcScaled, 0f, 0f, null)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        fc.drawBitmap(maskScaled, 0f, 0f, p)

        Canvas(out).drawBitmap(faceLayer, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
        faceLayer.recycle()
        if (srcScaled !== original) srcScaled.recycle()
        if (maskScaled !== faceProtectMask) maskScaled.recycle()
        return out
    }

    private fun dilate(src: BooleanArray, w: Int, h: Int, radius: Int): BooleanArray {
        // Separable fast horizontal + vertical dilation
        val tmp = BooleanArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (src[row + x]) {
                    val x0 = max(0, x - radius)
                    val x1 = min(w - 1, x + radius)
                    for (xx in x0..x1) tmp[row + xx] = true
                }
            }
        }
        val dst = BooleanArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            val row = y * w
            for (x in 0 until w) {
                if (tmp[row + x]) {
                    for (yy in y0..y1) dst[yy * w + x] = true
                }
            }
        }
        return dst
    }

    private fun blurBox(src: BooleanArray, w: Int, h: Int, radius: Int): FloatArray {
        val f = FloatArray(w * h) { if (src[it]) 1f else 0f }
        if (radius <= 0) return f
        val tmp = FloatArray(w * h)
        val dst = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            var cnt = 0
            for (x in 0..min(radius, w - 1)) { sum += f[row + x]; cnt++ }
            for (x in 0 until w) {
                tmp[row + x] = sum / cnt
                val add = x + radius + 1
                val rem = x - radius
                if (add < w) { sum += f[row + add]; cnt++ }
                if (rem >= 0) { sum -= f[row + rem]; cnt-- }
            }
        }
        for (x in 0 until w) {
            var sum = 0f
            var cnt = 0
            for (y in 0..min(radius, h - 1)) { sum += tmp[y * w + x]; cnt++ }
            for (y in 0 until h) {
                dst[y * w + x] = sum / cnt
                val add = y + radius + 1
                val rem = y - radius
                if (add < h) { sum += tmp[add * w + x]; cnt++ }
                if (rem >= 0) { sum -= tmp[rem * w + x]; cnt-- }
            }
        }
        return dst
    }

    private fun floatGridToAlphaBitmap(
        grid: FloatArray,
        gw: Int,
        gh: Int,
        targetW: Int,
        targetH: Int,
        binarize: Boolean,
    ): Bitmap {
        val px = IntArray(gw * gh)
        for (i in px.indices) {
            val v = if (binarize) {
                if (grid[i] >= 0.45f) 255 else 0
            } else {
                (grid[i].coerceIn(0f, 1f) * 255f).roundToInt()
            }
            px[i] = Color.argb(v, 255, 255, 255)
        }
        val small = Bitmap.createBitmap(px, gw, gh, Bitmap.Config.ARGB_8888)
        val scaled = Bitmap.createScaledBitmap(small, targetW, targetH, true)
        small.recycle()
        val alpha = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ALPHA_8)
        Canvas(alpha).drawBitmap(scaled, 0f, 0f, null)
        scaled.recycle()
        return alpha
    }
}
