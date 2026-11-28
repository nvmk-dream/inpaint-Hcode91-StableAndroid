package com.hcode91.stableandroid

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.hypot
import kotlin.math.min

/**
 * Interactive 18-keypoint COCO OpenPose skeleton presets + OpenPose ControlNet renderer.
 * Coordinates are stored normalized [0f..1f] as 36 floats: [x0, y0, x1, y1, ... x17, y17].
 */
object PoseOverlay {

    const val NUM_JOINTS = 18

    // Official OpenPose COCO-18 limb connections (index pairs)
    val limbPairs = arrayOf(
        1 to 2, 1 to 5, 2 to 3, 3 to 4, 5 to 6, 6 to 7,
        1 to 8, 8 to 9, 9 to 10, 1 to 11, 11 to 12, 12 to 13,
        1 to 0, 0 to 14, 14 to 16, 0 to 15, 15 to 17
    )

    // Official OpenPose limb RGB colors matching ControlNet v1.1 OpenPose training distribution
    val limbColors = intArrayOf(
        Color.rgb(255, 0, 0),
        Color.rgb(255, 85, 0),
        Color.rgb(255, 170, 0),
        Color.rgb(255, 255, 0),
        Color.rgb(170, 255, 0),
        Color.rgb(85, 255, 0),
        Color.rgb(0, 255, 0),
        Color.rgb(0, 255, 85),
        Color.rgb(0, 255, 170),
        Color.rgb(0, 255, 255),
        Color.rgb(0, 170, 255),
        Color.rgb(0, 85, 255),
        Color.rgb(0, 0, 255),
        Color.rgb(85, 0, 255),
        Color.rgb(170, 0, 255),
        Color.rgb(255, 0, 255),
        Color.rgb(255, 0, 170),
    )

    val jointColors = intArrayOf(
        Color.rgb(255, 0, 0), Color.rgb(255, 85, 0), Color.rgb(255, 170, 0), Color.rgb(255, 255, 0),
        Color.rgb(170, 255, 0), Color.rgb(85, 255, 0), Color.rgb(0, 255, 0), Color.rgb(0, 255, 85),
        Color.rgb(0, 255, 170), Color.rgb(0, 255, 255), Color.rgb(0, 170, 255), Color.rgb(0, 85, 255),
        Color.rgb(0, 0, 255), Color.rgb(85, 0, 255), Color.rgb(170, 0, 255), Color.rgb(255, 0, 255),
        Color.rgb(255, 0, 170), Color.rgb(255, 0, 85),
    )

    data class PosePreset(val label: String, val points: FloatArray)

    fun presets(): List<PosePreset> = listOf(
        PosePreset("Standing (நிற்கும் நிலை)", floatArrayOf(
            0.50f, 0.14f, 0.50f, 0.24f, 0.39f, 0.25f, 0.34f, 0.39f, 0.31f, 0.52f,
            0.61f, 0.25f, 0.66f, 0.39f, 0.69f, 0.52f, 0.43f, 0.49f, 0.42f, 0.69f,
            0.41f, 0.89f, 0.57f, 0.49f, 0.58f, 0.69f, 0.59f, 0.89f, 0.48f, 0.12f,
            0.52f, 0.12f, 0.45f, 0.13f, 0.55f, 0.13f
        )),
        PosePreset("Arms Raised (கை உயர்த்தி)", floatArrayOf(
            0.50f, 0.17f, 0.50f, 0.26f, 0.40f, 0.27f, 0.33f, 0.16f, 0.38f, 0.06f,
            0.60f, 0.27f, 0.67f, 0.16f, 0.62f, 0.06f, 0.43f, 0.51f, 0.42f, 0.70f,
            0.41f, 0.90f, 0.57f, 0.51f, 0.58f, 0.70f, 0.59f, 0.90f, 0.48f, 0.15f,
            0.52f, 0.15f, 0.46f, 0.16f, 0.54f, 0.16f
        )),
        PosePreset("Hands on Hips (இடுப்பில் கை)", floatArrayOf(
            0.50f, 0.14f, 0.50f, 0.24f, 0.39f, 0.25f, 0.31f, 0.38f, 0.41f, 0.48f,
            0.61f, 0.25f, 0.69f, 0.38f, 0.59f, 0.48f, 0.43f, 0.49f, 0.42f, 0.69f,
            0.41f, 0.89f, 0.57f, 0.49f, 0.58f, 0.69f, 0.59f, 0.89f, 0.48f, 0.12f,
            0.52f, 0.12f, 0.45f, 0.13f, 0.55f, 0.13f
        )),
        PosePreset("Sitting (உட்கார்ந்த நிலை)", floatArrayOf(
            0.50f, 0.22f, 0.50f, 0.33f, 0.40f, 0.34f, 0.35f, 0.48f, 0.39f, 0.58f,
            0.60f, 0.34f, 0.65f, 0.48f, 0.61f, 0.58f, 0.44f, 0.58f, 0.36f, 0.66f,
            0.34f, 0.86f, 0.56f, 0.58f, 0.64f, 0.66f, 0.66f, 0.86f, 0.48f, 0.20f,
            0.52f, 0.20f, 0.46f, 0.21f, 0.54f, 0.21f
        )),
        PosePreset("Squat / Wide (கால் விரித்து)", floatArrayOf(
            0.50f, 0.26f, 0.50f, 0.36f, 0.40f, 0.37f, 0.33f, 0.50f, 0.37f, 0.60f,
            0.60f, 0.37f, 0.67f, 0.50f, 0.63f, 0.60f, 0.44f, 0.62f, 0.30f, 0.56f,
            0.26f, 0.82f, 0.56f, 0.62f, 0.70f, 0.56f, 0.74f, 0.82f, 0.48f, 0.24f,
            0.52f, 0.24f, 0.46f, 0.25f, 0.54f, 0.25f
        )),
        PosePreset("Kneeling (மண்டியிட்ட நிலை)", floatArrayOf(
            0.50f, 0.18f, 0.50f, 0.29f, 0.40f, 0.30f, 0.36f, 0.44f, 0.38f, 0.55f,
            0.60f, 0.30f, 0.64f, 0.44f, 0.62f, 0.55f, 0.44f, 0.55f, 0.41f, 0.78f,
            0.34f, 0.86f, 0.56f, 0.55f, 0.59f, 0.78f, 0.66f, 0.86f, 0.48f, 0.16f,
            0.52f, 0.16f, 0.46f, 0.17f, 0.54f, 0.17f
        )),
        PosePreset("Lying Down (படுத்த நிலை)", floatArrayOf(
            0.20f, 0.52f, 0.29f, 0.53f, 0.30f, 0.45f, 0.39f, 0.40f, 0.48f, 0.42f,
            0.30f, 0.61f, 0.39f, 0.66f, 0.48f, 0.63f, 0.54f, 0.49f, 0.71f, 0.46f,
            0.86f, 0.47f, 0.54f, 0.59f, 0.71f, 0.62f, 0.86f, 0.61f, 0.18f, 0.50f,
            0.18f, 0.54f, 0.20f, 0.48f, 0.20f, 0.56f
        )),
    )

    fun findNearestJoint(points: FloatArray, normX: Float, normY: Float, maxDistNorm: Float): Int {
        var best = -1
        var bestD = maxDistNorm
        for (i in 0 until NUM_JOINTS) {
            val d = hypot(points[i * 2] - normX, points[i * 2 + 1] - normY)
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        return best
    }

    /** Draws skeleton lines and draggable handles onto an image canvas (in image pixel coordinates). */
    fun drawOnCanvas(canvas: Canvas, width: Int, height: Int, points: FloatArray, activeJoint: Int, interactive: Boolean) {
        val scale = min(width, height).toFloat()
        val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = (scale * 0.014f).coerceAtLeast(4f)
            alpha = if (interactive) 235 else 180
        }
        val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeWidth = (scale * 0.005f).coerceAtLeast(2f)
        }

        for (i in limbPairs.indices) {
            val (a, b) = limbPairs[i]
            bonePaint.color = limbColors[i]
            bonePaint.alpha = if (interactive) 235 else 180
            canvas.drawLine(
                points[a * 2] * width, points[a * 2 + 1] * height,
                points[b * 2] * width, points[b * 2 + 1] * height,
                bonePaint
            )
        }

        val radius = (scale * if (interactive) 0.017f else 0.011f).coerceAtLeast(5f)
        for (i in 0 until NUM_JOINTS) {
            val cx = points[i * 2] * width
            val cy = points[i * 2 + 1] * height
            jointPaint.color = jointColors[i]
            canvas.drawCircle(cx, cy, if (i == activeJoint) radius * 1.45f else radius, jointPaint)
            if (interactive) {
                canvas.drawCircle(cx, cy, if (i == activeJoint) radius * 1.45f else radius, ringPaint)
            }
        }
    }

    /** Renders exact OpenPose black-background RGB bytes (w * h * 3) for ControlNet v1.1 OpenPose. */
    fun renderOpenPoseRgb(width: Int, height: Int, points: FloatArray): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        val scale = min(width, height).toFloat()
        val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = (scale * 0.018f).coerceAtLeast(4f)
        }
        val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        for (i in limbPairs.indices) {
            val (a, b) = limbPairs[i]
            bonePaint.color = limbColors[i]
            canvas.drawLine(
                points[a * 2] * width, points[a * 2 + 1] * height,
                points[b * 2] * width, points[b * 2 + 1] * height,
                bonePaint
            )
        }
        val r = (scale * 0.011f).coerceAtLeast(3f)
        for (i in 0 until NUM_JOINTS) {
            jointPaint.color = jointColors[i]
            canvas.drawCircle(points[i * 2] * width, points[i * 2 + 1] * height, r, jointPaint)
        }
        val px = IntArray(width * height)
        bmp.getPixels(px, 0, width, 0, 0, width, height)
        bmp.recycle()
        val rgb = ByteArray(px.size * 3)
        for (i in px.indices) {
            val c = px[i]
            rgb[i * 3] = ((c shr 16) and 0xFF).toByte()
            rgb[i * 3 + 1] = ((c shr 8) and 0xFF).toByte()
            rgb[i * 3 + 2] = (c and 0xFF).toByte()
        }
        return rgb
    }
}
