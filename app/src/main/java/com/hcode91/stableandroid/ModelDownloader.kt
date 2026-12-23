package com.hcode91.stableandroid

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Resumable downloader with automatic Range-resume retries for every offline model/driver:
 *  - SD 1.5 Inpainting Checkpoints (.safetensors) including AbsoluteReality v1.8.1
 *  - LCM Speed LoRA (.safetensors), AnimateDiff Motion Module (.ckpt)
 *  - OpenPose ControlNet FP16 (.safetensors)
 *  - Real-ESRGAN x2+ GPU Upscaler (.pth)
 *  - Florence-2 Describe Models (.onnx)
 *  - SlimSAM Auto-Mask Segment Anything (.onnx)
 *  - BiRefNet Lite Background Remover (.onnx)
 *  - Face YuNet & Hand YOLOv8n Auto-Detailer (.onnx)
 *  - Mesa Turnip Custom Adreno GPU Driver (.zip)
 */
object ModelDownloader {

    data class Spec(
        val id: String,
        val title: String,
        val subtitle: String,
        val fileName: String,
        val repoPath: String,
        val approxBytes: Long,
        val folder: String = "models",
        val isSafetensors: Boolean = true,
        val directUrl: String? = null,
        val fallbackUrl: String? = null,
    )

    val checkpoints = listOf(
        Spec(
            id = "absreal181",
            title = "AbsoluteReality v1.8.1 Inpaint (SD 1.5)",
            subtitle = "Ultra-realistic skin, lighting & native inpainting · 3.97 GB",
            fileName = "AbsoluteReality_1.8.1_INPAINTING.inpainting.safetensors",
            repoPath = "Lykon/AbsoluteReality/resolve/main/AbsoluteReality_1.8.1_INPAINTING.inpainting.safetensors",
            approxBytes = 4_265_203_868L,
        ),
        Spec(
            id = "rv6",
            title = "Realistic Vision V6.0 Inpaint (FP16)",
            subtitle = "Best photorealistic & dress-to-undress / anatomy · 1.99 GB",
            fileName = "Realistic_Vision_V6.0_NV_B1_inpainting_fp16.safetensors",
            repoPath = "SG161222/Realistic_Vision_V6.0_B1_noVAE/resolve/main/Realistic_Vision_V6.0_NV_B1_inpainting_fp16.safetensors",
            approxBytes = 2_136_906_350L,
        ),
        Spec(
            id = "rv51",
            title = "Realistic Vision V5.1 Inpaint (FP16)",
            subtitle = "Natural skin tones & realistic proportions · 1.99 GB",
            fileName = "Realistic_Vision_V5.1_fp16-no-ema-inpainting.safetensors",
            repoPath = "SG161222/Realistic_Vision_V5.1_noVAE/resolve/main/Realistic_Vision_V5.1_fp16-no-ema-inpainting.safetensors",
            approxBytes = 2_132_679_782L,
        ),
        Spec(
            id = "delib6",
            title = "Deliberate v6 Inpaint",
            subtitle = "Uncensored realistic & creative edits · 1.99 GB",
            fileName = "Deliberate_v6-inpainting.safetensors",
            repoPath = "XpucT/Deliberate/resolve/main/Deliberate_v6-inpainting.safetensors",
            approxBytes = 2_132_679_782L,
        ),
    )

    val lcmLora = Spec(
        id = "lcm_lora",
        title = "LCM LoRA SD 1.5 (Speed 4-6 Steps)",
        subtitle = "3x-5x faster output generation · 128 MB",
        fileName = "lcm-lora-sdv1-5.safetensors",
        repoPath = "latent-consistency/lcm-lora-sdv1-5/resolve/main/pytorch_lora_weights.safetensors",
        approxBytes = 134_621_556L,
        folder = "loras",
    )

    val motionModule = Spec(
        id = "motion_v3",
        title = "AnimateDiff v3 Motion Module",
        subtitle = "Required for Video tab animations · 1.56 GB",
        fileName = "v3_sd15_mm.ckpt",
        repoPath = "guoyww/animatediff/resolve/main/v3_sd15_mm.ckpt",
        approxBytes = 1_673_262_583L,
        folder = "motion",
    )

    val openposeControlNet = Spec(
        id = "openpose_cn",
        title = "OpenPose ControlNet v1.1 (SD 1.5 FP16)",
        subtitle = "Exact body skeleton pose control · 689 MB",
        fileName = "control_v11p_sd15_openpose_fp16.safetensors",
        repoPath = "comfyanonymous/ControlNet-v1-1_fp16_safetensors/resolve/main/control_v11p_sd15_openpose_fp16.safetensors",
        approxBytes = 722_601_100L,
        folder = "controlnet",
        isSafetensors = true,
    )

    val esrganX2 = Spec(
        id = "esrgan_x2",
        title = "RealESRGAN x2+ Upscaler",
        subtitle = "Crisp 2x GPU image upscaling · 64 MB",
        fileName = "RealESRGAN_x2plus.pth",
        repoPath = "dtarnow/UPscaler/resolve/main/RealESRGAN_x2plus.pth",
        approxBytes = 67_061_725L,
        folder = "upscaler",
        isSafetensors = false,
        fallbackUrl = "https://github.com/xinntao/Real-ESRGAN/releases/download/v0.2.1/RealESRGAN_x2plus.pth",
    )

    val birefnetLite = Spec(
        id = "birefnet_lite",
        title = "BiRefNet Lite (RMBG 2.0 Quality)",
        subtitle = "Precision 1-tap background removal & subject mask · 109 MB",
        fileName = "birefnet_lite.onnx",
        repoPath = "onnx-community/BiRefNet_lite-ONNX/resolve/main/onnx/model_fp16.onnx",
        approxBytes = 114_538_221L,
        folder = "rmbg",
        isSafetensors = false,
    )

    val faceParser = Spec(
        id = "face_parser",
        title = "Hair & Face Parser (SegFormer Quantized ONNX)",
        subtitle = "Option 1 Hairstyle Try-On: Hair / Face / Cloth mask · 85 MB",
        fileName = "face_parsing_quantized.onnx",
        repoPath = "Xenova/face-parsing/resolve/main/onnx/model_quantized.onnx",
        approxBytes = 89_439_678L,
        folder = "hair",
        isSafetensors = false,
    )

    val lamaInpaint = Spec(
        id = "lama_inpaint",
        title = "LaMa Magic Eraser (ONNX)",
        subtitle = "Instant 1-3s no-prompt object removal · 198 MB",
        fileName = "lama_fp32.onnx",
        repoPath = "Carve/LaMa-ONNX/resolve/main/lama_fp32.onnx",
        approxBytes = 208_044_816L,
        folder = "lama",
        isSafetensors = false,
    )

    val samFiles = listOf(
        Spec(
            id = "sam_vision",
            title = "SlimSAM Image Encoder",
            subtitle = "Auto Tap Mask (1/2) · 8.5 MB",
            fileName = "vision_encoder.onnx",
            repoPath = "Xenova/slimsam-77-uniform/resolve/main/onnx/vision_encoder_quantized.onnx",
            approxBytes = 8_882_165L,
            folder = "sam",
            isSafetensors = false,
        ),
        Spec(
            id = "sam_decoder",
            title = "SlimSAM Mask Decoder",
            subtitle = "Auto Tap Mask (2/2) · 4.7 MB",
            fileName = "prompt_decoder.onnx",
            repoPath = "Xenova/slimsam-77-uniform/resolve/main/onnx/prompt_encoder_mask_decoder_quantized.onnx",
            approxBytes = 4_903_810L,
            folder = "sam",
            isSafetensors = false,
        ),
    )

    val detailerFiles = listOf(
        Spec(
            id = "face_yunet",
            title = "YuNet Face Detector",
            subtitle = "Face Auto-Fix (1/2) · 0.2 MB",
            fileName = "face_yunet.onnx",
            repoPath = "",
            approxBytes = 232_589L,
            folder = "detailer",
            isSafetensors = false,
            directUrl = "https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx",
        ),
        Spec(
            id = "hand_yolov8",
            title = "YOLOv8n Hand Detector",
            subtitle = "Hand Auto-Fix (2/2) · 11.7 MB",
            fileName = "hand_yolov8n.onnx",
            repoPath = "ManethLiyanage/asl-hand-detector-yolov8n/resolve/main/best.onnx",
            approxBytes = 12_265_716L,
            folder = "detailer",
            isSafetensors = false,
        ),
    )

    val describeFiles = listOf(
        Spec(
            id = "florence_vision",
            title = "Florence-2 Vision Encoder",
            subtitle = "Describe Image (1/4) · 89 MB",
            fileName = "vision_encoder.onnx",
            repoPath = "onnx-community/Florence-2-base-ft/resolve/main/onnx/vision_encoder_quantized.onnx",
            approxBytes = 93_746_540L,
            isSafetensors = false,
        ),
        Spec(
            id = "florence_embed",
            title = "Florence-2 Embed Tokens",
            subtitle = "Describe Image (2/4) · 38 MB",
            fileName = "embed_tokens.onnx",
            repoPath = "onnx-community/Florence-2-base-ft/resolve/main/onnx/embed_tokens_quantized.onnx",
            approxBytes = 39_390_433L,
            isSafetensors = false,
        ),
        Spec(
            id = "florence_enc",
            title = "Florence-2 Encoder",
            subtitle = "Describe Image (3/4) · 42 MB",
            fileName = "encoder_model.onnx",
            repoPath = "onnx-community/Florence-2-base-ft/resolve/main/onnx/encoder_model_quantized.onnx",
            approxBytes = 43_651_493L,
            isSafetensors = false,
        ),
        Spec(
            id = "florence_dec",
            title = "Florence-2 Decoder",
            subtitle = "Describe Image (4/4) · 93 MB",
            fileName = "decoder_model.onnx",
            repoPath = "onnx-community/Florence-2-base-ft/resolve/main/onnx/decoder_model_quantized.onnx",
            approxBytes = 97_760_937L,
            isSafetensors = false,
        ),
    )

    val turnipDriver = Spec(
        id = "turnip_r8",
        title = "Mesa Turnip Adreno GPU Driver (v26 R8)",
        subtitle = "Universal Vulkan driver for Adreno 6xx/7xx GPUs · 3.3 MB",
        fileName = "Turnip_v26.0.0_R8.zip",
        repoPath = "",
        approxBytes = 3_478_359L,
        isSafetensors = false,
        directUrl = "https://github.com/K11MCH1/AdrenoToolsDrivers/releases/download/v26.0.0-rc08/Turnip_v26.0.0_R8.zip",
    )

    @Volatile
    private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    fun targetFile(ctx: Context, spec: Spec, targetDir: File? = null): File {
        val dir = targetDir ?: ModelStore.dir(ctx, spec.folder)
        return File(dir, spec.fileName)
    }

    fun partFile(ctx: Context, spec: Spec, targetDir: File? = null): File {
        val dir = targetDir ?: ModelStore.dir(ctx, spec.folder)
        return File(dir, "${spec.fileName}.part")
    }

    fun isDownloaded(ctx: Context, spec: Spec, targetDir: File? = null): Boolean {
        val f = targetFile(ctx, spec, targetDir)
        if (!f.exists()) return false
        val minExpected = (spec.approxBytes * 85L) / 100L
        if (f.length() < minExpected) return false
        return !spec.isSafetensors || ModelStore.checkFile(f) == null
    }

    fun partBytes(ctx: Context, spec: Spec, targetDir: File? = null): Long {
        val p = partFile(ctx, spec, targetDir)
        return if (p.exists()) p.length() else 0L
    }

    fun describeDownloadedCount(ctx: Context): Int {
        val dir = File(ctx.filesDir, "describe")
        return describeFiles.count { isDownloaded(ctx, it, dir) }
    }

    fun samInstalled(ctx: Context): Boolean {
        val dir = File(ctx.filesDir, "sam")
        return samFiles.all { isDownloaded(ctx, it, dir) }
    }

    fun detailerInstalled(ctx: Context): Boolean {
        val dir = File(ctx.filesDir, "detailer")
        return detailerFiles.all { isDownloaded(ctx, it, dir) }
    }

    fun downloadSpec(
        ctx: Context,
        spec: Spec,
        useMirror: Boolean,
        targetDir: File? = null,
        clearOtherInDir: Boolean = false,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File {
        cancelled = false
        val dir = targetDir ?: ModelStore.dir(ctx, spec.folder)
        dir.mkdirs()
        val dest = File(dir, spec.fileName)
        if (isDownloaded(ctx, spec, dir)) {
            onProgress(dest.length(), dest.length())
            return dest
        }

        val part = File(dir, "${spec.fileName}.part")
        val initialExisting = if (part.exists()) part.length() else 0L
        val needed = (spec.approxBytes - initialExisting).coerceAtLeast(0L) + 200L * 1024 * 1024
        val avail = StatFs(dir.path).availableBytes
        if (avail < needed) {
            throw IllegalStateException(
                "Not enough free storage (needs ${ModelStore.gb(needed)}, ${ModelStore.gb(avail)} free)"
            )
        }

        val candidates = buildList {
            if (spec.directUrl != null) {
                add(spec.directUrl)
            } else {
                val primaryHost = if (useMirror) "https://hf-mirror.com/" else "https://huggingface.co/"
                val backupHost = if (useMirror) "https://huggingface.co/" else "https://hf-mirror.com/"
                add(primaryHost + spec.repoPath)
                add(backupHost + spec.repoPath)
            }
            spec.fallbackUrl?.let { add(it) }
        }

        onProgress(initialExisting, spec.approxBytes)
        var lastErr: Throwable? = null
        for (urlStr in candidates) {
            for (attempt in 1..2) {
                if (cancelled) throw InterruptedException("Download cancelled (progress saved)")
                try {
                    downloadAttempt(urlStr, part, dest, spec, clearOtherInDir, dir, forceClose = attempt > 1, onProgress = onProgress)
                    return dest
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Throwable) {
                    lastErr = e
                    if (attempt < 2 && e is IOException) {
                        try { Thread.sleep(1200L) } catch (_: InterruptedException) {
                            throw InterruptedException("Download cancelled (progress saved)")
                        }
                    }
                }
            }
        }
        throw IllegalStateException("Download failed: ${lastErr?.message ?: "Connection error"}", lastErr)
    }

    private fun downloadAttempt(
        urlStr: String,
        part: File,
        dest: File,
        spec: Spec,
        clearOtherInDir: Boolean,
        dir: File,
        forceClose: Boolean,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ) {
        var existing = if (part.exists()) part.length() else 0L
        val conn = openWithRedirects(urlStr, existing, forceClose)
        try {
            val code = conn.responseCode
            val append: Boolean
            val total: Long
            when (code) {
                HttpURLConnection.HTTP_PARTIAL -> {
                    append = true
                    val cr = conn.getHeaderField("Content-Range")
                    val rangeTotal = cr?.substringAfterLast('/')?.toLongOrNull() ?: -1L
                    val cl = conn.contentLengthLong
                    total = when {
                        rangeTotal > 0 -> rangeTotal
                        cl > 0 -> existing + cl
                        else -> spec.approxBytes
                    }
                }
                HttpURLConnection.HTTP_OK -> {
                    append = false
                    existing = 0L
                    val cl = conn.contentLengthLong
                    total = if (cl > 0) cl else spec.approxBytes
                }
                416 -> {
                    conn.disconnect()
                    part.delete()
                    downloadFresh(urlStr, part, dest, spec, clearOtherInDir, dir, onProgress)
                    return
                }
                else -> throw IllegalStateException("Server returned HTTP $code")
            }
            streamToPart(conn, part, existing, total, append, onProgress)
        } finally {
            conn.disconnect()
        }
        finalizeFile(part, dest, spec, clearOtherInDir, dir)
    }

    fun downloadDescribeBundle(
        ctx: Context,
        useMirror: Boolean,
        onProgress: (index: Int, totalFiles: Int, title: String, downloaded: Long, total: Long) -> Unit,
    ) = downloadBundle(File(ctx.filesDir, "describe"), describeFiles, ctx, useMirror, onProgress)

    fun downloadSamBundle(
        ctx: Context,
        useMirror: Boolean,
        onProgress: (index: Int, totalFiles: Int, title: String, downloaded: Long, total: Long) -> Unit,
    ) = downloadBundle(File(ctx.filesDir, "sam"), samFiles, ctx, useMirror, onProgress)

    fun downloadDetailerBundle(
        ctx: Context,
        useMirror: Boolean,
        onProgress: (index: Int, totalFiles: Int, title: String, downloaded: Long, total: Long) -> Unit,
    ) = downloadBundle(File(ctx.filesDir, "detailer"), detailerFiles, ctx, useMirror, onProgress)

    private fun downloadBundle(
        dir: File,
        specs: List<Spec>,
        ctx: Context,
        useMirror: Boolean,
        onProgress: (index: Int, totalFiles: Int, title: String, downloaded: Long, total: Long) -> Unit,
    ) {
        cancelled = false
        dir.mkdirs()
        specs.forEachIndexed { idx, spec ->
            if (cancelled) throw InterruptedException("Download cancelled")
            onProgress(idx + 1, specs.size, spec.title, partBytes(ctx, spec, dir), spec.approxBytes)
            downloadSpec(ctx, spec, useMirror, targetDir = dir, clearOtherInDir = false) { d, t ->
                onProgress(idx + 1, specs.size, spec.title, d, t)
            }
        }
    }

    private fun downloadFresh(
        urlStr: String,
        part: File,
        dest: File,
        spec: Spec,
        clearOtherInDir: Boolean,
        dir: File,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File {
        val conn = openWithRedirects(urlStr, 0L, forceClose = true)
        try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IllegalStateException("Server returned HTTP $code")
            val cl = conn.contentLengthLong
            val total = if (cl > 0) cl else spec.approxBytes
            streamToPart(conn, part, 0L, total, false, onProgress)
        } finally {
            conn.disconnect()
        }
        finalizeFile(part, dest, spec, clearOtherInDir, dir)
        return dest
    }

    private fun finalizeFile(part: File, dest: File, spec: Spec, clearOtherInDir: Boolean, dir: File) {
        if (spec.isSafetensors) {
            val err = ModelStore.checkFile(part)
            if (err != null) {
                part.delete()
                throw IllegalStateException("Downloaded file check failed: $err")
            }
        } else if (part.length() < 100_000L) {
            part.delete()
            throw IllegalStateException("Downloaded file is too small (${part.length()} bytes)")
        }
        if (clearOtherInDir) {
            dir.listFiles()?.forEach { if (it != dest && it != part) it.delete() }
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            throw IllegalStateException("Could not save ${spec.fileName}")
        }
    }

    private fun streamToPart(
        conn: HttpURLConnection,
        part: File,
        startOffset: Long,
        total: Long,
        append: Boolean,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ) {
        var downloaded = startOffset
        var lastReport = 0L
        onProgress(downloaded, total)
        conn.inputStream.use { input ->
            FileOutputStream(part, append).use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    if (cancelled) throw InterruptedException("Download cancelled (progress saved)")
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    downloaded += n
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 350L) {
                        lastReport = now
                        onProgress(downloaded, total)
                    }
                }
                out.flush()
            }
        }
        onProgress(downloaded, total)
    }

    private fun openWithRedirects(initialUrl: String, rangeOffset: Long, forceClose: Boolean = false): HttpURLConnection {
        var current = initialUrl
        for (hop in 0 until 8) {
            val url = URL(current)
            val c = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "InpaintSD-Android/1.0")
                if (forceClose) setRequestProperty("Connection", "close")
                if (rangeOffset > 0L) setRequestProperty("Range", "bytes=$rangeOffset-")
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing Location")
                current = URL(url, loc).toString()
                continue
            }
            return c
        }
        throw IllegalStateException("Too many redirects")
    }
}
