package com.hcode91.stableandroid

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

/**
 * Manages mobile file uploads, Replace/Delete, and 1-tap Folder Auto-Import
 * for .onnx models, .bin / .ncnn.param + .ncnn.bin files, and SD weights (.safetensors/.ckpt/.gguf/.pth).
 */
object InpaintModelImportManager {

    enum class Slot(
        val id: String,
        val label: String,
        val folder: String,
        val targetFileName: String,
        val useInternalFilesDir: Boolean,
        val hint: String,
    ) {
        SAM_VISION(
            "sam_vision",
            "SlimSAM Image Encoder (.onnx)",
            "sam",
            "vision_encoder.onnx",
            true,
            "Auto Tap Mask encoder (vision_encoder*.onnx)"
        ),
        SAM_DECODER(
            "sam_decoder",
            "SlimSAM Mask Decoder (.onnx)",
            "sam",
            "prompt_decoder.onnx",
            true,
            "Auto Tap Mask decoder (prompt_*decoder*.onnx)"
        ),
        RMBG_BIREFNET(
            "birefnet_lite",
            "BiRefNet Lite Remove BG (.onnx)",
            "rmbg",
            "birefnet_lite.onnx",
            false,
            "Remove BG model (birefnet / rmbg / model_fp16.onnx)"
        ),
        DETAIL_YUNET(
            "face_yunet",
            "YuNet Face Detector (.onnx)",
            "detailer",
            "face_yunet.onnx",
            true,
            "Face Auto-Fix detector (face_yunet / yunet*.onnx)"
        ),
        DETAIL_HAND(
            "hand_yolov8",
            "YOLOv8n Hand Detector (.onnx)",
            "detailer",
            "hand_yolov8n.onnx",
            true,
            "Hand Auto-Fix detector (hand_yolov8n / yolov8*.onnx)"
        ),
        FLORENCE_VISION(
            "florence_vision",
            "Florence-2 Vision Encoder (.onnx)",
            "describe",
            "vision_encoder.onnx",
            true,
            "Describe photo (vision_encoder*.onnx > 30MB)"
        ),
        FLORENCE_EMBED(
            "florence_embed",
            "Florence-2 Embed Tokens (.onnx)",
            "describe",
            "embed_tokens.onnx",
            true,
            "Describe photo (embed_tokens*.onnx)"
        ),
        FLORENCE_ENC(
            "florence_enc",
            "Florence-2 Text Encoder (.onnx)",
            "describe",
            "encoder_model.onnx",
            true,
            "Describe photo (encoder_model*.onnx)"
        ),
        FLORENCE_DEC(
            "florence_dec",
            "Florence-2 Decoder (.onnx)",
            "describe",
            "decoder_model.onnx",
            true,
            "Describe photo (decoder_model*.onnx)"
        ),
    }

    data class SlotStatus(
        val slot: Slot,
        val file: File,
        val exists: Boolean,
        val bytes: Long,
        val summary: String,
    )

    data class LocalExtraFile(
        val file: File,
        val category: String,
        val bytes: Long,
    )

    data class ImportResult(
        val importedOnnx: List<String> = emptyList(),
        val importedWeights: List<String> = emptyList(),
        val importedNcnn: List<String> = emptyList(),
        val skipped: List<String> = emptyList(),
        val errors: List<String> = emptyList(),
    ) {
        val totalImported: Int get() = importedOnnx.size + importedWeights.size + importedNcnn.size
        fun summary(): String = buildString {
            if (importedOnnx.isNotEmpty()) append("ONNX (${importedOnnx.size}): ${importedOnnx.joinToString(", ")}\n")
            if (importedWeights.isNotEmpty()) append("SD Weights (${importedWeights.size}): ${importedWeights.joinToString(", ")}\n")
            if (importedNcnn.isNotEmpty()) append("NCNN/Bin (${importedNcnn.size}): ${importedNcnn.joinToString(", ")}\n")
            if (skipped.isNotEmpty()) append("Skipped (${skipped.size}): ${skipped.take(5).joinToString(", ")}\n")
            if (errors.isNotEmpty()) append("Errors (${errors.size}): ${errors.take(3).joinToString("; ")}")
            if (isEmpty()) append("No supported model files (.onnx, .bin, .ncnn.param/.ncnn.bin, .safetensors, .pth) found.")
        }.trim()
    }

    fun slotDir(ctx: Context, slot: Slot): File =
        if (slot.useInternalFilesDir) File(ctx.filesDir, slot.folder).apply { mkdirs() }
        else ModelStore.dir(ctx, slot.folder)

    fun slotFile(ctx: Context, slot: Slot): File =
        File(slotDir(ctx, slot), slot.targetFileName)

    fun ncnnDir(ctx: Context): File = ModelStore.dir(ctx, "ncnn")

    fun inspectOnnxSummary(file: File): String {
        if (!file.exists() || file.length() < 64) return ""
        // Only run OrtSession metadata probe on files <= 180 MB to stay memory safe
        if (file.length() > 180L * 1024 * 1024) return "ONNX (${file.length() / (1024 * 1024)} MB)"
        return try {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions()
            env.createSession(file.absolutePath, opts).use { sess ->
                val ins = sess.inputInfo.entries.joinToString(", ") { (n, info) ->
                    val shape = (info.info as? TensorInfo)?.shape?.joinToString("x") ?: "?"
                    "$n[$shape]"
                }
                val outs = sess.outputInfo.keys.joinToString(", ")
                "in: ${ins.take(48)} -> out: ${outs.take(32)}"
            }
        } catch (t: Throwable) {
            "ONNX ready"
        }
    }

    fun listSlotStatuses(ctx: Context): List<SlotStatus> = Slot.values().map { s ->
        val f = slotFile(ctx, s)
        val ok = f.exists() && f.length() > 1024L
        val sum = if (ok) "${f.length() / 1024L} KB" else "Not set"
        SlotStatus(s, f, ok, if (ok) f.length() else 0L, sum)
    }

    fun listLocalNcnnFiles(ctx: Context): List<LocalExtraFile> {
        val dir = ncnnDir(ctx)
        return dir.listFiles()?.filter {
            it.isFile && (it.name.endsWith(".bin", true) || it.name.endsWith(".param", true))
        }?.sortedBy { it.name.lowercase() }?.map {
            val cat = when {
                it.name.endsWith(".ncnn.param", true) || it.name.endsWith(".param", true) -> "NCNN Param"
                it.name.endsWith(".ncnn.bin", true) -> "NCNN Bin"
                else -> "Binary (.bin)"
            }
            LocalExtraFile(it, cat, it.length())
        } ?: emptyList()
    }

    private fun queryUriMeta(ctx: Context, uri: Uri): Pair<String, Long> {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getString(0) ?: "model.bin"
                val sz = if (!c.isNull(1)) c.getLong(1) else -1L
                return n to sz
            }
        }
        return (uri.lastPathSegment?.substringAfterLast('/') ?: "model.bin") to -1L
    }

    private fun copyUriToFile(ctx: Context, uri: Uri, dest: File) {
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, "${dest.name}.part")
        try {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(1024 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
            } ?: throw IllegalStateException("Cannot open file")
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) throw IllegalStateException("Cannot save to ${dest.name}")
        } catch (t: Throwable) {
            part.delete()
            throw t
        }
    }

    fun importOnnxToSlot(ctx: Context, uri: Uri, slot: Slot): File {
        val dest = slotFile(ctx, slot)
        copyUriToFile(ctx, uri, dest)
        // Quick validity check: must be > 1KB
        if (dest.length() < 1024L) {
            dest.delete()
            throw IllegalStateException("File too small / invalid ONNX")
        }
        return dest
    }

    fun deleteSlot(ctx: Context, slot: Slot): Boolean {
        val f = slotFile(ctx, slot)
        return if (f.exists()) f.delete() else false
    }

    fun importNcnnOrBin(ctx: Context, uri: Uri, overrideName: String? = null): File {
        val (rawName, _) = queryUriMeta(ctx, uri)
        val clean = (overrideName ?: rawName).replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val dest = File(ncnnDir(ctx), clean)
        copyUriToFile(ctx, uri, dest)
        return dest
    }

    fun detectOnnxSlotByName(fileName: String, sizeBytes: Long): Slot? {
        val low = fileName.lowercase()
        return when {
            "birefnet" in low || "rmbg" in low || low == "model_fp16.onnx" -> Slot.RMBG_BIREFNET
            "yunet" in low -> Slot.DETAIL_YUNET
            "hand" in low || "yolov8" in low -> Slot.DETAIL_HAND
            "prompt" in low || "mask_decoder" in low || low == "prompt_decoder.onnx" -> Slot.SAM_DECODER
            "slimsam" in low || ("vision_encoder" in low && (sizeBytes in 1L..30_000_000L || "quantized" in low)) -> Slot.SAM_VISION
            "embed_tokens" in low -> Slot.FLORENCE_EMBED
            "encoder_model" in low -> Slot.FLORENCE_ENC
            "decoder_model" in low -> Slot.FLORENCE_DEC
            "vision_encoder" in low || "florence" in low -> Slot.FLORENCE_VISION
            else -> null
        }
    }

    private fun isSupportedImportName(name: String): Boolean {
        val l = name.lowercase()
        return l.endsWith(".onnx") ||
            l.endsWith(".bin") ||
            l.endsWith(".ncnn.param") ||
            l.endsWith(".ncnn.bin") ||
            l.endsWith(".param") ||
            l.endsWith(".safetensors") ||
            l.endsWith(".ckpt") ||
            l.endsWith(".gguf") ||
            l.endsWith(".pth")
    }

    /**
     * Recursively scans a mobile folder (SAF tree URI) and imports all .onnx, .bin,
     * .ncnn.param+.ncnn.bin, and SD weight files (.safetensors/.ckpt/.gguf/.pth).
     */
    fun autoImportFolder(ctx: Context, treeUri: Uri): ImportResult {
        val onnxList = mutableListOf<String>()
        val weightList = mutableListOf<String>()
        val ncnnList = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val errors = mutableListOf<String>()

        data class FoundDoc(val uri: Uri, val name: String, val size: Long)
        val found = mutableListOf<FoundDoc>()

        fun walk(docId: String, depth: Int) {
            if (depth > 4) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            ctx.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val childId = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    val size = if (c.isNull(3)) -1L else c.getLong(3)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walk(childId, depth + 1)
                    } else if (isSupportedImportName(name)) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        found += FoundDoc(docUri, name, size)
                    }
                }
            }
        }

        try {
            walk(DocumentsContract.getTreeDocumentId(treeUri), 0)
        } catch (t: Throwable) {
            errors += "Folder read error: ${t.message}"
            return ImportResult(errors = errors)
        }

        for (doc in found) {
            val l = doc.name.lowercase()
            try {
                when {
                    l.endsWith(".onnx") -> {
                        val slot = detectOnnxSlotByName(doc.name, doc.size)
                        if (slot != null) {
                            importOnnxToSlot(ctx, doc.uri, slot)
                            onnxList += "${doc.name} -> ${slot.folder}/${slot.targetFileName}"
                        } else {
                            // Store unrecognized .onnx into detailer/custom_onnx or skipped note
                            val dest = File(ModelStore.dir(ctx, "onnx_custom"), doc.name.replace(Regex("[^A-Za-z0-9._ -]"), "_"))
                            copyUriToFile(ctx, doc.uri, dest)
                            onnxList += "${doc.name} -> onnx_custom/"
                        }
                    }
                    l.endsWith(".bin") || l.endsWith(".ncnn.param") || l.endsWith(".ncnn.bin") || l.endsWith(".param") -> {
                        importNcnnOrBin(ctx, doc.uri, doc.name)
                        ncnnList += doc.name
                    }
                    l.endsWith(".pth") -> {
                        val dest = File(ModelStore.dir(ctx, "upscaler"), ModelDownloader.esrganX2.fileName)
                        copyUriToFile(ctx, doc.uri, dest)
                        weightList += "${doc.name} -> upscaler"
                    }
                    l.endsWith(".safetensors") || l.endsWith(".ckpt") || l.endsWith(".gguf") -> {
                        val folder = when {
                            "openpose" in l || "control_" in l -> "controlnet"
                            "lora" in l || "lcm" in l -> "loras"
                            "motion" in l || "_mm" in l || "animatediff" in l -> "motion"
                            else -> "models"
                        }
                        val clean = doc.name.replace(Regex("[^A-Za-z0-9._ -]"), "_")
                        val dest = File(ModelStore.dir(ctx, folder), clean)
                        copyUriToFile(ctx, doc.uri, dest)
                        weightList += "$clean -> $folder/"
                    }
                    else -> skipped += doc.name
                }
            } catch (t: Throwable) {
                errors += "${doc.name}: ${t.message}"
            }
        }
        return ImportResult(onnxList, weightList, ncnnList, skipped, errors)
    }
}
