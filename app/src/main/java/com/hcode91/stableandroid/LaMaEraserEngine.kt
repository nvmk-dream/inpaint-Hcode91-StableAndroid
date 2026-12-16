package com.hcode91.stableandroid

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * On-device LaMa ONNX (lama_fp32.onnx, ~198 MB) instant object remover.
 * Runs single-pass Fourier convolution inpainting at 512x512 without requiring
 * Stable Diffusion checkpoints or text prompts, then blends back at full photo resolution.
 */
object LaMaEraserEngine {

    private const val LAMA_SIDE = 512

    fun isInstalled(ctx: Context): Boolean =
        ModelDownloader.isDownloaded(ctx, ModelDownloader.lamaInpaint)

    fun erase(
        ctx: Context,
        image: Bitmap,
        mask: Bitmap,
        threads: Int,
        feather: Float,
        blend: Boolean,
        colorMatch: Boolean,
        onStage: (String) -> Unit = {},
    ): Bitmap {
        val modelFile = ModelDownloader.targetFile(ctx, ModelDownloader.lamaInpaint)
        if (!isInstalled(ctx)) {
            throw IllegalStateException("LaMa Magic Eraser model not downloaded yet")
        }
        val bounds = ImageOps.maskBounds(mask)
            ?: throw IllegalStateException("Paint over the object you want to erase first")

        onStage("⚡ LaMa: preparing region…")
        val featherPx = max(2, (max(bounds.width(), bounds.height()) * feather).roundToInt())
        val region = computeSquareContextRegion(bounds, image.width, image.height, featherPx)

        val cropImg = Bitmap.createBitmap(image, region.left, region.top, region.width(), region.height())
        val scaledImg = if (cropImg.width == LAMA_SIDE && cropImg.height == LAMA_SIDE) {
            cropImg
        } else {
            Bitmap.createScaledBitmap(cropImg, LAMA_SIDE, LAMA_SIDE, true)
        }
        val imgPixels = IntArray(LAMA_SIDE * LAMA_SIDE)
        scaledImg.getPixels(imgPixels, 0, LAMA_SIDE, 0, 0, LAMA_SIDE, LAMA_SIDE)
        if (scaledImg !== cropImg) scaledImg.recycle()
        if (cropImg !== image) cropImg.recycle()

        val cropMask = Bitmap.createBitmap(mask, region.left, region.top, region.width(), region.height())
        val scaledMask = if (cropMask.width == LAMA_SIDE && cropMask.height == LAMA_SIDE) {
            cropMask
        } else {
            Bitmap.createScaledBitmap(cropMask, LAMA_SIDE, LAMA_SIDE, true)
        }
        val rawAlpha = ImageOps.alphaOf(scaledMask)
        if (scaledMask !== cropMask) scaledMask.recycle()
        if (cropMask !== mask) cropMask.recycle()

        // Slight 2px mask dilation at 512x512 prevents thin edge halos around erased objects.
        val plane = LAMA_SIDE * LAMA_SIDE
        val maskFloat = FloatArray(plane)
        val hardMask = BooleanArray(plane) { (rawAlpha[it].toInt() and 0xFF) > 32 }
        for (y in 0 until LAMA_SIDE) {
            val row = y * LAMA_SIDE
            for (x in 0 until LAMA_SIDE) {
                var hit = hardMask[row + x]
                if (!hit) {
                    loop@ for (dy in -2..2) {
                        val ny = y + dy
                        if (ny !in 0 until LAMA_SIDE) continue
                        val nRow = ny * LAMA_SIDE
                        for (dx in -2..2) {
                            val nx = x + dx
                            if (nx in 0 until LAMA_SIDE && hardMask[nRow + nx]) {
                                hit = true
                                break@loop
                            }
                        }
                    }
                }
                maskFloat[row + x] = if (hit) 1f else 0f
            }
        }

        val imgFloat = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val c = imgPixels[i]
            imgFloat[i] = ((c shr 16) and 0xFF) / 255f
            imgFloat[plane + i] = ((c shr 8) and 0xFF) / 255f
            imgFloat[2 * plane + i] = (c and 0xFF) / 255f
        }

        onStage("⚡ LaMa: erasing object…")
        val env = OrtEnvironment.getEnvironment()
        val outFloat = FloatArray(3 * plane)

        OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(threads.coerceIn(1, 6))
            env.createSession(modelFile.absolutePath, opts).use { sess ->
                val inputNames = sess.inputNames.toList()
                val maskKey = inputNames.firstOrNull { it.contains("mask", ignoreCase = true) } ?: "mask"
                val imgKey = inputNames.firstOrNull { it != maskKey } ?: "image"

                OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(imgFloat),
                    longArrayOf(1L, 3L, LAMA_SIDE.toLong(), LAMA_SIDE.toLong()),
                ).use { imgTensor ->
                    OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(maskFloat),
                        longArrayOf(1L, 1L, LAMA_SIDE.toLong(), LAMA_SIDE.toLong()),
                    ).use { maskTensor ->
                        sess.run(mapOf(imgKey to imgTensor, maskKey to maskTensor)).use { res ->
                            val outTensor = res[0] as OnnxTensor
                            outTensor.floatBuffer.get(outFloat)
                        }
                    }
                }
            }
        }

        // Carve/LaMa-ONNX outputs RGB in [0..255], while some exports output [0..1].
        var maxSample = 0f
        var iSample = 0
        while (iSample < outFloat.size) {
            val v = outFloat[iSample]
            if (v > maxSample) maxSample = v
            iSample += 64
        }
        val scale = if (maxSample <= 2.0f) 255f else 1f

        val outPixels = IntArray(plane)
        for (i in 0 until plane) {
            val r = (outFloat[i] * scale).roundToInt().coerceIn(0, 255)
            val g = (outFloat[plane + i] * scale).roundToInt().coerceIn(0, 255)
            val b = (outFloat[2 * plane + i] * scale).roundToInt().coerceIn(0, 255)
            outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val genBmp = Bitmap.createBitmap(outPixels, LAMA_SIDE, LAMA_SIDE, Bitmap.Config.ARGB_8888)
        val job = ImageOps.Job(region, LAMA_SIDE, LAMA_SIDE, ByteArray(0), ByteArray(0), featherPx)
        val composited = ImageOps.composite(image, mask, job, genBmp, blend, colorMatch)
        genBmp.recycle()
        return composited
    }

    private fun computeSquareContextRegion(bounds: Rect, imgW: Int, imgH: Int, featherPx: Int): Rect {
        val bw = bounds.width()
        val bh = bounds.height()
        val maxMask = max(bw, bh)
        val pad = max(max(48, (featherPx * 2.5f).roundToInt()), (maxMask * 0.35f).roundToInt())
        var side = maxMask + pad * 2
        val minContext = min(LAMA_SIDE, min(imgW, imgH))
        if (side < minContext) side = minContext
        val maxSquare = min(imgW, imgH)

        val cx = (bounds.left + bounds.right) / 2
        val cy = (bounds.top + bounds.bottom) / 2

        val rw: Int
        val rh: Int
        if (side <= maxSquare) {
            rw = side
            rh = side
        } else {
            rw = min(imgW, side)
            rh = min(imgH, side)
        }

        var left = cx - rw / 2
        var top = cy - rh / 2
        if (left < 0) left = 0
        if (top < 0) top = 0
        if (left + rw > imgW) left = imgW - rw
        if (top + rh > imgH) top = imgH - rh
        return Rect(left, top, left + rw, top + rh)
    }
}
