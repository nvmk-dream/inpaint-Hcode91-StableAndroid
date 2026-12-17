package com.hcode91.stableandroid

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Build
import android.os.StatFs
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Dual-engine QNN Hexagon NPU + MNN CPU runner powered by `xororz/local-dream` (`libstable_diffusion_core.so`).
 * Downloads single self-contained `.zip` packages (CLIP + UNet + VAE encoder/decoder) and runs
 * mask-based inpainting on Snapdragon Hexagon NPU (including Honor X9c SM6450 via `_min.zip`) on port 8083.
 */
object LocalDreamNpuEngine {

    private const val EXECUTABLE_NAME = "libstable_diffusion_core.so"
    private const val RUNTIME_DIR_NAME = "qnn_runtime_libs"
    private const val PORT = 8083
    private const val BASE_URL = "http://127.0.0.1:$PORT"
    private const val HF_QNN = "https://huggingface.co/xororz/sd-qnn/resolve/main"
    private const val HF_QNN_MIRROR = "https://hf-mirror.com/xororz/sd-qnn/resolve/main"
    private const val HF_MNN = "https://huggingface.co/xororz/sd-mnn/resolve/main"
    private const val HF_MNN_MIRROR = "https://hf-mirror.com/xororz/sd-mnn/resolve/main"

    data class NpuModelSpec(
        val id: String,
        val title: String,
        val subtitle: String,
        val zipName: String,
        val relPath: String,
        val approxBytes: Long,
        val isNpu: Boolean,
        val defaultSteps: Int,
        val defaultCfg: Float,
        val defaultScheduler: String = "dpm",
    )

    private val lock = Any()
    private val logLock = Any()
    private val logs = ArrayDeque<String>(120)

    @Volatile private var serverProcess: Process? = null
    @Volatile private var activeSignature: String? = null
    @Volatile private var activeConn: HttpURLConnection? = null
    @Volatile private var cancelRequested = false
    @Volatile private var downloadCancelled = false
    @Volatile var lastError: String = ""
        private set

    fun getSocModel(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.trim().ifBlank { Build.HARDWARE } else Build.HARDWARE

    fun getChipsetSuffix(socRaw: String = getSocModel()): String? {
        val soc = socRaw.trim().uppercase()
        val exact = mapOf(
            "SM8475" to "8gen1",
            "SM8450" to "8gen1",
            "SM8550" to "8gen2",
            "SM8550P" to "8gen2",
            "QCS8550" to "8gen2",
            "QCM8550" to "8gen2",
            "SM8650" to "8gen2",
            "SM8650P" to "8gen2",
            "SM8750" to "8gen2",
            "SM8750P" to "8gen2",
            "SM8850" to "8gen2",
            "SM8850P" to "8gen2",
            "SM8735" to "8gen2",
            "SM8845" to "8gen2",
        )
        exact[soc]?.let { return it }
        if (soc.startsWith("SM") || soc.contains("QCS") || soc.contains("QCM")) return "min"
        return null
    }

    fun isNpuSupported(): Boolean = getChipsetSuffix() != null

    fun isBinaryBundled(ctx: Context): Boolean =
        File(ctx.applicationInfo.nativeLibraryDir, EXECUTABLE_NAME).exists()

    fun getDeviceRamGb(ctx: Context): Pair<Double, Double> {
        return try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val total = mi.totalMem / 1_073_741_824.0
            val avail = mi.availMem / 1_073_741_824.0
            total to avail
        } catch (_: Throwable) {
            0.0 to 0.0
        }
    }

    fun getDeviceSummary(ctx: Context): String {
        val soc = getSocModel()
        val suffix = getChipsetSuffix(soc)
        val (totalRam, availRam) = getDeviceRamGb(ctx)
        val ramStr = if (totalRam > 0.1) "${"%.1f".format(totalRam)} GB RAM (${"%.1f".format(availRam)} GB free)" else "RAM unknown"
        val chipStr = if (suffix != null) "Qualcomm $soc · Hexagon NPU ($suffix)" else "$soc · ARM64 CPU"
        return "${Build.MANUFACTURER} ${Build.MODEL} · $chipStr · $ramStr"
    }

    fun catalog(): List<NpuModelSpec> {
        val suffix = getChipsetSuffix() ?: "min"
        return listOf(
            NpuModelSpec(
                id = "rv_hyper_npu",
                title = "RealisticVision Hyper NPU (.zip)",
                subtitle = "⚡ Fast 10-step NPU ($suffix) · Raw DSLR photoreal · ~959 MB",
                zipName = "RealisticVisionHyper_qnn2.28_$suffix.zip",
                relPath = "RealisticVisionHyper_qnn2.28_$suffix.zip",
                approxBytes = 1_005_957_458L,
                isNpu = true,
                defaultSteps = 10,
                defaultCfg = 2.0f,
            ),
            NpuModelSpec(
                id = "abs_reality_npu",
                title = "AbsoluteReality NPU (.zip)",
                subtitle = "⚡ Hexagon NPU ($suffix) · Natural skin & lighting · ~947 MB",
                zipName = "AbsoluteReality_qnn2.28_$suffix.zip",
                relPath = "AbsoluteReality_qnn2.28_$suffix.zip",
                approxBytes = 993_451_663L,
                isNpu = true,
                defaultSteps = 20,
                defaultCfg = 5.0f,
            ),
            NpuModelSpec(
                id = "realisian_v6_npu",
                title = "Realisian V6 NPU (.zip)",
                subtitle = "⚡ Hexagon NPU ($suffix) · Candid photo realism · ~1.09 GB",
                zipName = "RealisianV6_qnn2.28_$suffix.zip",
                relPath = "RealisianV6_qnn2.28_$suffix.zip",
                approxBytes = 1_166_389_677L,
                isNpu = true,
                defaultSteps = 20,
                defaultCfg = 5.0f,
            ),
            NpuModelSpec(
                id = "abs_reality_mnn",
                title = "AbsoluteReality MNN CPU (.zip)",
                subtitle = "Universal ARM64 CPU fallback (non-Snapdragon) · ~1.1 GB",
                zipName = "AbsoluteReality.zip",
                relPath = "AbsoluteReality.zip",
                approxBytes = 1_180_000_000L,
                isNpu = false,
                defaultSteps = 16,
                defaultCfg = 5.0f,
            ),
        )
    }

    private fun rootDir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "npu_models").apply { mkdirs() }

    fun modelDir(ctx: Context, spec: NpuModelSpec): File = File(rootDir(ctx), spec.id)

    fun zipFile(ctx: Context, spec: NpuModelSpec): File = File(rootDir(ctx), spec.zipName)

    fun partFile(ctx: Context, spec: NpuModelSpec): File = File(rootDir(ctx), "${spec.zipName}.part")

    fun partBytes(ctx: Context, spec: NpuModelSpec): Long =
        partFile(ctx, spec).let { if (it.exists()) it.length() else 0L }

    fun missingRequiredFiles(ctx: Context, spec: NpuModelSpec): List<String> {
        val dir = modelDir(ctx, spec)
        if (!dir.isDirectory) return listOf("model folder")
        val missing = mutableListOf<String>()
        val ext = if (spec.isNpu) ".bin" else ".mnn"
        val hasClip = listOf("clip_v2.mnn", "clip.mnn", "clip_v2.bin", "clip.bin").any {
            File(dir, it).let { f -> f.isFile && f.length() > 1024L }
        }
        if (!hasClip) missing += "clip_v2.mnn"
        val hasTok = File(dir, "tokenizer.json").let { it.isFile && it.length() > 1024L }
        if (!hasTok) missing += "tokenizer.json"
        val hasPosEmb = File(dir, "pos_emb.bin").let { it.isFile && it.length() > 1024L }
        if (!hasPosEmb) missing += "pos_emb.bin"
        val hasTokEmb = File(dir, "token_emb.bin").let { it.isFile && it.length() > 1024L }
        if (!hasTokEmb) missing += "token_emb.bin"
        val hasUnet = File(dir, "unet$ext").let { it.isFile && it.length() > 1024L }
        if (!hasUnet) missing += "unet$ext"
        val hasDec = File(dir, "vae_decoder$ext").let { it.isFile && it.length() > 1024L }
        if (!hasDec) missing += "vae_decoder$ext"
        return missing
    }

    fun isInstalled(ctx: Context, spec: NpuModelSpec): Boolean =
        missingRequiredFiles(ctx, spec).isEmpty()

    fun firstInstalledSpec(ctx: Context): NpuModelSpec? =
        catalog().firstOrNull { isInstalled(ctx, it) }

    fun findSpec(id: String): NpuModelSpec? = catalog().firstOrNull { it.id == id }

    fun cancelDownload() {
        downloadCancelled = true
    }

    fun deleteModel(ctx: Context, spec: NpuModelSpec): Boolean {
        synchronized(lock) {
            if (activeSignature?.startsWith(modelDir(ctx, spec).absolutePath) == true) {
                stopLocked()
            }
        }
        zipFile(ctx, spec).delete()
        partFile(ctx, spec).delete()
        return modelDir(ctx, spec).deleteRecursively()
    }

    fun downloadAndExtract(
        ctx: Context,
        spec: NpuModelSpec,
        useMirror: Boolean,
        onProgress: (stage: String, done: Long, total: Long) -> Unit,
    ): File {
        downloadCancelled = false
        val dir = modelDir(ctx, spec)
        if (isInstalled(ctx, spec)) return dir

        val zFile = zipFile(ctx, spec)
        val pFile = partFile(ctx, spec)
        val existing = if (pFile.exists()) pFile.length() else 0L
        val needed = (spec.approxBytes - existing).coerceAtLeast(0L) + 1_300L * 1024 * 1024
        val avail = StatFs(rootDir(ctx).path).availableBytes
        if (avail < needed) {
            throw IllegalStateException("Needs ${ModelStore.gb(needed)} free space for download + extract (${ModelStore.gb(avail)} free)")
        }

        val primaryBase = if (spec.isNpu) (if (useMirror) HF_QNN_MIRROR else HF_QNN) else (if (useMirror) HF_MNN_MIRROR else HF_MNN)
        val backupBase = if (spec.isNpu) (if (useMirror) HF_QNN else HF_QNN_MIRROR) else (if (useMirror) HF_MNN else HF_MNN_MIRROR)
        val urls = listOf("$primaryBase/${spec.relPath}", "$backupBase/${spec.relPath}")

        if (!zFile.exists() || zFile.length() < (spec.approxBytes * 85L) / 100L) {
            var lastErr: Throwable? = null
            var ok = false
            for (u in urls) {
                if (downloadCancelled) throw InterruptedException("Download cancelled (progress saved)")
                try {
                    downloadWithResume(u, pFile, zFile, spec.approxBytes) { done, tot ->
                        onProgress("Downloading ${spec.title}", done, tot)
                    }
                    ok = true
                    break
                } catch (e: InterruptedException) {
                    throw e
                } catch (t: Throwable) {
                    lastErr = t
                }
            }
            if (!ok) throw IllegalStateException("NPU .zip download failed: ${lastErr?.message}", lastErr)
        }

        onProgress("Extracting NPU package… 0%", 0L, 100L)
        extractZipFlattened(zFile, dir) { pct ->
            onProgress("Extracting NPU package… $pct%", pct.toLong(), 100L)
        }
        val missing = missingRequiredFiles(ctx, spec)
        if (missing.isNotEmpty()) {
            dir.deleteRecursively()
            throw IOException("Extracted .zip is missing required NPU/MNN files: ${missing.joinToString()}")
        }
        zFile.delete()
        pFile.delete()
        return dir
    }

    private fun openWithRedirects(initialUrl: String, rangeOffset: Long): HttpURLConnection {
        var current = initialUrl
        for (hop in 0 until 8) {
            val url = URL(current)
            val c = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 45_000
                setRequestProperty("User-Agent", "InpaintSD-Android/1.0")
                if (rangeOffset > 0L) setRequestProperty("Range", "bytes=$rangeOffset-")
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) throw IOException("Redirect missing Location")
                current = URL(url, loc).toString()
                continue
            }
            return c
        }
        throw IOException("Too many redirects")
    }

    private fun downloadWithResume(
        urlStr: String,
        part: File,
        dest: File,
        approxBytes: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        var existing = if (part.exists()) part.length() else 0L
        var conn = openWithRedirects(urlStr, existing)
        try {
            var code = conn.responseCode
            if (code == 416 && existing > 0L) {
                conn.disconnect()
                part.delete()
                existing = 0L
                conn = openWithRedirects(urlStr, 0L)
                code = conn.responseCode
            }
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                throw IOException("HTTP $code")
            }
            val append = (code == HttpURLConnection.HTTP_PARTIAL && existing > 0L)
            if (!append) existing = 0L
            val contentLen = conn.contentLengthLong
            val total = if (contentLen > 0L) existing + contentLen else approxBytes
            conn.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(128 * 1024)
                    var done = existing
                    var lastTick = 0L
                    while (true) {
                        if (downloadCancelled) throw InterruptedException("Download cancelled (progress saved)")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastTick > 250L) {
                            lastTick = now
                            onProgress(done, max(total, done))
                        }
                    }
                    onProgress(done, max(total, done))
                }
            }
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) throw IOException("Could not finalize ${dest.name}")
        } finally {
            conn.disconnect()
        }
    }

    private fun extractZipFlattened(zipFile: File, destDir: File, onPct: (Int) -> Unit) {
        val temp = File(destDir.parentFile, "${destDir.name}.extracting")
        if (temp.exists()) temp.deleteRecursively()
        temp.mkdirs()
        val zipSize = max(1L, zipFile.length())
        var totalExpected = 0L
        var writtenTotal = 0L
        var lastPct = -1
        try {
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (!e.isDirectory && e.size > 0L) totalExpected += e.size
                    e = zis.nextEntry
                }
            }
            if (totalExpected <= 0L) totalExpected = (zipSize * 135L) / 100L

            val tempCanon = temp.canonicalPath
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                val buf = ByteArray(128 * 1024)
                var e = zis.nextEntry
                while (e != null) {
                    if (downloadCancelled) throw InterruptedException("Extraction cancelled")
                    val raw = e.name.replace('\\', '/')
                    val fileName = raw.substringAfterLast('/')
                    if (!e.isDirectory && fileName.isNotEmpty() && !fileName.startsWith(".") && !raw.contains("__MACOSX")) {
                        val outFile = File(temp, fileName)
                        if (!outFile.canonicalPath.startsWith(tempCanon + File.separator)) {
                            throw SecurityException("Unsafe zip entry: $raw")
                        }
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                if (downloadCancelled) throw InterruptedException("Extraction cancelled")
                                val n = zis.read(buf)
                                if (n < 0) break
                                fos.write(buf, 0, n)
                                writtenTotal += n
                                val pct = ((writtenTotal * 100L) / totalExpected).toInt().coerceIn(0, 99)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onPct(pct)
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
            if (destDir.exists()) destDir.deleteRecursively()
            if (!temp.renameTo(destDir)) throw IOException("Failed to move extracted model folder")
            onPct(100)
        } catch (t: Throwable) {
            temp.deleteRecursively()
            throw t
        }
    }

    private fun prepareRuntimeLibs(ctx: Context): File {
        val runtimeDir = File(ctx.filesDir, RUNTIME_DIR_NAME).apply { mkdirs() }
        val assetFiles = ctx.assets.list("qnnlibs") ?: emptyArray()
        for (name in assetFiles) {
            val target = File(runtimeDir, name)
            val assetSize = try {
                ctx.assets.open("qnnlibs/$name").use { it.available().toLong() }
            } catch (_: Throwable) { -1L }
            if (!target.exists() || (assetSize > 0L && target.length() != assetSize)) {
                ctx.assets.open("qnnlibs/$name").use { input ->
                    target.outputStream().use { out -> input.copyTo(out, 128 * 1024) }
                }
            }
            target.setReadable(true, true)
            target.setExecutable(true, true)
        }
        runtimeDir.setReadable(true, true)
        runtimeDir.setExecutable(true, true)
        return runtimeDir
    }

    private fun appendLog(line: String) {
        synchronized(logLock) {
            if (logs.size >= 110) logs.removeFirst()
            logs.addLast(line)
        }
    }

    fun recentLog(): String = synchronized(logLock) { logs.joinToString("\n") }

    private fun isHealthy(): Boolean {
        return try {
            val c = (URL("$BASE_URL/health").openConnection() as HttpURLConnection).apply {
                connectTimeout = 1500
                readTimeout = 1500
            }
            val code = c.responseCode
            c.disconnect()
            code in 200..299
        } catch (_: Throwable) { false }
    }

    fun ensureServer(
        ctx: Context,
        spec: NpuModelSpec,
        onStage: (String) -> Unit,
    ) {
        synchronized(lock) {
            val exe = File(ctx.applicationInfo.nativeLibraryDir, EXECUTABLE_NAME)
            if (!exe.exists()) {
                throw IllegalStateException("QNN NPU runtime (libstable_diffusion_core.so) not bundled in this APK build.")
            }
            val dir = modelDir(ctx, spec)
            if (!isInstalled(ctx, spec)) {
                throw IllegalStateException("${spec.title} is not downloaded yet.")
            }
            val backendType = if (spec.isNpu) "sd15npu" else "sd15cpu"
            val ext = if (spec.isNpu) ".bin" else ".mnn"
            val hasEnc = File(dir, "vae_encoder$ext").exists()
            val sig = "${dir.absolutePath}|$backendType|$hasEnc"
            if (activeSignature == sig && serverProcess?.isAlive == true && isHealthy()) return

            stopLocked()
            onStage("⚡ Preparing QNN Hexagon NPU runtime…")
            val runtimeDir = prepareRuntimeLibs(ctx)
            val cmd = mutableListOf(
                exe.absolutePath,
                "--type", backendType,
                "--model_dir", dir.absolutePath,
                "--port", PORT.toString(),
            )
            if (backendType != "sd15cpu") cmd += listOf("--lib_dir", runtimeDir.absolutePath)
            if (!hasEnc) cmd += "--no_img2img"
            if (File(dir, "V_PRED").exists()) cmd += "--use_v_pred"

            val libPaths = listOf(runtimeDir.absolutePath, "/system/lib64", "/vendor/lib64", "/vendor/lib64/egl").joinToString(":")
            appendLog("SOC: ${getSocModel()} · CMD: ${cmd.joinToString(" ")}")

            val proc = ProcessBuilder(cmd)
                .directory(File(ctx.applicationInfo.nativeLibraryDir))
                .redirectErrorStream(true)
                .apply {
                    environment()["LD_LIBRARY_PATH"] = libPaths
                    environment()["DSP_LIBRARY_PATH"] = runtimeDir.absolutePath
                }
                .start()
            serverProcess = proc
            Thread({
                try {
                    proc.inputStream.bufferedReader().use { r ->
                        while (true) {
                            val line = r.readLine() ?: break
                            appendLog(line)
                        }
                    }
                } catch (_: Throwable) {}
            }, "npu-log").apply { isDaemon = true; start() }

            onStage(if (spec.isNpu) "⚡ Loading model on Hexagon NPU…" else "Loading MNN CPU model…")
            val deadline = System.currentTimeMillis() + 90_000L
            while (System.currentTimeMillis() < deadline) {
                if (!proc.isAlive) {
                    val tail = synchronized(logLock) { logs.toList().takeLast(5).joinToString(" | ") }
                    serverProcess = null
                    activeSignature = null
                    throw IllegalStateException("NPU engine stopped (${proc.exitValue()}): $tail")
                }
                if (isHealthy()) {
                    activeSignature = sig
                    return
                }
                Thread.sleep(300L)
            }
            stopLocked()
            throw IllegalStateException("NPU engine startup timed out (90s)")
        }
    }

    fun inpaint(
        ctx: Context,
        spec: NpuModelSpec,
        image: Bitmap,
        mask: Bitmap,
        prompt: String,
        negativePrompt: String,
        steps: Int,
        cfg: Float,
        strength: Float,
        seed: Long,
        onlyMasked: Boolean,
        blend: Boolean,
        colorMatch: Boolean,
        feather: Float,
        onStage: (String) -> Unit,
    ): Bitmap {
        cancelRequested = false
        lastError = ""
        ensureServer(ctx, spec, onStage)

        val dir = modelDir(ctx, spec)
        val ext = if (spec.isNpu) ".bin" else ".mnn"
        if (!File(dir, "vae_encoder$ext").exists()) {
            throw IllegalStateException("${spec.title} does not include vae_encoder for Inpaint")
        }

        val bounds = ImageOps.maskBounds(mask)
            ?: throw IllegalStateException("Paint over the area you want to change first")
        val featherPx = max(2, (max(bounds.width(), bounds.height()) * feather).roundToInt())
        val region = if (onlyMasked) {
            val pad = max(max(40, (featherPx * 2.5f).roundToInt()), (max(bounds.width(), bounds.height()) * 0.2f).roundToInt())
            val r = Rect(bounds.left - pad, bounds.top - pad, bounds.right + pad, bounds.bottom + pad)
            val minSide = min(256, min(image.width, image.height))
            val side = max(minSide, max(r.width(), r.height())).coerceAtMost(min(image.width, image.height))
            val cx = r.centerX()
            val cy = r.centerY()
            val sq = Rect(cx - side / 2, cy - side / 2, cx - side / 2 + side, cy - side / 2 + side)
            if (sq.width() > image.width) { sq.left = 0; sq.right = image.width }
            if (sq.height() > image.height) { sq.top = 0; sq.bottom = image.height }
            if (sq.left < 0) sq.offset(-sq.left, 0)
            if (sq.top < 0) sq.offset(0, -sq.top)
            if (sq.right > image.width) sq.offset(image.width - sq.right, 0)
            if (sq.bottom > image.height) sq.offset(0, image.height - sq.bottom)
            sq
        } else {
            Rect(0, 0, image.width, image.height)
        }

        val cropImg = Bitmap.createBitmap(image, region.left, region.top, region.width(), region.height())
        val scaledImg = Bitmap.createScaledBitmap(cropImg, 512, 512, true)
        if (cropImg !== image) cropImg.recycle()
        val imgB64 = bitmapToPngBase64(scaledImg)
        scaledImg.recycle()

        val cropMask = Bitmap.createBitmap(mask, region.left, region.top, region.width(), region.height())
        val scaledMask = Bitmap.createScaledBitmap(cropMask, 512, 512, true)
        if (cropMask !== mask) cropMask.recycle()
        val alpha = ImageOps.alphaOf(scaledMask)
        scaledMask.recycle()
        val bwPx = IntArray(alpha.size) { if ((alpha[it].toInt() and 0xFF) > 32) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        val maskRgb = Bitmap.createBitmap(bwPx, 512, 512, Bitmap.Config.ARGB_8888)
        val maskB64 = bitmapToPngBase64(maskRgb)
        maskRgb.recycle()

        val safeSeed = (seed and 0x7FFFFFFFL).coerceAtLeast(1L)
        val payload = JSONObject().apply {
            put("prompt", prompt)
            put("negative_prompt", negativePrompt)
            put("steps", steps.coerceIn(1, 50))
            put("cfg", cfg.coerceIn(1.0f, 15.0f).toDouble())
            put("seed", safeSeed)
            put("scheduler", spec.defaultScheduler)
            put("width", 512)
            put("height", 512)
            put("output_format", "png")
            put("show_diffusion_process", false)
            put("use_opencl", false)
            put("image", imgB64)
            put("mask", maskB64)
            put("denoise_strength", strength.coerceIn(0.05f, 0.98f).toDouble())
        }

        val genBmp = callGenerateSse(payload, steps, onStage)
        val job = ImageOps.Job(region, 512, 512, ByteArray(0), ByteArray(0), featherPx)
        val out = ImageOps.composite(image, mask, job, genBmp, blend, colorMatch)
        genBmp.recycle()
        return out
    }

    /** Direct Edit (img2img when [source] != null) or Text2Image ([source] == null) on QNN NPU / MNN CPU. */
    fun generateImage(
        ctx: Context,
        spec: NpuModelSpec,
        source: Bitmap?,
        prompt: String,
        negativePrompt: String,
        steps: Int,
        cfg: Float,
        strength: Float,
        seed: Long,
        onStage: (String) -> Unit,
    ): Bitmap {
        cancelRequested = false
        lastError = ""
        ensureServer(ctx, spec, onStage)
        val safeSeed = (seed and 0x7FFFFFFFL).coerceAtLeast(1L)
        val payload = JSONObject().apply {
            put("prompt", prompt)
            put("negative_prompt", negativePrompt)
            put("steps", steps.coerceIn(1, 50))
            put("cfg", cfg.coerceIn(1.0f, 15.0f).toDouble())
            put("seed", safeSeed)
            put("scheduler", spec.defaultScheduler)
            put("width", 512)
            put("height", 512)
            put("output_format", "png")
            put("show_diffusion_process", false)
            put("use_opencl", false)
            if (source != null) {
                val dir = modelDir(ctx, spec)
                val ext = if (spec.isNpu) ".bin" else ".mnn"
                if (!File(dir, "vae_encoder$ext").exists()) {
                    throw IllegalStateException("${spec.title} does not include vae_encoder for Direct Edit")
                }
                val scaled = Bitmap.createScaledBitmap(source, 512, 512, true)
                put("image", bitmapToPngBase64(scaled))
                if (scaled !== source) scaled.recycle()
                put("denoise_strength", strength.coerceIn(0.05f, 0.98f).toDouble())
            }
        }
        val genBmp = callGenerateSse(payload, steps, onStage)
        if (source == null || (source.width == 512 && source.height == 512)) return genBmp
        val restored = Bitmap.createScaledBitmap(genBmp, source.width, source.height, true)
        genBmp.recycle()
        return restored
    }

    private fun callGenerateSse(payload: JSONObject, totalSteps: Int, onStage: (String) -> Unit): Bitmap {
        onStage("⚡ Hexagon NPU: encoding prompt…")
        val conn = (URL("$BASE_URL/generate").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 0
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "text/event-stream")
        }
        activeConn = conn
        try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty().take(260)
                throw IllegalStateException("NPU HTTP ${conn.responseCode}: $err")
            }
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { br ->
                while (true) {
                    if (cancelRequested) throw InterruptedException("Cancelled")
                    val line = br.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val raw = line.removePrefix("data:").trim()
                    if (raw.isEmpty()) continue
                    val obj = try { JSONObject(raw) } catch (_: Throwable) { continue }
                    when (obj.optString("type")) {
                        "progress" -> {
                            val st = obj.optInt("step", 0)
                            val tot = obj.optInt("total_steps", totalSteps)
                            onStage(if (st >= tot && tot > 0) "⚡ Hexagon NPU: decoding…" else "⚡ Hexagon NPU: step $st / $tot")
                        }
                        "complete" -> {
                            val b64 = obj.optString("image", "")
                            if (b64.isEmpty()) throw IllegalStateException("NPU returned empty image")
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                ?: throw IllegalStateException("Failed to decode NPU output PNG")
                        }
                        "error" -> {
                            throw IllegalStateException(obj.optString("message", "NPU generation error"))
                        }
                    }
                }
            }
            throw IllegalStateException("NPU generation stream ended unexpectedly")
        } finally {
            activeConn = null
            conn.disconnect()
        }
    }

    private fun bitmapToPngBase64(bmp: Bitmap): String {
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun cancel() {
        cancelRequested = true
        try { activeConn?.disconnect() } catch (_: Throwable) {}
    }

    fun unload() {
        synchronized(lock) {
            cancel()
            stopLocked()
        }
    }

    private fun stopLocked() {
        activeSignature = null
        val p = serverProcess ?: return
        serverProcess = null
        try {
            p.destroy()
            if (!p.waitFor(1500, TimeUnit.MILLISECONDS)) p.destroyForcibly()
        } catch (_: Throwable) {
            try { p.destroyForcibly() } catch (_: Throwable) {}
        }
    }
}
