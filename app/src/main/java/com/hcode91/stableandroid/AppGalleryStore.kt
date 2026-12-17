package com.hcode91.stableandroid

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class AppGalleryItem(
    val id: String,
    val filePath: String,
    val prompt: String,
    val modeName: String,
    val width: Int,
    val height: Int,
    val seed: Long,
    val createdAtMillis: Long,
    val isFavorite: Boolean = false,
    val cloudinaryUrl: String? = null,
) {
    fun formattedTimestamp(): String {
        val sdf = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
        return sdf.format(Date(createdAtMillis))
    }
}

/**
 * Stores generated outputs strictly inside app-private storage (like Dream Diffusion GalleryRepository),
 * never writing to the phone's public MediaStore gallery automatically.
 */
class AppGalleryStore(private val context: Context) {

    private val galleryDir: File = File(context.filesDir, "app_gallery").apply {
        if (!exists()) mkdirs()
    }
    private val indexFile: File = File(galleryDir, "gallery_index.json")

    @Synchronized
    fun loadAll(): List<AppGalleryItem> {
        migrateLegacyRecentIfNeeded()
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText())
            val list = mutableListOf<AppGalleryItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val path = o.optString("filePath")
                if (path.isNotBlank() && File(path).exists()) {
                    list += AppGalleryItem(
                        id = o.optString("id"),
                        filePath = path,
                        prompt = o.optString("prompt"),
                        modeName = o.optString("modeName", "Inpaint"),
                        width = o.optInt("width", 512),
                        height = o.optInt("height", 512),
                        seed = o.optLong("seed", -1L),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                        isFavorite = o.optBoolean("isFavorite", false),
                        cloudinaryUrl = o.optString("cloudinaryUrl").takeIf { it.isNotBlank() },
                    )
                }
            }
            list.sortedByDescending { it.createdAtMillis }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    @Synchronized
    fun saveGenerated(
        bitmap: Bitmap,
        prompt: String,
        modeName: String,
        seed: Long,
    ): AppGalleryItem {
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        val ts = System.currentTimeMillis()
        val file = File(galleryDir, "inpaint_${ts}_$id.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)
        }
        val item = AppGalleryItem(
            id = id,
            filePath = file.absolutePath,
            prompt = prompt.take(400),
            modeName = modeName,
            width = bitmap.width,
            height = bitmap.height,
            seed = seed,
            createdAtMillis = ts,
            isFavorite = false,
            cloudinaryUrl = null,
        )
        val current = loadAll().toMutableList()
        current.add(0, item)
        persist(current)
        return item
    }

    @Synchronized
    fun toggleFavorite(id: String): List<AppGalleryItem> {
        val updated = loadAll().map {
            if (it.id == id) it.copy(isFavorite = !it.isFavorite) else it
        }
        persist(updated)
        return updated
    }

    @Synchronized
    fun updateCloudinaryUrl(id: String, url: String): List<AppGalleryItem> {
        val updated = loadAll().map {
            if (it.id == id) it.copy(cloudinaryUrl = url) else it
        }
        persist(updated)
        return updated
    }

    @Synchronized
    fun delete(id: String): List<AppGalleryItem> {
        val current = loadAll()
        current.firstOrNull { it.id == id }?.let {
            try { File(it.filePath).delete() } catch (_: Throwable) { }
        }
        val updated = current.filterNot { it.id == id }
        persist(updated)
        return updated
    }

    private fun migrateLegacyRecentIfNeeded() {
        if (indexFile.exists()) return
        val legacyDir = File(context.filesDir, "recent_inpaints")
        val legacyIdx = File(legacyDir, "index.json")
        if (!legacyIdx.exists()) return
        try {
            val arr = JSONArray(legacyIdx.readText())
            val imported = mutableListOf<AppGalleryItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val fileName = o.optString("fileName")
                val srcFile = File(legacyDir, fileName)
                if (fileName.isBlank() || !srcFile.exists()) continue
                val id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(12) }
                val dstFile = File(galleryDir, fileName)
                srcFile.copyTo(dstFile, overwrite = true)
                imported += AppGalleryItem(
                    id = id,
                    filePath = dstFile.absolutePath,
                    prompt = o.optString("prompt", ""),
                    modeName = o.optString("modeName", "Inpaint"),
                    width = 512,
                    height = 512,
                    seed = o.optLong("seed", -1L),
                    createdAtMillis = o.optLong("timestampMs", System.currentTimeMillis()),
                    isFavorite = false,
                    cloudinaryUrl = null,
                )
            }
            if (imported.isNotEmpty()) persist(imported)
        } catch (_: Throwable) {
        }
    }

    private fun persist(items: List<AppGalleryItem>) {
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(
                JSONObject().apply {
                    put("id", it.id)
                    put("filePath", it.filePath)
                    put("prompt", it.prompt)
                    put("modeName", it.modeName)
                    put("width", it.width)
                    put("height", it.height)
                    put("seed", it.seed)
                    put("createdAtMillis", it.createdAtMillis)
                    put("isFavorite", it.isFavorite)
                    put("cloudinaryUrl", it.cloudinaryUrl ?: "")
                }
            )
        }
        indexFile.writeText(arr.toString())
    }
}
