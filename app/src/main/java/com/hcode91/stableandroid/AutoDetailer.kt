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
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.media.FaceDetector
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Face & Hand Auto-Fix (ADetailer) using ONNX Runtime detectors + SD 1.5 crop inpaint:
 *  - Faces: YuNet ONNX (232 KB) + Android FaceDetector fallback
 *  - Hands: YOLOv8n Hand ONNX (12 MB)
 */
object AutoDetailer {

    private const val DET_SIDE = 640

    private fun dir(ctx: Context) = File(ctx.filesDir, "detailer")
    fun isInstalled(ctx: Context): Boolean = ModelDownloader.detailerInstalled(ctx)

    private data class DetBox(val rect: RectF, val score: Float)

    private fun nms(boxes: List<DetBox>, iouThresh: Float): List<RectF> {
        val sorted = boxes.sortedByDescending { it.score }
        val kept = mutableListOf<DetBox>()
        for (b in sorted) {
            var overlap = false
            for (k in kept) {
                if (iou(b.rect, k.rect) > iouThresh) {
                    overlap = true
                    break
                }
            }
            if (!overlap) kept += b
        }
        return kept.map { it.rect }
    }

    private fun iou(a: RectF, b: RectF): Float {
        val ix1 = max(a.left, b.left)
        val iy1 = max(a.top, b.top)
        val ix2 = min(a.right, b.right)
        val iy2 = min(a.bottom, b.bottom)
        val iw = max(0f, ix2 - ix1)
        val ih = max(0f, iy2 - iy1)
        val inter = iw * ih
        if (inter <= 0f) return 0f
        val union = (a.width() * a.height()) + (b.width() * b.height()) - inter
        return if (union > 0f) inter / union else 0f
    }

    private fun letterbox640(bmp: Bitmap, bgr255: Boolean): Triple<FloatArray, Float, Pair<Float, Float>> {
        val w = bmp.width
        val h = bmp.height
        val scale = DET_SIDE.toFloat() / max(w, h)
        val nw = (w * scale).roundToInt().coerceIn(1, DET_SIDE)
        val nh = (h * scale).roundToInt().coerceIn(1, DET_SIDE)
        val padX = (DET_SIDE - nw) / 2f
        val padY = (DET_SIDE - nh) / 2f

        val resized = Bitmap.createScaledBitmap(bmp, nw, nh, true)
        val canvasBmp = Bitmap.createBitmap(DET_SIDE, DET_SIDE, Bitmap.Config.ARGB_8888)
        val c = Canvas(canvasBmp)
        c.drawColor(Color.rgb(114, 114, 114))
        c.drawBitmap(resized, padX, padY, null)
        if (resized !== bmp) resized.recycle()

        val px = IntArray(DET_SIDE * DET_SIDE)
        canvasBmp.getPixels(px, 0, DET_SIDE, 0, 0, DET_SIDE, DET_SIDE)
        canvasBmp.recycle()

        val plane = DET_SIDE * DET_SIDE
        val out = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val col = px[i]
            val r = ((col shr 16) and 0xFF).toFloat()
            val g = ((col shr 8) and 0xFF).toFloat()
            val b = (col and 0xFF).toFloat()
            if (bgr255) {
                out[i] = b
                out[plane + i] = g
                out[2 * plane + i] = r
            } else {
                out[i] = r / 255f
                out[plane + i] = g / 255f
                out[2 * plane + i] = b / 255f
            }
        }
        return Triple(out, scale, padX to padY)
    }

    fun detectFaces(ctx: Context, bmp: Bitmap, threads: Int): List<RectF> {
        val yunetFile = File(dir(ctx), ModelDownloader.detailerFiles[0].fileName)
        val out = mutableListOf<RectF>()
        if (yunetFile.exists() && yunetFile.length() > 100_000L) {
            try {
                val (tensorData, scale, pad) = letterbox640(bmp, bgr255 = true)
                val (padX, padY) = pad
                val env = OrtEnvironment.getEnvironment()
                val dets = mutableListOf<DetBox>()
                OrtSession.SessionOptions().use { opts ->
                    opts.setIntraOpNumThreads(threads.coerceIn(1, 4))
                    env.createSession(yunetFile.absolutePath, opts).use { sess ->
                        OnnxTensor.createTensor(
                            env,
                            FloatBuffer.wrap(tensorData),
                            longArrayOf(1L, 3L, DET_SIDE.toLong(), DET_SIDE.toLong())
                        ).use { t ->
                            val outNames = sess.outputNames.toList()
                            sess.run(mapOf("input" to t)).use { res ->
                                fun readArr(name: String): FloatArray {
                                    val idx = outNames.indexOf(name)
                                    if (idx < 0) return FloatArray(0)
                                    val ot = res[idx] as? OnnxTensor ?: return FloatArray(0)
                                    val n = ot.info.shape.fold(1L) { a, b -> a * b }.toInt()
                                    return FloatArray(n).also { ot.floatBuffer.get(it) }
                                }
                                val strides = intArrayOf(8, 16, 32)
                                for (s in strides) {
                                    val cls = readArr("cls_$s")
                                    val obj = readArr("obj_$s")
                                    val bbox = readArr("bbox_$s")
                                    val cols = DET_SIDE / s
                                    val count = minOf(cls.size, obj.size, bbox.size / 4)
                                    for (idx in 0 until count) {
                                        val score = sqrt((cls[idx].coerceIn(0f, 1f) * obj[idx].coerceIn(0f, 1f)))
                                        if (score < 0.55f) continue
                                        val row = idx / cols
                                        val col = idx % cols
                                        val cx = (col + bbox[idx * 4]) * s
                                        val cy = (row + bbox[idx * 4 + 1]) * s
                                        val bw = exp(bbox[idx * 4 + 2].coerceIn(-4f, 6f)) * s
                                        val bh = exp(bbox[idx * 4 + 3].coerceIn(-4f, 6f)) * s
                                        val x1 = ((cx - bw / 2f) - padX) / scale
                                        val y1 = ((cy - bh / 2f) - padY) / scale
                                        val x2 = ((cx + bw / 2f) - padX) / scale
                                        val y2 = ((cy + bh / 2f) - padY) / scale
                                        if (x2 - x1 > 16f && y2 - y1 > 16f) {
                                            dets += DetBox(
                                                RectF(
                                                    x1.coerceIn(0f, bmp.width.toFloat()),
                                                    y1.coerceIn(0f, bmp.height.toFloat()),
                                                    x2.coerceIn(0f, bmp.width.toFloat()),
                                                    y2.coerceIn(0f, bmp.height.toFloat()),
                                                ),
                                                score
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                out += nms(dets, 0.40f)
            } catch (_: Throwable) { }
        }
        // Fallback: built-in Android FaceDetector if YuNet wasn't downloaded or found 0 faces
        if (out.isEmpty()) {
            try {
                val evenW = bmp.width and 1.inv()
                val evenH = bmp.height and 1.inv()
                if (evenW >= 64 && evenH >= 64) {
                    val rgb565 = Bitmap.createBitmap(evenW, evenH, Bitmap.Config.RGB_565)
                    Canvas(rgb565).drawBitmap(bmp, 0f, 0f, null)
                    val found = arrayOfNulls<FaceDetector.Face>(4)
                    val n = FaceDetector(evenW, evenH, 4).findFaces(rgb565, found)
                    rgb565.recycle()
                    for (i in 0 until n) {
                        val f = found[i] ?: continue
                        val mid = android.graphics.PointF()
                        f.getMidPoint(mid)
                        val r = f.eyesDistance() * 1.45f
                        out += RectF(
                            (mid.x - r).coerceIn(0f, bmp.width.toFloat()),
                            (mid.y - r * 1.05f).coerceIn(0f, bmp.height.toFloat()),
                            (mid.x + r).coerceIn(0f, bmp.width.toFloat()),
                            (mid.y + r * 1.25f).coerceIn(0f, bmp.height.toFloat()),
                        )
                    }
                }
            } catch (_: Throwable) { }
        }
        return out.take(4)
    }

    fun detectHands(ctx: Context, bmp: Bitmap, threads: Int): List<RectF> {
        val handFile = File(dir(ctx), ModelDownloader.detailerFiles[1].fileName)
        if (!handFile.exists() || handFile.length() < 500_000L) return emptyList()
        return try {
            val (tensorData, scale, pad) = letterbox640(bmp, bgr255 = false)
            val (padX, padY) = pad
            val env = OrtEnvironment.getEnvironment()
            val dets = mutableListOf<DetBox>()
            OrtSession.SessionOptions().use { opts ->
                opts.setIntraOpNumThreads(threads.coerceIn(1, 4))
                env.createSession(handFile.absolutePath, opts).use { sess ->
                    OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(tensorData),
                        longArrayOf(1L, 3L, DET_SIDE.toLong(), DET_SIDE.toLong())
                    ).use { t ->
                        sess.run(mapOf("images" to t)).use { res ->
                            val outT = res[0] as OnnxTensor
                            val shape = outT.info.shape // [1, 5, 8400]
                            val rows = shape[1].toInt()
                            val anchors = shape[2].toInt()
                            val data = FloatArray(rows * anchors)
                            outT.floatBuffer.get(data)
                            for (a in 0 until anchors) {
                                val score = data[4 * anchors + a]
                                if (score < 0.42f) continue
                                val cx = data[a]
                                val cy = data[anchors + a]
                                val bw = data[2 * anchors + a]
                                val bh = data[3 * anchors + a]
                                val x1 = ((cx - bw / 2f) - padX) / scale
                                val y1 = ((cy - bh / 2f) - padY) / scale
                                val x2 = ((cx + bw / 2f) - padX) / scale
                                val y2 = ((cy + bh / 2f) - padY) / scale
                                if (x2 - x1 > 14f && y2 - y1 > 14f) {
                                    dets += DetBox(
                                        RectF(
                                            x1.coerceIn(0f, bmp.width.toFloat()),
                                            y1.coerceIn(0f, bmp.height.toFloat()),
                                            x2.coerceIn(0f, bmp.width.toFloat()),
                                            y2.coerceIn(0f, bmp.height.toFloat()),
                                        ),
                                        score
                                    )
                                }
                            }
                        }
                    }
                }
            }
            nms(dets, 0.45f).take(4)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Detects faces & hands and refines each detected box at 512x512 via [SdNative.inpaint],
     * blending smoothly back onto a copy of [source].
     */
    fun refineFacesAndHands(
        ctx: Context,
        source: Bitmap,
        basePrompt: String,
        negativePrompt: String,
        steps: Int,
        cfg: Float,
        seed: Long,
        sampler: Int,
        scheduler: Int,
        clipSkip: Int,
        loraPath: String?,
        loraStrength: Float,
        threads: Int,
        fixFaces: Boolean,
        fixHands: Boolean,
        onStage: (String) -> Unit,
    ): Pair<Bitmap, Int> {
        val faces = if (fixFaces) detectFaces(ctx, source, threads) else emptyList()
        val hands = if (fixHands) detectHands(ctx, source, threads) else emptyList()
        val tasks = mutableListOf<Pair<RectF, String>>()
        for (f in faces) tasks += f to "detailed realistic face, clear eyes, natural skin pores, photorealistic, $basePrompt"
        for (h in hands) tasks += h to "detailed realistic hands, five natural fingers, clean skin, photorealistic, $basePrompt"
        if (tasks.isEmpty()) return source.copy(Bitmap.Config.ARGB_8888, false) to 0

        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val outCanvas = Canvas(out)
        val targetSide = 512
        var fixedCount = 0

        for ((idx, item) in tasks.withIndex()) {
            val (box, prompt) = item
            val label = if (idx < faces.size) "face ${idx + 1}/${faces.size}" else "hand ${idx - faces.size + 1}/${hands.size}"
            onStage("ADetailer: fixing $label…")

            val side = (max(box.width(), box.height()) * 1.7f).roundToInt().coerceIn(96, min(source.width, source.height))
            val cx = box.centerX().roundToInt()
            val cy = box.centerY().roundToInt()
            val left = (cx - side / 2).coerceIn(0, (source.width - side).coerceAtLeast(0))
            val top = (cy - side / 2).coerceIn(0, (source.height - side).coerceAtLeast(0))
            val cropRect = Rect(left, top, min(source.width, left + side), min(source.height, top + side))

            val rawCrop = Bitmap.createBitmap(out, cropRect.left, cropRect.top, cropRect.width(), cropRect.height())
            val scaledCrop = Bitmap.createScaledBitmap(rawCrop, targetSide, targetSide, true)
            rawCrop.recycle()

            val softMask = buildFeatheredOvalMask(targetSide)
            val initRgb = bitmapToRgb(scaledCrop)
            val maskAlpha = bitmapAlphaBytes(softMask)

            val refinedRgb = SdNative.inpaint(
                initRgb,
                maskAlpha,
                targetSide,
                targetSide,
                prompt,
                "$negativePrompt, deformed face, deformed hands, extra fingers, bad eyes",
                steps.coerceIn(6, 28),
                cfg,
                0.42f,
                seed + 700L + idx,
                sampler,
                scheduler,
                clipSkip,
                false,
                1,
                loraPath,
                loraStrength,
            )

            val refinedBmp = rgbToBitmap(refinedRgb, targetSide, targetSide)
            // Alpha-mask refinedBmp using softMask so edges feather invisibly
            val maskedRefined = Bitmap.createBitmap(targetSide, targetSide, Bitmap.Config.ARGB_8888)
            val mc = Canvas(maskedRefined)
            mc.drawBitmap(refinedBmp, 0f, 0f, null)
            val dstInPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            mc.drawBitmap(softMask, 0f, 0f, dstInPaint)

            outCanvas.drawBitmap(maskedRefined, Rect(0, 0, targetSide, targetSide), cropRect, Paint(Paint.FILTER_BITMAP_FLAG))

            scaledCrop.recycle()
            softMask.recycle()
            refinedBmp.recycle()
            maskedRefined.recycle()
            fixedCount++
        }
        return out to fixedCount
    }

    private fun buildFeatheredOvalMask(side: Int): Bitmap {
        val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = side * 0.44f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                side / 2f, side / 2f, r,
                intArrayOf(Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                floatArrayOf(0f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawCircle(side / 2f, side / 2f, r, p)
        return bmp
    }

    private fun bitmapToRgb(bmp: Bitmap): ByteArray {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val out = ByteArray(w * h * 3)
        for (i in px.indices) {
            val c = px[i]
            out[i * 3] = ((c shr 16) and 0xFF).toByte()
            out[i * 3 + 1] = ((c shr 8) and 0xFF).toByte()
            out[i * 3 + 2] = (c and 0xFF).toByte()
        }
        return out
    }

    private fun bitmapAlphaBytes(bmp: Bitmap): ByteArray {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        return ByteArray(px.size) { ((px[it] ushr 24) and 0xFF).toByte() }
    }

    private fun rgbToBitmap(rgb: ByteArray, w: Int, h: Int): Bitmap {
        val npx = w * h
        val px = IntArray(npx)
        var p = 0
        for (i in 0 until npx) {
            val r = rgb[p].toInt() and 0xFF
            val g = rgb[p + 1].toInt() and 0xFF
            val b = rgb[p + 2].toInt() and 0xFF
            px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            p += 3
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
