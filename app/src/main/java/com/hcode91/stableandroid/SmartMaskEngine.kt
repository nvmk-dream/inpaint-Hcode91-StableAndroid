package com.hcode91.stableandroid

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * On-device ONNX Runtime segmentation tools:
 *  1) SlimSAM Quantized (~13 MB): tap anywhere on the image to auto-mask clothes/body/objects.
 *  2) BiRefNet Lite (~109 MB, RMBG 2.0 architecture): 1-tap background removal & subject mask.
 */
object SmartMaskEngine {

    private const val SAM_SIDE = 1024
    private const val SAM_MASK_SIDE = 256
    private const val RMBG_SIDE = 1024

    private data class SamCache(
        val key: String,
        val origW: Int,
        val origH: Int,
        val scale: Float,
        val embeddings: FloatArray,
        val embShape: LongArray,
        val posEmbeddings: FloatArray,
        val posShape: LongArray,
    )

    @Volatile
    private var samCache: SamCache? = null

    fun clearSamCache() {
        samCache = null
    }

    private fun samDir(ctx: Context) = File(ctx.filesDir, "sam")
    private fun rmbgDir(ctx: Context) = ModelStore.dir(ctx, "rmbg")

    fun isSamInstalled(ctx: Context): Boolean = ModelDownloader.samInstalled(ctx)
    fun isRmbgInstalled(ctx: Context): Boolean = ModelDownloader.isDownloaded(ctx, ModelDownloader.birefnetLite)

    private fun preprocessSquare1024(image: Bitmap, padMode: Boolean): Triple<FloatArray, Int, Int> {
        val w = image.width
        val h = image.height
        val targetW: Int
        val targetH: Int
        if (padMode) {
            val scale = SAM_SIDE.toFloat() / max(w, h)
            targetW = (w * scale).roundToInt().coerceIn(1, SAM_SIDE)
            targetH = (h * scale).roundToInt().coerceIn(1, SAM_SIDE)
        } else {
            targetW = RMBG_SIDE
            targetH = RMBG_SIDE
        }
        val resized = Bitmap.createScaledBitmap(image, targetW, targetH, true)
        val px = IntArray(targetW * targetH)
        resized.getPixels(px, 0, targetW, 0, 0, targetW, targetH)
        if (resized !== image) resized.recycle()

        val side = if (padMode) SAM_SIDE else RMBG_SIDE
        val plane = side * side
        val out = FloatArray(3 * plane)
        val meanR = 0.485f; val meanG = 0.456f; val meanB = 0.406f
        val stdR = 0.229f; val stdG = 0.224f; val stdB = 0.225f

        for (y in 0 until targetH) {
            val rowSrc = y * targetW
            val rowDst = y * side
            for (x in 0 until targetW) {
                val c = px[rowSrc + x]
                val dst = rowDst + x
                out[dst] = (((c shr 16) and 0xFF) / 255f - meanR) / stdR
                out[plane + dst] = (((c shr 8) and 0xFF) / 255f - meanG) / stdG
                out[2 * plane + dst] = ((c and 0xFF) / 255f - meanB) / stdB
            }
        }
        return Triple(out, targetW, targetH)
    }

    /**
     * Generates an ALPHA_8 mask bitmap matching [image] dimensions from a single tap point
     * (plus optional refine points) using SlimSAM quantized ONNX.
     */
    fun segmentAtPoints(
        ctx: Context,
        image: Bitmap,
        pointsImg: List<Pair<Float, Float>>,
        labels: List<Long>,
        threads: Int,
        onStage: (String) -> Unit = {},
    ): Bitmap {
        if (!isSamInstalled(ctx)) throw IllegalStateException("Auto-Mask (SlimSAM) models not downloaded yet")
        if (pointsImg.isEmpty() || pointsImg.size != labels.size) throw IllegalArgumentException("Points required")

        val env = OrtEnvironment.getEnvironment()
        val key = "${System.identityHashCode(image)}_${image.width}x${image.height}_${image.generationId}"
        var cache = samCache
        if (cache == null || cache.key != key) {
            onStage("Auto-Mask: scanning photo once…")
            val (pixels, _, _) = preprocessSquare1024(image, padMode = true)
            val scale = SAM_SIDE.toFloat() / max(image.width, image.height)
            OrtSession.SessionOptions().use { opts ->
                opts.setIntraOpNumThreads(threads.coerceIn(1, 6))
                val encFile = File(samDir(ctx), ModelDownloader.samFiles[0].fileName)
                env.createSession(encFile.absolutePath, opts).use { sess ->
                    OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(pixels),
                        longArrayOf(1L, 3L, SAM_SIDE.toLong(), SAM_SIDE.toLong())
                    ).use { t ->
                        sess.run(mapOf("pixel_values" to t)).use { res ->
                            val eTensor = res[0] as OnnxTensor
                            val pTensor = res[1] as OnnxTensor
                            val eShape = eTensor.info.shape
                            val pShape = pTensor.info.shape
                            val eArr = FloatArray(eShape.fold(1L) { a, b -> a * b }.toInt())
                            val pArr = FloatArray(pShape.fold(1L) { a, b -> a * b }.toInt())
                            eTensor.floatBuffer.get(eArr)
                            pTensor.floatBuffer.get(pArr)
                            cache = SamCache(key, image.width, image.height, scale, eArr, eShape, pArr, pShape)
                            samCache = cache
                        }
                    }
                }
            }
        }

        val c = cache!!
        onStage("Auto-Mask: selecting tapped region…")
        val n = pointsImg.size
        val ptsFlat = FloatArray(n * 2)
        for (i in 0 until n) {
            ptsFlat[i * 2] = (pointsImg[i].first * c.scale).coerceIn(0f, SAM_SIDE - 1f)
            ptsFlat[i * 2 + 1] = (pointsImg[i].second * c.scale).coerceIn(0f, SAM_SIDE - 1f)
        }
        val lblArr = labels.toLongArray()

        val lowResMask = FloatArray(SAM_MASK_SIDE * SAM_MASK_SIDE)
        OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(threads.coerceIn(1, 6))
            val decFile = File(samDir(ctx), ModelDownloader.samFiles[1].fileName)
            env.createSession(decFile.absolutePath, opts).use { dec ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(ptsFlat), longArrayOf(1L, 1L, n.toLong(), 2L)).use { tPts ->
                    OnnxTensor.createTensor(env, LongBuffer.wrap(lblArr), longArrayOf(1L, 1L, n.toLong())).use { tLbl ->
                        OnnxTensor.createTensor(env, FloatBuffer.wrap(c.embeddings), c.embShape).use { tEmb ->
                            OnnxTensor.createTensor(env, FloatBuffer.wrap(c.posEmbeddings), c.posShape).use { tPos ->
                                dec.run(
                                    mapOf(
                                        "input_points" to tPts,
                                        "input_labels" to tLbl,
                                        "image_embeddings" to tEmb,
                                        "image_positional_embeddings" to tPos,
                                    )
                                ).use { res ->
                                    val iouTensor = res[0] as OnnxTensor
                                    val maskTensor = res[1] as OnnxTensor
                                    val numCand = iouTensor.info.shape.last().toInt().coerceAtLeast(1)
                                    val ious = FloatArray(numCand)
                                    iouTensor.floatBuffer.get(ious)
                                    var best = 0
                                    for (i in 1 until numCand) if (ious[i] > ious[best]) best = i
                                    val mBuf = maskTensor.floatBuffer
                                    mBuf.position(best * SAM_MASK_SIDE * SAM_MASK_SIDE)
                                    mBuf.get(lowResMask)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Convert the active region of the 256x256 logits (excluding bottom-right padding) into origW x origH ALPHA_8
        val validW = ((c.origW * c.scale) * (SAM_MASK_SIDE.toFloat() / SAM_SIDE)).roundToInt().coerceIn(1, SAM_MASK_SIDE)
        val validH = ((c.origH * c.scale) * (SAM_MASK_SIDE.toFloat() / SAM_SIDE)).roundToInt().coerceIn(1, SAM_MASK_SIDE)
        val smallPx = IntArray(validW * validH)
        for (y in 0 until validH) {
            val srcRow = y * SAM_MASK_SIDE
            val dstRow = y * validW
            for (x in 0 until validW) {
                val a = if (lowResMask[srcRow + x] > 0f) 255 else 0
                smallPx[dstRow + x] = a shl 24
            }
        }
        val smallBmp = Bitmap.createBitmap(smallPx, validW, validH, Bitmap.Config.ARGB_8888)
        val fullArgb = Bitmap.createScaledBitmap(smallBmp, image.width, image.height, true)
        smallBmp.recycle()

        val outAlpha = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ALPHA_8)
        Canvas(outAlpha).drawBitmap(fullArgb, 0f, 0f, null)
        fullArgb.recycle()
        return outAlpha
    }

    /**
     * Runs BiRefNet Lite (~109 MB, RMBG 2.0 quality) and returns foreground alpha bytes [0..255]
     * matching [image.width] x [image.height].
     */
    fun computeForegroundAlpha(
        ctx: Context,
        image: Bitmap,
        threads: Int,
        onStage: (String) -> Unit = {},
    ): ByteArray {
        val modelFile = ModelDownloader.targetFile(ctx, ModelDownloader.birefnetLite)
        if (!ModelDownloader.isDownloaded(ctx, ModelDownloader.birefnetLite)) {
            throw IllegalStateException("BiRefNet Lite model not downloaded yet")
        }
        onStage("Removing background (BiRefNet)…")
        val (pixels, _, _) = preprocessSquare1024(image, padMode = false)
        val env = OrtEnvironment.getEnvironment()
        val outLogits = FloatArray(RMBG_SIDE * RMBG_SIDE)

        OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(threads.coerceIn(1, 6))
            env.createSession(modelFile.absolutePath, opts).use { sess ->
                val inName = sess.inputNames.firstOrNull() ?: "input_image"
                OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(pixels),
                    longArrayOf(1L, 3L, RMBG_SIDE.toLong(), RMBG_SIDE.toLong())
                ).use { t ->
                    sess.run(mapOf(inName to t)).use { res ->
                        val outTensor = res[0] as OnnxTensor
                        outTensor.floatBuffer.get(outLogits)
                    }
                }
            }
        }

        val argbSmall = IntArray(RMBG_SIDE * RMBG_SIDE)
        for (i in outLogits.indices) {
            val prob = 1f / (1f + exp(-outLogits[i].coerceIn(-20f, 20f)))
            val a = (prob * 255f).roundToInt().coerceIn(0, 255)
            argbSmall[i] = a shl 24
        }
        val smallBmp = Bitmap.createBitmap(argbSmall, RMBG_SIDE, RMBG_SIDE, Bitmap.Config.ARGB_8888)
        val scaled = Bitmap.createScaledBitmap(smallBmp, image.width, image.height, true)
        smallBmp.recycle()

        val scaledPx = IntArray(image.width * image.height)
        scaled.getPixels(scaledPx, 0, image.width, 0, 0, image.width, image.height)
        scaled.recycle()

        return ByteArray(scaledPx.size) { ((scaledPx[it] ushr 24) and 0xFF).toByte() }
    }

    fun applyAlphaCutout(src: Bitmap, alpha: ByteArray): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val a = alpha[i].toInt() and 0xFF
            px[i] = (a shl 24) or (px[i] and 0x00FFFFFF)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    fun alphaToMaskBitmap(alpha: ByteArray, w: Int, h: Int, invert: Boolean): Bitmap {
        val px = IntArray(w * h)
        for (i in px.indices) {
            val raw = alpha[i].toInt() and 0xFF
            val v = if (invert) (if (raw < 128) 255 else 0) else (if (raw >= 128) 255 else 0)
            px[i] = v shl 24
        }
        val argb = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        Canvas(mask).drawBitmap(argb, 0f, 0f, null)
        argb.recycle()
        return mask
    }
}
