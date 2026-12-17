package com.hcode91.stableandroid

import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * Dream Diffusion style 2-column Gallery Grid + Fullscreen Preview Dialog.
 * Supports All / Favorites filter, Favorite toggle, Delete confirmation,
 * Save Gallery (manual only), Save Cloud (manual only), Use in Inpaint, and Reuse Prompt.
 */
object GalleryScreenUi {

    private fun roundedBg(
        ctx: Context,
        bgHex: String,
        strokeHex: String? = null,
        radiusDp: Float = 18f,
    ): GradientDrawable {
        val d = ctx.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = radiusDp * d
            if (strokeHex != null) {
                setStroke((1.2f * d).toInt(), Color.parseColor(strokeHex))
            }
        }
    }

    private fun circleBg(ctx: Context, bgHex: String, strokeHex: String? = null): GradientDrawable {
        val d = ctx.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(bgHex))
            if (strokeHex != null) {
                setStroke((1f * d).toInt(), Color.parseColor(strokeHex))
            }
        }
    }

    fun renderGrid(
        ctx: Context,
        container: LinearLayout,
        items: List<AppGalleryItem>,
        onOpen: (AppGalleryItem) -> Unit,
        onToggleFavorite: (AppGalleryItem) -> Unit,
        onDeleteConfirmed: (AppGalleryItem) -> Unit,
    ) {
        container.removeAllViews()
        if (items.isEmpty()) return

        val d = ctx.resources.displayMetrics.density
        val gap = (12 * d).toInt()
        val screenW = ctx.resources.displayMetrics.widthPixels
        val cardSize = ((screenW - (40 * d).toInt()) / 2).coerceAtLeast((130 * d).toInt())

        for (i in items.indices step 2) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = gap
                }
            }

            row.addView(buildCard(ctx, items[i], cardSize, true, onOpen, onToggleFavorite, onDeleteConfirmed))
            if (i + 1 < items.size) {
                row.addView(buildCard(ctx, items[i + 1], cardSize, false, onOpen, onToggleFavorite, onDeleteConfirmed))
            } else {
                row.addView(View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                        marginStart = gap / 2
                    }
                })
            }
            container.addView(row)
        }
    }

    private fun buildCard(
        ctx: Context,
        item: AppGalleryItem,
        cardHeightPx: Int,
        isLeft: Boolean,
        onOpen: (AppGalleryItem) -> Unit,
        onToggleFavorite: (AppGalleryItem) -> Unit,
        onDeleteConfirmed: (AppGalleryItem) -> Unit,
    ): FrameLayout {
        val d = ctx.resources.displayMetrics.density
        val halfGap = (6 * d).toInt()
        val card = FrameLayout(ctx).apply {
            background = roundedBg(ctx, "#8CFFFFFF", "#CCFFFFFF", 18f)
            clipToOutline = true
            elevation = 4 * d
            layoutParams = LinearLayout.LayoutParams(0, cardHeightPx, 1f).apply {
                if (isLeft) marginEnd = halfGap else marginStart = halfGap
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpen(item) }
        }

        val iv = ImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = item.prompt.ifBlank { item.modeName }
        }
        val f = File(item.filePath)
        if (f.exists()) {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeFile(f.absolutePath, opts)?.let { iv.setImageBitmap(it) }
        }
        card.addView(iv)

        // Top-left Favorite Heart circle (Dream Diffusion style)
        val btnFav = TextView(ctx).apply {
            text = if (item.isFavorite) "❤" else "♡"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(if (item.isFavorite) Color.parseColor("#FF4D6D") else Color.WHITE)
            background = circleBg(ctx, "#8A000000")
            contentDescription = "Favorite"
            layoutParams = FrameLayout.LayoutParams((38 * d).toInt(), (38 * d).toInt()).apply {
                gravity = Gravity.TOP or Gravity.START
                setMargins((8 * d).toInt(), (8 * d).toInt(), 0, 0)
            }
            setOnClickListener { onToggleFavorite(item) }
        }
        card.addView(btnFav)

        // Top-right soft red Delete Trash circle (Dream Diffusion style)
        val btnDel = TextView(ctx).apply {
            text = "🗑"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#7F1D1D"))
            background = circleBg(ctx, "#D9FEE2E2", "#66FFFFFF")
            contentDescription = "Delete"
            layoutParams = FrameLayout.LayoutParams((38 * d).toInt(), (38 * d).toInt()).apply {
                gravity = Gravity.TOP or Gravity.END
                setMargins(0, (8 * d).toInt(), (8 * d).toInt(), 0)
            }
            setOnClickListener { confirmDelete(ctx, item, onDeleteConfirmed) }
        }
        card.addView(btnDel)

        // Bottom row: timestamp pill + optional Cloud badge
        val bottomRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM
                setMargins((8 * d).toInt(), 0, (8 * d).toInt(), (8 * d).toInt())
            }
        }
        val tsPill = TextView(ctx).apply {
            text = item.formattedTimestamp()
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0E1B2B"))
            background = roundedBg(ctx, "#CCFFFFFF", null, 8f)
            setPadding((7 * d).toInt(), (3 * d).toInt(), (7 * d).toInt(), (3 * d).toInt())
        }
        bottomRow.addView(tsPill)
        bottomRow.addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        if (!item.cloudinaryUrl.isNullOrBlank()) {
            val cloudBadge = TextView(ctx).apply {
                text = "☁"
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = circleBg(ctx, "#E60D9488")
                contentDescription = "Saved to Girls Cloud"
                layoutParams = LinearLayout.LayoutParams((24 * d).toInt(), (24 * d).toInt())
            }
            bottomRow.addView(cloudBadge)
        }
        card.addView(bottomRow)
        return card
    }

    private fun confirmDelete(
        ctx: Context,
        item: AppGalleryItem,
        onDeleteConfirmed: (AppGalleryItem) -> Unit,
    ) {
        AlertDialog.Builder(ctx)
            .setTitle("Delete image?")
            .setMessage("This will permanently remove the image from app gallery.")
            .setPositiveButton("Delete") { _, _ -> onDeleteConfirmed(item) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showFullscreen(
        ctx: Context,
        initialItem: AppGalleryItem,
        onGetFresh: (String) -> AppGalleryItem?,
        onToggleFavorite: (AppGalleryItem) -> Unit,
        onSaveGallery: (AppGalleryItem, Bitmap) -> Unit,
        onSaveCloud: (AppGalleryItem, Bitmap) -> Unit,
        onUseInInpaint: (AppGalleryItem, Bitmap) -> Unit,
        onReusePrompt: (String) -> Unit,
        onDeleteConfirmed: (AppGalleryItem) -> Unit,
    ) {
        val f = File(initialItem.filePath)
        val bmp = if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
        if (bmp == null) {
            Toast.makeText(ctx, "Image file no longer exists", Toast.LENGTH_SHORT).show()
            onDeleteConfirmed(initialItem)
            return
        }

        val d = ctx.resources.displayMetrics.density
        val dlg = Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(ctx).apply {
            setBackgroundColor(Color.BLACK)
        }
        val zoomView = ZoomImageView(ctx).apply {
            bitmap = bmp
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(zoomView)

        // Top translucent info + close bar
        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#B3000000"))
            setPadding((14 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.TOP }
        }
        val infoCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        infoCol.addView(TextView(ctx).apply {
            text = initialItem.modeName
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        infoCol.addView(TextView(ctx).apply {
            text = "${initialItem.width}×${initialItem.height} · seed ${initialItem.seed} · ${initialItem.formattedTimestamp()}"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CCF0F9FF"))
        })
        topBar.addView(infoCol)

        if (initialItem.prompt.isNotBlank()) {
            topBar.addView(Button(ctx).apply {
                text = "Copy Prompt"
                isAllCaps = false
                textSize = 11.5f
                setTextColor(Color.WHITE)
                background = roundedBg(ctx, "#554B56E8", "#88FFFFFF", 10f)
                setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (36 * d).toInt()
                ).apply { marginEnd = (8 * d).toInt() }
                setOnClickListener {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Prompt", initialItem.prompt))
                    Toast.makeText(ctx, "Prompt copied", Toast.LENGTH_SHORT).show()
                }
            })
        }

        topBar.addView(Button(ctx).apply {
            text = "✕"
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            background = roundedBg(ctx, "#55FFFFFF", null, 18f)
            layoutParams = LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt())
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(topBar)

        // Bottom Dream Diffusion action panel
        val bottomPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#CC09131F"))
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.BOTTOM }
        }

        fun makeActionBtn(label: String, bgHex: String, textHex: String, marginEndPx: Int = (6 * d).toInt()): Button {
            return Button(ctx).apply {
                text = label
                isAllCaps = false
                textSize = 12f
                isSingleLine = true
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textHex))
                background = roundedBg(ctx, bgHex, "#55FFFFFF", 12f)
                setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                    marginEnd = marginEndPx
                }
            }
        }

        val row1 = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        val favBtn = makeActionBtn(
            if ((onGetFresh(initialItem.id) ?: initialItem).isFavorite) "❤ Favorited" else "♡ Favorite",
            "#E6FFFFFF",
            "#BE185D"
        )
        favBtn.setOnClickListener {
            val cur = onGetFresh(initialItem.id) ?: initialItem
            onToggleFavorite(cur)
            val updated = onGetFresh(initialItem.id) ?: cur.copy(isFavorite = !cur.isFavorite)
            favBtn.text = if (updated.isFavorite) "❤ Favorited" else "♡ Favorite"
        }
        val saveGalBtn = makeActionBtn("📱 Save Gallery", "#4B56E8", "#FFFFFF")
        saveGalBtn.setOnClickListener {
            val cur = onGetFresh(initialItem.id) ?: initialItem
            onSaveGallery(cur, bmp)
        }
        val saveCloudBtn = makeActionBtn(
            if ((onGetFresh(initialItem.id) ?: initialItem).cloudinaryUrl != null) "☁ Saved" else "☁ Save Cloud",
            "#0891B2",
            "#FFFFFF",
            0
        )
        saveCloudBtn.setOnClickListener {
            val cur = onGetFresh(initialItem.id) ?: initialItem
            onSaveCloud(cur, bmp)
        }
        row1.addView(favBtn)
        row1.addView(saveGalBtn)
        row1.addView(saveCloudBtn)

        val row2 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val editBtn = makeActionBtn("✏ Use in Inpaint", "#E6FFFFFF", "#0E1B2B")
        editBtn.setOnClickListener {
            dlg.dismiss()
            onUseInInpaint(onGetFresh(initialItem.id) ?: initialItem, bmp)
        }
        val reuseBtn = makeActionBtn("📝 Reuse Prompt", "#E6FFFFFF", "#4B56E8")
        reuseBtn.isEnabled = initialItem.prompt.isNotBlank()
        reuseBtn.alpha = if (initialItem.prompt.isNotBlank()) 1f else 0.45f
        reuseBtn.setOnClickListener {
            dlg.dismiss()
            onReusePrompt(initialItem.prompt)
        }
        val delBtn = makeActionBtn("🗑 Delete", "#FEE2E2", "#B91C1C", 0)
        delBtn.setOnClickListener {
            confirmDelete(ctx, onGetFresh(initialItem.id) ?: initialItem) { target ->
                dlg.dismiss()
                onDeleteConfirmed(target)
            }
        }
        row2.addView(editBtn)
        row2.addView(reuseBtn)
        row2.addView(delBtn)

        bottomPanel.addView(row1)
        bottomPanel.addView(row2)
        root.addView(bottomPanel)

        dlg.setContentView(root)
        dlg.show()
    }
}
