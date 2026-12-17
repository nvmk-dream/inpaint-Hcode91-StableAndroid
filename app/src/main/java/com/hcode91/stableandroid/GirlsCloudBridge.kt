package com.hcode91.stableandroid

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.DocumentsContract
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Direct two-way bridge between Inpaint Studio and My Dream Women's Girls Cloud
 * (Cloudinary + Render backend metadata) & Mobile Custom Folder SAF Picker/Saver.
 */
object GirlsCloudBridge {

    const val DEFAULT_API_BASE = "https://my-dream-women-v-3-0.onrender.com"
    const val CLOUDINARY_CLOUD = "dazmrxsyc"
    const val CLOUDINARY_PRESET = "my_girls_upload"
    const val COMMON_CHAR_ID = "common"
    const val COMMON_STYLE_ID = "common"

    data class CharacterFolder(
        val id: String,
        val name: String,
        val isCommon: Boolean = false,
        val isCustom: Boolean = false,
    )

    data class StyleFolder(
        val id: String,
        val name: String,
    )

    data class CloudPhoto(
        val publicId: String,
        val originalUrl: String,
        val thumbnailUrl: String,
    )

    @Volatile var apiBaseOverride: String? = null
    @Volatile var syncedCustomCharsJson: String? = null
    @Volatile var syncedPhotoStylesJson: String? = null

    private fun apiBase(): String =
        (apiBaseOverride?.takeIf { it.isNotBlank() } ?: DEFAULT_API_BASE).trimEnd('/')

    private val builtInCharacters = listOf(
        CharacterFolder(COMMON_CHAR_ID, "Common (All / General)", isCommon = true),
        CharacterFolder("kiruthika", "கிருத்திகா (Kiruthika)"),
        CharacterFolder("priya", "ப்ரியா (Priya)"),
        CharacterFolder("arya_machi", "லதா (Latha)"),
        CharacterFolder("lakshmi", "காவ்யா (Kavya)"),
        CharacterFolder("divya", "திவ்யா மிஸ் (Divya Miss)"),
        CharacterFolder("ramya_wife", "மனைவி ராம்யா (Ramya)"),
        CharacterFolder("rani_mamiyar", "மாமியார் ராணி (Rani)"),
        CharacterFolder("sudha", "சுதா (Sudha)"),
        CharacterFolder("anitha", "அனிதா (Anitha)"),
        CharacterFolder("malar", "மலர் (Malar)"),
        CharacterFolder("sumathi", "சுமதி (Sumathi)"),
        CharacterFolder("maithili", "மைதிலி (Maithili)"),
        CharacterFolder("selvi_wife", "மனைவி செல்வி (Selvi)"),
        CharacterFolder("janani_ex", "முன்னாள் காதலி ஜானனி (Janani)"),
        CharacterFolder("kayal_machinichi", "மச்சினிச்சி கயல் (Kayal)"),
        CharacterFolder("geetha", "கீதா (Geetha)"),
        CharacterFolder("mani", "மணி (Mani)"),
        CharacterFolder("gowri", "கௌரி (Gowri)"),
        CharacterFolder("anu", "அனு (Anu)"),
        CharacterFolder("kallaatam", "கல்லாட்டம் (Kallaatam)"),
    )

    private val fallbackStyles = listOf(
        StyleFolder("saree", "Saree / Traditional"),
        StyleFolder("modern", "Modern / Casual"),
        StyleFolder("selfie", "Selfie / Portrait"),
        StyleFolder("glamour", "Glamour / Night"),
        StyleFolder("bedroom", "Bedroom / Intimate"),
        StyleFolder("lingerie", "Lingerie / Bold"),
        StyleFolder("outdoor", "Outdoor / Travel"),
        StyleFolder("saved", "Inpaint / Edits"),
    )

    fun cloudFolderPath(charId: String, styleId: String): String =
        if (charId == COMMON_CHAR_ID) "my-girls/common" else "my-girls/$charId/$styleId"

    private fun folderToTag(folder: String): String {
        val bytes = folder.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder("cfl_")
        for (b in bytes) sb.append("%02x".format(b.toInt() and 0xFF))
        return sb.toString()
    }

    private fun encodePathParts(publicId: String): String =
        publicId.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    fun originalUrlFor(publicId: String): String =
        "https://res.cloudinary.com/$CLOUDINARY_CLOUD/image/upload/${encodePathParts(publicId)}"

    fun thumbUrlFor(originalUrl: String): String {
        val marker = "/image/upload/"
        val idx = originalUrl.indexOf(marker)
        if (idx < 0) return originalUrl
        return originalUrl.substring(0, idx + marker.length) +
            "f_auto,q_auto,c_fill,w_280,h_280/" +
            originalUrl.substring(idx + marker.length)
    }

    private fun httpGetString(urlStr: String, timeoutMs: Int = 15000): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code: ${body.take(120)}")
            return body
        } finally {
            conn.disconnect()
        }
    }

    private fun httpPostJson(urlStr: String, body: JSONObject, timeoutMs: Int = 12000): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    fun fetchCharacters(): List<CharacterFolder> {
        val out = LinkedHashMap<String, CharacterFolder>()
        for (c in builtInCharacters) out[c.id] = c

        fun mergeJsonArray(raw: String?) {
            if (raw.isNullOrBlank()) return
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim()
                    if (id.isNotEmpty() && name.isNotEmpty() && id !in out) {
                        out[id] = CharacterFolder(id, name, isCommon = (id == COMMON_CHAR_ID), isCustom = true)
                    }
                }
            } catch (_: Throwable) { }
        }

        mergeJsonArray(syncedCustomCharsJson)
        try {
            val res = httpGetString("${apiBase()}/api/cloudinary/meta?key=cloud_custom_chars", 8000)
            val obj = JSONObject(res)
            val value = obj.opt("value")
            when (value) {
                is JSONArray -> mergeJsonArray(value.toString())
                is String -> mergeJsonArray(value)
            }
        } catch (_: Throwable) { }

        return out.values.toList()
    }

    fun fetchPhotoStyles(): List<StyleFolder> {
        val out = LinkedHashMap<String, StyleFolder>()

        fun parseArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("folderName").ifBlank { obj.optString("id") }.trim()
                val label = obj.optString("name").ifBlank { obj.optString("label") }.ifBlank { id }.trim()
                if (id.isNotEmpty() && id !in out) {
                    out[id] = StyleFolder(id, label)
                }
            }
        }

        syncedPhotoStylesJson?.let {
            try { parseArray(JSONArray(it)) } catch (_: Throwable) { }
        }
        try {
            val res = httpGetString("${apiBase()}/api/photo-styles", 9000)
            val obj = JSONObject(res)
            parseArray(obj.optJSONArray("styles"))
        } catch (_: Throwable) { }

        if (out.isEmpty()) {
            for (s in fallbackStyles) out[s.id] = s
        }
        return out.values.toList()
    }

    fun fetchFolderPhotos(charId: String, styleId: String): List<CloudPhoto> {
        val folder = cloudFolderPath(charId, styleId)
        val encoded = URLEncoder.encode(folder, "UTF-8")
        val body = httpGetString("${apiBase()}/api/cloudinary/list?folder=$encoded", 15000)
        val obj = JSONObject(body)
        val arr = obj.optJSONArray("images") ?: return emptyList()
        val seen = HashSet<String>()
        val list = mutableListOf<CloudPhoto>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val pubId = item.optString("public_id").trim()
            if (pubId.isEmpty() || pubId in seen) continue
            seen += pubId
            val candidate = item.optString("originalUrl")
                .ifBlank { item.optString("url") }
                .ifBlank { item.optString("secure_url") }
            val orig = if (candidate.startsWith("http")) candidate else originalUrlFor(pubId)
            list += CloudPhoto(pubId, orig, thumbUrlFor(orig))
        }
        return list
    }

    fun downloadBitmap(urlStr: String, maxDim: Int = 2048): Bitmap {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20000
            readTimeout = 30000
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Download HTTP $code")
            val bytes = BufferedInputStream(conn.inputStream).use { it.readBytes() }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            var sample = 1
            while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
            val dec = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, dec)
                ?: throw IllegalStateException("Could not decode image")
        } finally {
            conn.disconnect()
        }
    }

    fun uploadBitmapToCloud(bmp: Bitmap, charId: String, styleId: String): CloudPhoto {
        val folder = cloudFolderPath(charId, styleId)
        val tag = folderToTag(folder)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        val imgBytes = baos.toByteArray()
        val boundary = "----InpaintCloud${UUID.randomUUID().toString().replace("-", "")}"
        val endpoint = "https://api.cloudinary.com/v1_1/$CLOUDINARY_CLOUD/image/upload"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 25000
            readTimeout = 60000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        val filename = "inpaint_${System.currentTimeMillis()}.png"
        try {
            DataOutputStream(conn.outputStream).use { out ->
                fun writeField(name: String, value: String) {
                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                    out.write(value.toByteArray(Charsets.UTF_8))
                    out.writeBytes("\r\n")
                }
                writeField("upload_preset", CLOUDINARY_PRESET)
                writeField("folder", folder)
                writeField("tags", tag)

                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n")
                out.writeBytes("Content-Type: image/png\r\n\r\n")
                out.write(imgBytes)
                out.writeBytes("\r\n")
                out.writeBytes("--$boundary--\r\n")
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                throw IllegalStateException("Cloudinary upload HTTP $code: ${resp.take(180)}")
            }
            val data = JSONObject(resp)
            val secureUrl = data.optString("secure_url").ifBlank { data.optString("url") }
            val publicId = data.optString("public_id")
            if (secureUrl.isBlank() || publicId.isBlank()) {
                throw IllegalStateException("Invalid Cloudinary response")
            }
            // Track in Render backend so My Dream Women Girls Cloud immediately shows it
            try {
                val trackBody = JSONObject().apply {
                    put("folder", folder)
                    put("public_id", publicId)
                    put("url", secureUrl)
                    put("created_at", java.time.Instant.now().toString())
                }
                httpPostJson("${apiBase()}/api/cloudinary/track", trackBody, 10000)
            } catch (_: Throwable) { }

            return CloudPhoto(publicId, secureUrl, thumbUrlFor(secureUrl))
        } finally {
            conn.disconnect()
        }
    }

    // ---------------- Dream Diffusion Crystal Glass Popup UI Helpers ----------------

    private fun makePastelCard(ctx: Context, bgHex: String = "#F2FFFFFF", strokeHex: String = "#CCBEE9F4", radiusDp: Float = 16f): GradientDrawable {
        val d = ctx.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = radiusDp * d
            setStroke((1.2f * d).toInt(), Color.parseColor(strokeHex))
        }
    }

    private fun makePastelGradientBtn(ctx: Context, radiusDp: Float = 14f): GradientDrawable {
        val d = ctx.resources.displayMetrics.density
        return GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#5B5CF6"), Color.parseColor("#4B6EF5"), Color.parseColor("#0891B2"))
        ).apply {
            cornerRadius = radiusDp * d
        }
    }

    private fun styleOptionRow(ctx: Context, title: String, subtitle: String? = null, highlight: Boolean = false): LinearLayout {
        val d = ctx.resources.displayMetrics.density
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makePastelCard(
                ctx,
                bgHex = if (highlight) "#E8ECFF" else "#F2FFFFFF",
                strokeHex = if (highlight) "#4B56E8" else "#B3DCEEF5",
                radiusDp = 14f
            )
            setPadding((14 * d).toInt(), (11 * d).toInt(), (14 * d).toInt(), (11 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }

            addView(TextView(ctx).apply {
                text = title
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(if (highlight) "#4B56E8" else "#0E1B2B"))
            })
            if (!subtitle.isNullOrBlank()) {
                addView(TextView(ctx).apply {
                    text = subtitle
                    textSize = 11.5f
                    setTextColor(Color.parseColor("#33475B"))
                })
            }
        }
    }

    /**
     * Source Picker Popup:
     * Character Folder (Common first!) -> Style Subfolder -> Photo Grid -> 1-tap loads bitmap.
     */
    fun showCloudSourcePicker(
        ctx: Context,
        uiHandler: android.os.Handler,
        onPhotoPicked: (Bitmap, label: String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val d = ctx.resources.displayMetrics.density
        val dlg = AlertDialog.Builder(ctx).create()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EBF7FC"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val btnBack = Button(ctx).apply {
            text = "◀ Back"
            isAllCaps = false
            textSize = 12f
            setTextColor(Color.parseColor("#4B56E8"))
            background = makePastelCard(ctx, "#F2FFFFFF", "#B3DCEEF5", 12f)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (34 * d).toInt()).apply {
                marginEnd = (8 * d).toInt()
            }
        }
        val txtTitle = TextView(ctx).apply {
            text = "☁ Girls Cloud · Select Character"
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0E1B2B"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClose = Button(ctx).apply {
            text = "✕"
            textSize = 13f
            setTextColor(Color.parseColor("#0E1B2B"))
            background = makePastelCard(ctx, "#F2FFFFFF", "#B3DCEEF5", 12f)
            layoutParams = LinearLayout.LayoutParams((36 * d).toInt(), (34 * d).toInt())
            setOnClickListener { dlg.dismiss() }
        }
        headerRow.addView(btnBack)
        headerRow.addView(txtTitle)
        headerRow.addView(btnClose)
        root.addView(headerRow)

        val progress = ProgressBar(ctx).apply {
            visibility = View.VISIBLE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = (10 * d).toInt()
            }
        }
        root.addView(progress)

        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (420 * d).toInt()).apply {
                topMargin = (10 * d).toInt()
            }
        }
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        root.addView(scroll)

        dlg.setView(root)
        dlg.show()

        var charsCache: List<CharacterFolder> = builtInCharacters
        var stylesCache: List<StyleFolder> = fallbackStyles
        var selectedChar: CharacterFolder? = null
        var selectedStyle: StyleFolder? = null

        // Wait — Kotlin inner local functions can't mutual-recurse cleanly before declaration; use holder lambdas!
        var goChars: () -> Unit = {}
        var goStyles: (CharacterFolder) -> Unit = {}
        var goPhotos: (CharacterFolder, StyleFolder) -> Unit = { _, _ -> }

        goPhotos = { char, style ->
            selectedStyle = style
            btnBack.visibility = View.VISIBLE
            txtTitle.text = if (char.isCommon) "☁ Common Photos" else "☁ ${char.name} · ${style.name}"
            body.removeAllViews()
            progress.visibility = View.VISIBLE
            btnBack.setOnClickListener { if (char.isCommon) goChars() else goStyles(char) }
            thread(name = "cloud-list-photos2") {
                try {
                    val photos = fetchFolderPhotos(char.id, style.id)
                    uiHandler.post {
                        if (!dlg.isShowing) return@post
                        progress.visibility = View.GONE
                        body.removeAllViews()
                        if (photos.isEmpty()) {
                            body.addView(TextView(ctx).apply {
                                text = "இந்த folder-இல் photos இல்லை."
                                textSize = 13.5f
                                gravity = Gravity.CENTER
                                setPadding(0, (40 * d).toInt(), 0, (40 * d).toInt())
                                setTextColor(Color.parseColor("#33475B"))
                            })
                            return@post
                        }
                        val grid = GridLayout(ctx).apply { columnCount = 3 }
                        val cellPx = ((ctx.resources.displayMetrics.widthPixels - (84 * d)) / 3f).toInt().coerceAtLeast((84 * d).toInt())
                        for (p in photos) {
                            val iv = ImageView(ctx).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                background = makePastelCard(ctx, "#F2FFFFFF", "#B3DCEEF5", 10f)
                                clipToOutline = true
                                layoutParams = GridLayout.LayoutParams().apply {
                                    width = cellPx
                                    height = cellPx
                                    setMargins((3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt())
                                }
                                setOnClickListener {
                                    progress.visibility = View.VISIBLE
                                    txtTitle.text = "Downloading photo…"
                                    thread(name = "cloud-dl-photo2") {
                                        try {
                                            val bmp = downloadBitmap(p.originalUrl, 2048)
                                            uiHandler.post {
                                                dlg.dismiss()
                                                onPhotoPicked(bmp, if (char.isCommon) "Common" else "${char.name}/${style.name}")
                                            }
                                        } catch (t: Throwable) {
                                            uiHandler.post {
                                                progress.visibility = View.GONE
                                                txtTitle.text = if (char.isCommon) "☁ Common Photos" else "☁ ${char.name} · ${style.name}"
                                                onError("Download failed: ${t.message}")
                                            }
                                        }
                                    }
                                }
                            }
                            grid.addView(iv)
                            thread(name = "cloud-thumb2") {
                                try {
                                    val tb = downloadBitmap(p.thumbnailUrl, 320)
                                    uiHandler.post { if (dlg.isShowing) iv.setImageBitmap(tb) }
                                } catch (_: Throwable) { }
                            }
                        }
                        body.addView(grid)
                    }
                } catch (t: Throwable) {
                    uiHandler.post {
                        if (!dlg.isShowing) return@post
                        progress.visibility = View.GONE
                        body.addView(TextView(ctx).apply {
                            text = "Load failed: ${t.message}"
                            setTextColor(Color.parseColor("#DC2626"))
                        })
                    }
                }
            }
        }

        goStyles = { char ->
            selectedChar = char
            if (char.isCommon) {
                goPhotos(char, StyleFolder(COMMON_STYLE_ID, "Common"))
            } else {
                btnBack.visibility = View.VISIBLE
                txtTitle.text = "☁ ${char.name} · Select Style"
                body.removeAllViews()
                progress.visibility = View.GONE
                btnBack.setOnClickListener { goChars() }
                for (st in stylesCache) {
                    val row = styleOptionRow(ctx, "📁 ${st.name}", "my-girls/${char.id}/${st.id}")
                    row.setOnClickListener { goPhotos(char, st) }
                    body.addView(row)
                }
            }
        }

        goChars = {
            selectedChar = null
            selectedStyle = null
            btnBack.visibility = View.GONE
            txtTitle.text = "☁ Girls Cloud · Select Character"
            body.removeAllViews()
            progress.visibility = View.GONE
            for (c in charsCache) {
                val sub = if (c.isCommon) "my-girls/common (Direct Photos)" else "Character → Style Subfolder"
                val row = styleOptionRow(ctx, if (c.isCommon) "★ ${c.name}" else "👤 ${c.name}", sub, highlight = c.isCommon)
                row.setOnClickListener { goStyles(c) }
                body.addView(row)
            }
        }

        thread(name = "cloud-meta-load") {
            val chars = fetchCharacters()
            val styles = fetchPhotoStyles()
            uiHandler.post {
                if (!dlg.isShowing) return@post
                charsCache = chars
                stylesCache = styles
                goChars()
            }
        }
    }

    /**
     * Save Cloud Popup (matches user's flowchart):
     * (Save cloud) -> Character folder Select (Common included!) -> photo style folder Select -> Save
     */
    fun showSaveCloudPopup(
        ctx: Context,
        uiHandler: android.os.Handler,
        bitmap: Bitmap,
        onSaved: (folderLabel: String) -> Unit,
        onError: (String) -> Unit,
        onUploadedUrl: ((String) -> Unit)? = null,
    ) {
        val d = ctx.resources.displayMetrics.density
        val dlg = AlertDialog.Builder(ctx).create()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EBF7FC"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        val txtHeader = TextView(ctx).apply {
            text = "☁ Save to Girls Cloud"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0E1B2B"))
        }
        val txtStep = TextView(ctx).apply {
            text = "1. Character folder Select (Common included)"
            textSize = 12.5f
            setTextColor(Color.parseColor("#33475B"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (4 * d).toInt()
            }
        }
        root.addView(txtHeader)
        root.addView(txtStep)

        val progress = ProgressBar(ctx).apply {
            visibility = View.VISIBLE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = (8 * d).toInt()
            }
        }
        root.addView(progress)

        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (340 * d).toInt()).apply {
                topMargin = (8 * d).toInt()
            }
        }
        val listBody = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listBody)
        root.addView(scroll)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * d).toInt()
            }
        }
        val btnBack = Button(ctx).apply {
            text = "◀ Back"
            isAllCaps = false
            visibility = View.GONE
            setTextColor(Color.parseColor("#4B56E8"))
            background = makePastelCard(ctx, "#F2FFFFFF", "#B3DCEEF5", 12f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (40 * d).toInt()).apply {
                marginEnd = (8 * d).toInt()
            }
        }
        val btnCancel = Button(ctx).apply {
            text = "Cancel"
            isAllCaps = false
            setTextColor(Color.parseColor("#33475B"))
            background = makePastelCard(ctx, "#F2FFFFFF", "#B3DCEEF5", 12f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (40 * d).toInt()).apply {
                marginEnd = (8 * d).toInt()
            }
            setOnClickListener { dlg.dismiss() }
        }
        val btnSave = Button(ctx).apply {
            text = "☁ Save"
            isAllCaps = false
            isEnabled = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = makePastelGradientBtn(ctx, 12f)
            alpha = 0.45f
            layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f)
        }
        btnRow.addView(btnBack)
        btnRow.addView(btnCancel)
        btnRow.addView(btnSave)
        root.addView(btnRow)

        dlg.setView(root)
        dlg.show()

        var charsCache: List<CharacterFolder> = builtInCharacters
        var stylesCache: List<StyleFolder> = fallbackStyles
        var chosenChar: CharacterFolder? = null
        var chosenStyle: StyleFolder? = null

        fun updateSaveBtn() {
            val ready = chosenChar != null && (chosenChar!!.isCommon || chosenStyle != null)
            btnSave.isEnabled = ready
            btnSave.alpha = if (ready) 1f else 0.45f
            btnSave.text = when {
                chosenChar?.isCommon == true -> "☁ Save to Common"
                chosenChar != null && chosenStyle != null -> "☁ Save (${chosenStyle!!.name})"
                else -> "☁ Save"
            }
        }

        var showChars: () -> Unit = {}
        var showStyles: (CharacterFolder) -> Unit = {}

        showStyles = { ch ->
            chosenChar = ch
            if (ch.isCommon) {
                chosenStyle = StyleFolder(COMMON_STYLE_ID, "Common")
                txtStep.text = "Selected: Common (my-girls/common) — Tap Save below"
                listBody.removeAllViews()
                listBody.addView(styleOptionRow(ctx, "★ Common Folder Selected", "Ready to save to my-girls/common", highlight = true))
                btnBack.visibility = View.VISIBLE
                btnBack.setOnClickListener { showChars() }
                updateSaveBtn()
            } else {
                chosenStyle = null
                txtStep.text = "2. Photo style folder Select (${ch.name})"
                btnBack.visibility = View.VISIBLE
                btnBack.setOnClickListener { showChars() }
                listBody.removeAllViews()
                for (st in stylesCache) {
                    val isSel = chosenStyle?.id == st.id
                    val row = styleOptionRow(ctx, "📁 ${st.name}", "my-girls/${ch.id}/${st.id}", highlight = isSel)
                    row.setOnClickListener {
                        chosenStyle = st
                        for (i in 0 until listBody.childCount) {
                            val child = listBody.getChildAt(i)
                            child.background = makePastelCard(
                                ctx,
                                if (i == stylesCache.indexOf(st)) "#E8ECFF" else "#F2FFFFFF",
                                if (i == stylesCache.indexOf(st)) "#4B56E8" else "#B3DCEEF5",
                                14f
                            )
                        }
                        txtStep.text = "3. Ready: ${ch.name} → ${st.name} (Tap Save)"
                        updateSaveBtn()
                    }
                    listBody.addView(row)
                }
                updateSaveBtn()
            }
        }

        showChars = {
            chosenChar = null
            chosenStyle = null
            btnBack.visibility = View.GONE
            txtStep.text = "1. Character folder Select (Common included)"
            listBody.removeAllViews()
            for (c in charsCache) {
                val sub = if (c.isCommon) "my-girls/common" else "Select Character → Style Subfolder"
                val row = styleOptionRow(ctx, if (c.isCommon) "★ ${c.name}" else "👤 ${c.name}", sub, highlight = c.isCommon)
                row.setOnClickListener { showStyles(c) }
                listBody.addView(row)
            }
            updateSaveBtn()
        }

        btnSave.setOnClickListener {
            val ch = chosenChar ?: return@setOnClickListener
            val st = chosenStyle ?: if (ch.isCommon) StyleFolder(COMMON_STYLE_ID, "Common") else return@setOnClickListener
            btnSave.isEnabled = false
            btnBack.isEnabled = false
            progress.visibility = View.VISIBLE
            txtStep.text = "Uploading to Girls Cloud…"
            thread(name = "cloud-save-upload") {
                try {
                    val uploaded = uploadBitmapToCloud(bitmap, ch.id, st.id)
                    val label = if (ch.isCommon) "Girls Cloud / Common" else "Girls Cloud / ${ch.name} / ${st.name}"
                    uiHandler.post {
                        dlg.dismiss()
                        onUploadedUrl?.invoke(uploaded.originalUrl)
                        onSaved(label)
                    }
                } catch (t: Throwable) {
                    uiHandler.post {
                        progress.visibility = View.GONE
                        btnSave.isEnabled = true
                        btnBack.isEnabled = true
                        txtStep.text = "Upload failed: ${t.message}"
                        onError("Cloud save failed: ${t.message}")
                    }
                }
            }
        }

        thread(name = "cloud-save-meta") {
            val chars = fetchCharacters()
            val styles = fetchPhotoStyles()
            uiHandler.post {
                if (!dlg.isShowing) return@post
                progress.visibility = View.GONE
                charsCache = chars
                stylesCache = styles
                showChars()
            }
        }
    }

    /**
     * Save Gallery Popup (matches user's flowchart):
     * (Save gallary) -> Mobile Custom Folder Select -> Save
     */
    fun showSaveGalleryPopup(
        ctx: Context,
        savedTreeUriStr: String?,
        onPickCustomFolder: () -> Unit,
        onSaveToDefault: () -> Unit,
        onSaveToCustomFolder: (Uri) -> Unit,
    ) {
        val d = ctx.resources.displayMetrics.density
        val dlg = AlertDialog.Builder(ctx).create()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EBF7FC"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }
        root.addView(TextView(ctx).apply {
            text = "📱 Save to Mobile Gallery"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0E1B2B"))
        })
        root.addView(TextView(ctx).apply {
            text = "Mobile Custom Folder Select செய்து Save செய்யுங்கள்:"
            textSize = 12.5f
            setTextColor(Color.parseColor("#33475B"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (4 * d).toInt()
                bottomMargin = (10 * d).toInt()
            }
        })

        var useCustom = !savedTreeUriStr.isNullOrBlank()
        val customLabel = savedTreeUriStr?.let {
            try {
                Uri.parse(it).lastPathSegment?.substringAfterLast(':') ?: "Custom Folder"
            } catch (_: Throwable) { "Custom Folder" }
        } ?: "No custom folder chosen yet"

        val optDefault = styleOptionRow(ctx, "🖼 Pictures / MyDreamWomen_Inpaint", "Default Android Gallery album", highlight = !useCustom)
        val optCustom = styleOptionRow(
            ctx,
            "📁 Mobile Custom Folder",
            customLabel,
            highlight = useCustom
        )
        val btnPickTree = Button(ctx).apply {
            text = "📂 Mobile Custom Folder Select…"
            isAllCaps = false
            textSize = 12.5f
            setTextColor(Color.parseColor("#4B56E8"))
            background = makePastelCard(ctx, "#F2FFFFFF", "#B3DCEEF5", 12f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (40 * d).toInt()).apply {
                bottomMargin = (12 * d).toInt()
            }
            setOnClickListener {
                dlg.dismiss()
                onPickCustomFolder()
            }
        }

        fun refreshHighlight() {
            optDefault.background = makePastelCard(ctx, if (!useCustom) "#E8ECFF" else "#F2FFFFFF", if (!useCustom) "#4B56E8" else "#B3DCEEF5", 14f)
            optCustom.background = makePastelCard(ctx, if (useCustom) "#E8ECFF" else "#F2FFFFFF", if (useCustom) "#4B56E8" else "#B3DCEEF5", 14f)
        }
        optDefault.setOnClickListener { useCustom = false; refreshHighlight() }
        optCustom.setOnClickListener {
            if (savedTreeUriStr.isNullOrBlank()) {
                dlg.dismiss()
                onPickCustomFolder()
            } else {
                useCustom = true
                refreshHighlight()
            }
        }

        root.addView(optDefault)
        root.addView(optCustom)
        root.addView(btnPickTree)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val btnCancel = Button(ctx).apply {
            text = "Cancel"
            isAllCaps = false
            setTextColor(Color.parseColor("#33475B"))
            background = makePastelCard(ctx, "#F2FFFFFF", "#B3DCEEF5", 12f)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (42 * d).toInt()).apply {
                marginEnd = (8 * d).toInt()
            }
            setOnClickListener { dlg.dismiss() }
        }
        val btnSave = Button(ctx).apply {
            text = "💾 Save"
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = makePastelGradientBtn(ctx, 12f)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f)
            setOnClickListener {
                dlg.dismiss()
                if (useCustom && !savedTreeUriStr.isNullOrBlank()) {
                    onSaveToCustomFolder(Uri.parse(savedTreeUriStr))
                } else {
                    onSaveToDefault()
                }
            }
        }
        btnRow.addView(btnCancel)
        btnRow.addView(btnSave)
        root.addView(btnRow)

        dlg.setView(root)
        dlg.show()
    }

    fun writeBitmapToTree(ctx: Context, treeUri: Uri, bmp: Bitmap, fileName: String): Uri {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val created = DocumentsContract.createDocument(ctx.contentResolver, parentUri, "image/png", fileName)
            ?: throw IllegalStateException("Couldn't create file in chosen folder")
        ctx.contentResolver.openOutputStream(created)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: throw IllegalStateException("Couldn't write to chosen folder")
        return created
    }
}
