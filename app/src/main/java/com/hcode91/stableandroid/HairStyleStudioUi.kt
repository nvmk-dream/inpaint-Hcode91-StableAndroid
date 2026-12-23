package com.hcode91.stableandroid

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * Full-screen frosted-glass HairGenie-style Hairstyle Try-On Studio:
 *  - Horizontal preset row with cached badges (✓ instant switch).
 *  - Interactive Before/After drag-split compare stage.
 *  - One-tap Hair Parser download if not yet installed.
 *  - Reuses the active on-device Inpainting engine (NPU or SD.cpp Pro).
 */
object HairStyleStudioUi {

    class BeforeAfterCompareView(context: Context) : View(context) {
        private var original: Bitmap? = null
        private var after: Bitmap? = null
        private var splitFrac = 0.5f
        private var afterAlpha = 1f
        private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = dpF(2.5f)
        }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6FFFFFF.toInt()
            style = Paint.Style.FILL
        }
        private val handleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF4B56E8.toInt()
            strokeWidth = dpF(2f)
            style = Paint.Style.STROKE
        }
        private val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x990E1B2B.toInt()
        }
        private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
            typeface = Typeface.DEFAULT_BOLD
        }
        private val srcRect = Rect()
        private val dstRect = Rect()

        private fun dpF(v: Float): Float = v * resources.displayMetrics.density

        fun setImages(orig: Bitmap?, afterBmp: Bitmap?, animateFade: Boolean = false) {
            original = orig
            after = afterBmp
            if (afterBmp != null && animateFade) {
                afterAlpha = 0f
                animate().cancel()
                val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 280L
                    addUpdateListener {
                        afterAlpha = it.animatedValue as Float
                        invalidate()
                    }
                }
                animator.start()
            } else {
                afterAlpha = 1f
            }
            invalidate()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (after == null) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    splitFrac = (event.x / width.coerceAtLeast(1)).coerceIn(0.03f, 0.97f)
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val orig = original ?: return
            val vw = width
            val vh = height
            if (vw <= 0 || vh <= 0) return

            val scale = minOf(vw.toFloat() / orig.width, vh.toFloat() / orig.height)
            val dw = (orig.width * scale).toInt()
            val dh = (orig.height * scale).toInt()
            val left = (vw - dw) / 2
            val top = (vh - dh) / 2
            dstRect.set(left, top, left + dw, top + dh)
            srcRect.set(0, 0, orig.width, orig.height)

            imgPaint.alpha = 255
            canvas.drawBitmap(orig, srcRect, dstRect, imgPaint)

            val aft = after
            if (aft != null && !aft.isRecycled) {
                val splitX = (vw * splitFrac).toInt()
                // Show generated hairstyle on the RIGHT side of the divider (or full when dragging left)
                canvas.save()
                canvas.clipRect(splitX, 0, vw, vh)
                imgPaint.alpha = (afterAlpha * 255f).toInt().coerceIn(0, 255)
                srcRect.set(0, 0, aft.width, aft.height)
                canvas.drawBitmap(aft, srcRect, dstRect, imgPaint)
                canvas.restore()

                // Divider line + handle
                val sx = splitX.toFloat()
                canvas.drawLine(sx, top.toFloat(), sx, (top + dh).toFloat(), linePaint)
                val cy = top + dh / 2f
                val r = dpF(16f)
                canvas.drawCircle(sx, cy, r, handlePaint)
                canvas.drawCircle(sx, cy, r, handleStroke)
                val chevPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF4B56E8.toInt()
                    textSize = dpF(13f)
                    typeface = Typeface.DEFAULT_BOLD
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("⇄", sx, cy + dpF(4.5f), chevPaint)

                // Corner badges
                drawBadge(canvas, "Before", (left + dpF(8f)).toFloat(), (top + dpF(8f)).toFloat())
                val aw = badgeText.measureText("After") + dpF(16f)
                drawBadge(canvas, "After", (left + dw - aw - dpF(8f)).toFloat(), (top + dpF(8f)).toFloat())
            }
        }

        private fun drawBadge(canvas: Canvas, text: String, x: Float, y: Float) {
            val padX = dpF(8f)
            val padY = dpF(4f)
            val tw = badgeText.measureText(text)
            val h = dpF(20f)
            canvas.drawRoundRect(x, y, x + tw + padX * 2, y + h, dpF(10f), dpF(10f), badgeBg)
            canvas.drawText(text, x + padX, y + h - padY - dpF(2f), badgeText)
        }
    }

    class StudioController(
        val dialog: Dialog,
        val compareView: BeforeAfterCompareView,
        val txtStatus: TextView,
        val progress: ProgressBar,
        val btnApply: Button,
        val btnDownloadParser: Button,
        val btnUseResult: Button,
        val btnSave: Button,
        val btnSendMask: Button,
        val refreshPresets: () -> Unit,
        val setBusyUi: (Boolean, String?) -> Unit,
    )

    fun show(
        ctx: Context,
        sourceImage: Bitmap,
        engineLabel: String,
        onDownloadParser: (ControllerRef: StudioController) -> Unit,
        onApplyPreset: (
            ctrl: StudioController,
            preset: HairStyleStudioEngine.HairPreset,
            strength: Float,
            faceLock: Boolean,
        ) -> Unit,
        onSendMask: (
            ctrl: StudioController,
            preset: HairStyleStudioEngine.HairPreset,
        ) -> Unit,
        onUseResult: (Bitmap, HairStyleStudioEngine.HairPreset) -> Unit,
        onSaveResult: (Bitmap) -> Unit,
    ): StudioController {
        fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
        val pKey = HairStyleStudioEngine.photoKey(sourceImage)

        val dialog = Dialog(ctx, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(0xFFF0F6FC.toInt()))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFEAF2FA.toInt())
            setPadding(dp(12), dp(14), dp(12), dp(12))
        }

        // Top Header
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        val btnBack = Button(ctx).apply {
            text = "← Back"
            isAllCaps = false
            textSize = 12f
            setTextColor(0xFF33475B.toInt())
            setBackgroundResource(R.drawable.bg_mage_btn_secondary)
            minWidth = 0; minHeight = dp(38)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { dialog.dismiss() }
        }
        val titleCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(10)
            }
        }
        val title = TextView(ctx).apply {
            text = "✨ Hairstyle Try-On"
            textSize = 16.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF0E1B2B.toInt())
        }
        val subtitle = TextView(ctx).apply {
            text = "Option 1 · ONNX Face Parsing + $engineLabel"
            textSize = 10.5f
            setTextColor(0xFF4B56E8.toInt())
        }
        titleCol.addView(title); titleCol.addView(subtitle)

        val btnUseResult = Button(ctx).apply {
            text = "Use ✓"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_mage_btn_primary)
            minWidth = 0; minHeight = dp(38)
            setPadding(dp(14), 0, dp(14), 0)
            isEnabled = false
        }
        header.addView(btnBack)
        header.addView(titleCol)
        header.addView(btnUseResult)
        root.addView(header)

        // State
        var selectedPreset = HairStyleStudioEngine.presets.first()
        var currentStrength = selectedPreset.recommendedStrength
        var currentAfter: Bitmap? = HairStyleStudioEngine.getCachedResult(pKey, selectedPreset.id)
        var isBusy = false

        // Preset Row (HairGenie-style circular cards)
        val presetScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(2), 0, dp(8))
        }
        val presetRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        presetScroll.addView(presetRow)
        root.addView(presetScroll)

        // Compare Preview Stage
        val previewCard = FrameLayout(ctx).apply {
            setBackgroundResource(R.drawable.bg_mage_card)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val compareView = BeforeAfterCompareView(ctx).apply {
            setImages(sourceImage, currentAfter, animateFade = false)
        }
        previewCard.addView(compareView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        root.addView(previewCard)

        // Controls Card
        val controls = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_mage_card)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val btnDownloadParser = Button(ctx).apply {
            text = "⬇ Download Hair & Face Parser ONNX (85 MB)"
            isAllCaps = false
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF0E1B2B.toInt())
            setBackgroundResource(R.drawable.bg_mage_btn_secondary)
            visibility = if (HairStyleStudioEngine.isInstalled(ctx)) View.GONE else View.VISIBLE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
            ).apply { bottomMargin = dp(6) }
        }
        controls.addView(btnDownloadParser)

        // Strength + Face Lock row
        val optRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        val strengthChips = listOf("Subtle" to 0.72f, "Natural" to 0.84f, "Full" to 0.92f)
        val chipButtons = mutableListOf<Pair<Float, Button>>()
        fun styleStrengthChips() {
            for ((v, b) in chipButtons) {
                val active = kotlin.math.abs(v - currentStrength) < 0.04f
                b.setBackgroundResource(if (active) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_chip)
                b.setTextColor(if (active) 0xFF4B56E8.toInt() else 0xFF33475B.toInt())
            }
        }
        for ((lbl, valF) in strengthChips) {
            val cb = Button(ctx).apply {
                text = lbl
                isAllCaps = false
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                minWidth = 0; minHeight = dp(32)
                setPadding(dp(10), 0, dp(10), 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)
                ).apply { marginEnd = dp(5) }
                setOnClickListener {
                    currentStrength = valF
                    styleStrengthChips()
                }
            }
            chipButtons += valF to cb
            optRow.addView(cb)
        }
        styleStrengthChips()
        val chkFaceLock = CheckBox(ctx).apply {
            text = "Face Lock"
            isChecked = true
            textSize = 11.5f
            setTextColor(0xFF0E1B2B.toInt())
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        optRow.addView(chkFaceLock)
        controls.addView(optRow)

        val progress = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8)
            ).apply { bottomMargin = dp(4) }
        }
        controls.addView(progress)

        val txtStatus = TextView(ctx).apply {
            text = if (HairStyleStudioEngine.isInstalled(ctx)) {
                "Pick a hairstyle above & tap Apply (${selectedPreset.label})"
            } else {
                "Download the 85 MB Hair & Face Parser once for 100% offline try-on."
            }
            textSize = 11.5f
            setTextColor(0xFF33475B.toInt())
            setPadding(0, 0, 0, dp(6))
        }
        controls.addView(txtStatus)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val btnApply = Button(ctx).apply {
            text = "✨ Apply ${selectedPreset.shortLabel}"
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_mage_btn_primary)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.5f).apply { marginEnd = dp(6) }
        }
        val btnSendMask = Button(ctx).apply {
            text = "Mask"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF4B56E8.toInt())
            setBackgroundResource(R.drawable.bg_mage_btn_secondary)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 0.75f).apply { marginEnd = dp(6) }
        }
        val btnSave = Button(ctx).apply {
            text = "Save"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF0E1B2B.toInt())
            setBackgroundResource(R.drawable.bg_mage_btn_secondary)
            isEnabled = currentAfter != null
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 0.75f)
        }
        btnRow.addView(btnApply)
        btnRow.addView(btnSendMask)
        btnRow.addView(btnSave)
        controls.addView(btnRow)
        root.addView(controls)

        lateinit var controller: StudioController

        fun rebuildPresets() {
            presetRow.removeAllViews()
            val cached = HairStyleStudioEngine.cachedPresetIds(pKey)
            for (preset in HairStyleStudioEngine.presets) {
                val active = preset.id == selectedPreset.id
                val isCached = preset.id in cached
                val item = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(6), dp(4), dp(6), dp(4))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (isBusy) return@setOnClickListener
                        selectedPreset = preset
                        currentStrength = preset.recommendedStrength
                        styleStrengthChips()
                        val hit = HairStyleStudioEngine.getCachedResult(pKey, preset.id)
                        currentAfter = hit
                        compareView.setImages(sourceImage, hit, animateFade = hit != null)
                        btnApply.text = if (hit != null) "↻ Re-apply ${preset.shortLabel}" else "✨ Apply ${preset.shortLabel}"
                        btnUseResult.isEnabled = hit != null
                        btnSave.isEnabled = hit != null
                        txtStatus.text = if (hit != null) {
                            "✓ ${preset.label} (cached instant view) · Drag slider to compare"
                        } else {
                            "${preset.label} selected · Tap Apply Hairstyle"
                        }
                        rebuildPresets()
                    }
                }
                val circleBg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (active) preset.accentColor else 0xFFFFFFFF.toInt())
                    setStroke(dp(if (active) 3 else 1), if (active) 0xFF0E1B2B.toInt() else 0xFFB8CCE0.toInt())
                }
                val badge = TextView(ctx).apply {
                    text = preset.emoji
                    textSize = 20f
                    gravity = Gravity.CENTER
                    background = circleBg
                    layoutParams = LinearLayout.LayoutParams(dp(50), dp(50))
                }
                val label = TextView(ctx).apply {
                    text = if (isCached) "✓ ${preset.shortLabel}" else preset.shortLabel
                    textSize = 10.5f
                    typeface = if (active || isCached) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (active) 0xFF0E1B2B.toInt() else 0xFF475569.toInt())
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(3) }
                }
                item.addView(badge)
                item.addView(label)
                presetRow.addView(item)
            }
        }

        controller = StudioController(
            dialog = dialog,
            compareView = compareView,
            txtStatus = txtStatus,
            progress = progress,
            btnApply = btnApply,
            btnDownloadParser = btnDownloadParser,
            btnUseResult = btnUseResult,
            btnSave = btnSave,
            btnSendMask = btnSendMask,
            refreshPresets = {
                val installed = HairStyleStudioEngine.isInstalled(ctx)
                btnDownloadParser.visibility = if (installed) View.GONE else View.VISIBLE
                val hit = HairStyleStudioEngine.getCachedResult(pKey, selectedPreset.id)
                currentAfter = hit
                compareView.setImages(sourceImage, hit, animateFade = hit != null)
                btnUseResult.isEnabled = hit != null
                btnSave.isEnabled = hit != null
                btnApply.text = if (hit != null) "↻ Re-apply ${selectedPreset.shortLabel}" else "✨ Apply ${selectedPreset.shortLabel}"
                rebuildPresets()
            },
            setBusyUi = { b, msg ->
                isBusy = b
                progress.visibility = if (b) View.VISIBLE else View.GONE
                btnApply.isEnabled = !b
                btnSendMask.isEnabled = !b
                btnDownloadParser.isEnabled = !b
                btnUseResult.isEnabled = !b && currentAfter != null
                btnSave.isEnabled = !b && currentAfter != null
                if (msg != null) txtStatus.text = msg
            }
        )

        btnDownloadParser.setOnClickListener {
            if (!isBusy) onDownloadParser(controller)
        }
        btnApply.setOnClickListener {
            if (!isBusy) onApplyPreset(controller, selectedPreset, currentStrength, chkFaceLock.isChecked)
        }
        btnSendMask.setOnClickListener {
            if (!isBusy) onSendMask(controller, selectedPreset)
        }
        btnUseResult.setOnClickListener {
            val res = currentAfter ?: return@setOnClickListener
            onUseResult(res, selectedPreset)
            dialog.dismiss()
        }
        btnSave.setOnClickListener {
            val res = currentAfter ?: return@setOnClickListener
            onSaveResult(res)
        }

        rebuildPresets()
        btnUseResult.isEnabled = currentAfter != null
        dialog.setContentView(root)
        dialog.show()
        return controller
    }
}
