package com.hcode91.stableandroid

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.graphics.Color
import android.graphics.Paint
import android.text.Editable
import android.text.TextWatcher
import android.app.Dialog
import android.view.Gravity
import android.widget.FrameLayout
import android.graphics.BitmapFactory
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread
import kotlin.random.Random

class MainActivity : Activity() {

    private data class Choice(val label: String, val value: Int) {
        override fun toString() = label
    }

    private val samplers = listOf(
        Choice("Euler a", 1), Choice("Euler", 0), Choice("DPM++ 2M", 5),
        Choice("DPM++ 2M v2", 6), Choice("DDIM", 10), Choice("LCM", 9),
    )
    private val schedulers = listOf(
        Choice("Default", -1), Choice("Discrete", 0), Choice("Karras", 1),
        Choice("Exponential", 2), Choice("LCM", 9),
    )
    private val sizes = listOf(Choice("384", 384), Choice("512", 512), Choice("640", 640), Choice("768", 768),
        Choice("256 (fastest)", 256))
    private data class Style(val label: String, val tags: String, val negative: String) {
        override fun toString() = label
    }
    private val styles = listOf(
        Style("None", "", ""),
        Style("Anime", "anime style, cel shading, clean lineart, vibrant colors, detailed eyes, key visual, high quality illustration",
            "photo, realistic, 3d render"),
        Style("Cartoon", "cartoon character, bold outlines, flat colors, expressive, animated series style, clean background",
            "photo, realistic, 3d render, noisy"),
        Style("3D game character", "stylized 3d video game character, full body, character concept art, unreal engine render, soft studio lighting, high detail",
            "photo, flat, sketch, cropped"),
        Style("Pixel art", "pixel art, 16-bit retro video game sprite, limited palette, crisp pixels, full body",
            "blurry, smooth shading, photo, realistic, 3d"),
        Style("Chibi", "chibi, cute super deformed character, big head, small body, kawaii, simple background",
            "photo, realistic, tall"),
        Style("Comic book", "comic book character, bold ink lines, halftone shading, dynamic pose, vivid colors",
            "photo, realistic, 3d render"),
    )

    private val computes = listOf(
        Choice("CPU", 0), Choice("GPU (Vulkan)", 1), Choice("GPU + CPU for VAE (encode/decode)", 2),
        Choice("GPU for main model only (text + VAE on CPU)", 3),
    )
    private val areas = listOf(Choice("Only masked", 1), Choice("Whole image", 0))
    private val weightTypes = listOf(
        Choice("F16 (recommended)", 1), Choice("As stored in file", -1),
        Choice("Q8_0 (less RAM)", 8), Choice("Q5_0", 6), Choice("Q4_0 (least RAM)", 2),
    )

    private lateinit var canvas: MaskCanvasView
    private lateinit var txtStatus: TextView
    private lateinit var txtModel: TextView
    private lateinit var txtLog: TextView
    private lateinit var progress: ProgressBar
    private lateinit var btnGenerate: Button
    private lateinit var btnCancel: Button
    private lateinit var btnSave: Button
    private lateinit var btnSaveGallery: Button
    private lateinit var btnSaveCloud: Button
    private lateinit var btnSourceMobile: Button
    private lateinit var btnSourceCloud: Button
    private lateinit var btnChangeSourceCloud: Button
    private lateinit var rowSourceQuickActions: View
    private lateinit var tabSetModels: Button
    private lateinit var tabSetGen: Button
    private lateinit var tabSetEngine: Button
    private lateinit var tabSetLog: Button
    private lateinit var sectionSetModels: View
    private lateinit var cardSettingsOther: View
    private lateinit var sectionSetGen: View
    private lateinit var sectionSetEngine: View
    private lateinit var sectionSetLog: View
    private lateinit var btnMobileUploadSingle: Button
    private lateinit var btnMobileImportFolder: Button
    private lateinit var txtMobileUploadStatus: TextView
    private lateinit var containerMobileSlots: LinearLayout
    private var pendingSlotTarget: InpaintModelImportManager.Slot? = null
    private lateinit var btnUseResult: Button
    private lateinit var btnLoadModel: Button
    private lateinit var btnBrush: Button
    private lateinit var btnAutoMask: Button
    private lateinit var btnRemoveBg: Button
    private lateinit var btnHairTryOn: Button
    private lateinit var btnLamaErase: Button
    private lateinit var btnMagicEraser: Button
    private lateinit var btnPoseMode: Button
    private lateinit var btnPosePreset: Button
    private lateinit var btnFixDetail: Button
    private lateinit var btnUpscale: Button
    private lateinit var chkAutoDetailer: CheckBox
    private lateinit var editControlStrength: EditText
    private var openPoseLoaded = false
    private lateinit var btnToggle: Button
    private lateinit var editPrompt: EditText
    private lateinit var editNegative: EditText
    private lateinit var editSteps: EditText
    private lateinit var editCfg: EditText
    private lateinit var editStrength: EditText
    private lateinit var editSeed: EditText
    private lateinit var editThreads: EditText
    private lateinit var editClipSkip: EditText
    private lateinit var spinSampler: Spinner
    private lateinit var spinScheduler: Spinner
    private lateinit var spinSize: Spinner
    private lateinit var spinArea: Spinner
    private lateinit var spinWeights: Spinner
    private lateinit var spinCompute: Spinner
    private lateinit var chkGpuSafe: CheckBox
    private lateinit var chkFastVae: CheckBox
    private var loadedWithTae = false
    private var loadedIsInpaint = false
    private lateinit var spinStyle: Spinner
    private lateinit var btnTabInpaint: Button
    private lateinit var btnTabCreate: Button
    /** 0 = Inpaint tab, 1 = Stylize tab. */
    private var stylizeSource: Bitmap? = null
    private var mode = 0   // 0 = Inpaint, 1 = Img2Img, 2 = Text to image
    // Img2Img and Text each keep their own results (index = mode).
    private val galResults = Array(4) { mutableListOf<Bitmap>() }
    private val galSeeds = Array(4) { mutableListOf<Long>() }
    private val galIndex = IntArray(4)
    // Video tab (mode 3): the last clip's raw frames, kept for saving as a GIF.
    private var videoBytes: ByteArray? = null
    private var videoW = 0
    private var videoH = 0
    private val videoFps = 8
    private var loadedWithMotion = false
    private val frameChoices = listOf(Choice("8 frames (1 second)", 8), Choice("12 frames (1.5 seconds)", 12),
        Choice("16 frames (2 seconds)", 16))
    private val createResults get() = galResults[mode]
    private val createSeeds get() = galSeeds[mode]
    private var createIndex
        get() = galIndex[mode]
        set(v) { galIndex[mode] = v }
    private lateinit var spinTxtSize: Spinner
    private lateinit var btnTabText: Button
    private val txtSizes = listOf(
        Choice("512×512", 0), Choice("384×512 portrait", 1), Choice("512×384 landscape", 2),
        Choice("512×768 portrait", 3), Choice("768×512 landscape", 4), Choice("384×384 fast", 5),
    )
    private val txtDims = listOf(512 to 512, 384 to 512, 512 to 384, 512 to 768, 768 to 512, 384 to 384)
    private var loadedBackend = "cpu"
    private lateinit var chkBlend: CheckBox
    private lateinit var chkFlash: CheckBox
    private lateinit var chkMmap: CheckBox
    private lateinit var chkTiling: CheckBox

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private val ui = Handler(Looper.getMainLooper())

    private var modelFile: File? = null
    private var loraFile: File? = null
    private lateinit var txtLora: TextView
    private lateinit var editLoraStrength: EditText
    private var loadedModelName: String? = null
    private var busy = false
    @Volatile private var downloadingModel = false
    @Volatile private var downloadToken = 0L
    private var lastSeed = -1L
    private val results = mutableListOf<Bitmap>()
    private val resultSeeds = mutableListOf<Long>()
    private var resultIndex = 0
    private var batchSize = 1
    private var stopRequested = false
    private lateinit var editImages: EditText
    private lateinit var txtResult: TextView
    private lateinit var rowResults: View
    private lateinit var emptySourceOverlay: View
    private lateinit var btnChangeSource: Button
    private lateinit var txtModeHint: TextView
    private lateinit var rowPromptCategories: LinearLayout
    private lateinit var rowPromptChips: LinearLayout
    private var selectedChipCategory = "All"
    private var comparingOutput = false
    private lateinit var screenHome: View
    private lateinit var screenSettings: View
    private lateinit var screenGallery: View
    private lateinit var txtModelQuick: TextView
    private lateinit var txtAppVersion: TextView
    private lateinit var homeScroll: ScrollView
    private lateinit var cardOutput: View
    private lateinit var imgOutputPreview: ZoomImageView
    private lateinit var txtOutputPlaceholder: TextView
    private lateinit var txtOutputZoomBadge: TextView
    private lateinit var btnResetZoomOutput: Button
    private lateinit var btnZoomOutput: Button
    private lateinit var btnCompareOutput: Button
    private lateinit var btnOpenGallery: Button
    private lateinit var btnGalleryBack: Button
    private lateinit var txtGalleryTitle: TextView
    private lateinit var tabGalleryAll: View
    private lateinit var tabGalleryFav: View
    private lateinit var txtGalleryTabAll: TextView
    private lateinit var txtGalleryTabFav: TextView
    private lateinit var indGalleryAll: View
    private lateinit var indGalleryFav: View
    private lateinit var galleryScroll: ScrollView
    private lateinit var galleryGridContainer: LinearLayout
    private lateinit var galleryEmptyCard: View
    private lateinit var txtGalleryEmptyTitle: TextView
    private lateinit var txtGalleryEmptySub: TextView
    private lateinit var btnClearPrompt: Button
    private lateinit var galleryStore: AppGalleryStore
    private var galleryItems: List<AppGalleryItem> = emptyList()
    private var galleryFilterFav = false
    private var lastGeneratedGalleryId: String? = null
    private var pendingSaveGalleryBitmap: Bitmap? = null
    private var lastOutputBitmapRef: Bitmap? = null
    private lateinit var progressSettings: ProgressBar
    private lateinit var txtSettingsStatus: TextView
    private lateinit var btnSettingsCancel: Button
    private lateinit var chkUseMirror: CheckBox
    private lateinit var btnQuickLoad: Button
    private lateinit var btnQuickLog: Button
    private lateinit var btnTurbo: Button
    private lateinit var chkTurbo: CheckBox
    private lateinit var btnEngineSdcpp: Button
    private lateinit var btnEngineNpu: Button
    private lateinit var txtEngineChip: TextView
    private lateinit var txtDeviceHardware: TextView
    private lateinit var txtHardwareStatus: TextView
    private lateinit var btnAutoOptimize: Button
    private lateinit var btnSetEngineSdcpp: Button
    private lateinit var btnSetEngineNpu: Button
    private lateinit var btnCardTurboUltra: Button
    private lateinit var btnCardTurboCrisp: Button
    private lateinit var btnCardTurboOff: Button
    private lateinit var txtCard1ComputeSummary: TextView
    private lateinit var btnCard1Optimize: Button
    private lateinit var editNpuSteps: EditText
    private lateinit var editNpuCfg: EditText
    private lateinit var editNpuDenoise: EditText
    private lateinit var chkNpuOnlyMasked: CheckBox
    private lateinit var btnUseNpuEngine: Button
    private lateinit var btnNpuWarmup: Button
    private lateinit var btnNpuDelete: Button
    private lateinit var txtNpuDeviceInfo: TextView
    private lateinit var txtNpuLogPreview: TextView
    private var activeEngine = "sdcpp"
    private var selectedNpuModelId = "rv_hyper_npu"
    private var turboTier = 0 // 0=Off, 1=Ultra(384px·5st), 2=Crisp(512px·6st)
    private var expandedFeatureCard = 0 // 0..4, -1=none (kept for pref compat)
    private val featureCardsExpanded = booleanArrayOf(true, true, true, true, true)
    @Volatile private var detectedVulkanName: String = ""
    @Volatile private var downloadingNpu = false
    private var turboEnabled = false
    private var syncingTurbo = false
    @Volatile private var genStartedAtMs = 0L
    private val logBuffer = StringBuilder()

    private val poller = object : Runnable {
        override fun run() {
            pollNative()
            if (busy) ui.postDelayed(this, 300)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLogger()
        applyGpuEnv()
        setContentView(R.layout.inpaint_activity_main)
        bindViews()
        applyInsets()
        setupSpinners()
        restorePrefs()
        setupListeners()
        applyVersionBadge()
        galleryStore = AppGalleryStore(this)
        refreshAppGalleryFromDisk()
        showPreviousSession()
        checkGpuCrashMarker()
        // The queue only lives for one session; drop photos left over from a previous one.
        try { queueDir().listFiles()?.forEach { it.delete() } } catch (_: Throwable) { }

        thread {
            val sysInfo = try { SdNative.systemInfo() } catch (t: Throwable) { "native library failed to load: $t" }
            val devs = try { SdNative.listDevices().lines().filter { it.isNotBlank() } } catch (_: Throwable) { emptyList() }
            val vkLine = devs.firstOrNull { it.startsWith("vulkan", ignoreCase = true) }
            val vkName = vkLine?.substringAfter('\t', "")?.trim().orEmpty()
            detectedVulkanName = vkName
            val info = sysInfo +
                "\nSoC / NPU: ${LocalDreamNpuEngine.getDeviceSummary(this)}" +
                (if (vkName.isNotEmpty()) "\nVulkan GPU: $vkName" else "\nVulkan GPU: none detected") +
                "\nGPU safe mode: " + (if (prefs.getBoolean("gpuSafe", true)) "on" else "off") +
                " · full precision: " + (if (prefs.getBoolean("gpuF32", false)) "on" else "off") +
                (if (startupNotes.isEmpty()) "\nGPU driver: system" else "\n" + startupNotes.trimEnd())
            ui.post {
                appendLog(info)
                applySmartDefaultsIfNeeded()
                refreshHardwareStatusUi()
                updateUi()
            }
        }
        handleIncomingIntent(intent)
        applyMode()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private var visible = false

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onStop() {
        super.onStop()
        visible = false
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::screenGallery.isInitialized && screenGallery.visibility == View.VISIBLE) {
            showGalleryScreen(false)
            return
        }
        if (::screenSettings.isInitialized && screenSettings.visibility == View.VISIBLE) {
            showSettingsScreen(false)
            return
        }
        super.onBackPressed()
    }

    override fun onPause() {
        super.onPause()
        savePrefs()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && !busy) {
            SdNative.freeModel()
            LocalDreamNpuEngine.unload()
        }
    }

    // ---------------------------------------------------------------- setup

    private fun bindViews() {
        canvas = findViewById(R.id.canvas)
        txtStatus = findViewById(R.id.txtStatus)
        txtModel = findViewById(R.id.txtModel)
        txtLog = findViewById(R.id.txtLog)
        progress = findViewById(R.id.progress)
        btnGenerate = findViewById(R.id.btnGenerate)
        btnCancel = findViewById(R.id.btnCancel)
        btnSave = findViewById(R.id.btnSave)
        btnSaveGallery = findViewById(R.id.btnSaveGallery)
        btnSaveCloud = findViewById(R.id.btnSaveCloud)
        btnUseResult = findViewById(R.id.btnUseResult)
        btnLoadModel = findViewById(R.id.btnLoadModel)
        btnBrush = findViewById(R.id.btnBrush)
        btnAutoMask = findViewById(R.id.btnAutoMask)
        btnRemoveBg = findViewById(R.id.btnRemoveBg)
        btnHairTryOn = findViewById(R.id.btnHairTryOn)
        btnLamaErase = findViewById(R.id.btnLamaErase)
        btnMagicEraser = findViewById(R.id.btnMagicEraser)
        btnPoseMode = findViewById(R.id.btnPoseMode)
        btnPosePreset = findViewById(R.id.btnPosePreset)
        btnFixDetail = findViewById(R.id.btnFixDetail)
        btnUpscale = findViewById(R.id.btnUpscale)
        chkAutoDetailer = findViewById(R.id.chkAutoDetailer)
        editControlStrength = findViewById(R.id.editControlStrength)
        btnToggle = findViewById(R.id.btnToggle)
        editPrompt = findViewById(R.id.editPrompt)
        editNegative = findViewById(R.id.editNegative)
        editSteps = findViewById(R.id.editSteps)
        editCfg = findViewById(R.id.editCfg)
        editStrength = findViewById(R.id.editStrength)
        editSeed = findViewById(R.id.editSeed)
        editThreads = findViewById(R.id.editThreads)
        editClipSkip = findViewById(R.id.editClipSkip)
        spinSampler = findViewById(R.id.spinSampler)
        spinScheduler = findViewById(R.id.spinScheduler)
        spinSize = findViewById(R.id.spinSize)
        spinArea = findViewById(R.id.spinArea)
        spinWeights = findViewById(R.id.spinWeights)
        spinCompute = findViewById(R.id.spinCompute)
        chkGpuSafe = findViewById(R.id.chkGpuSafe)
        chkFastVae = findViewById(R.id.chkFastVae)
        txtLora = findViewById(R.id.txtLora)
        editLoraStrength = findViewById(R.id.editLoraStrength)
        spinStyle = findViewById(R.id.spinStyle)
        btnTabInpaint = findViewById(R.id.btnTabInpaint)
        btnTabCreate = findViewById(R.id.btnTabCreate)
        btnTabText = findViewById(R.id.btnTabText)
        spinTxtSize = findViewById(R.id.spinTxtSize)
        chkBlend = findViewById(R.id.chkBlend)
        chkFlash = findViewById(R.id.chkFlash)
        chkMmap = findViewById(R.id.chkMmap)
        chkTiling = findViewById(R.id.chkTiling)
        editImages = findViewById(R.id.editImages)
        txtResult = findViewById(R.id.txtResult)
        rowResults = findViewById(R.id.rowResults)
        emptySourceOverlay = findViewById(R.id.emptySourceOverlay)
        btnChangeSource = findViewById(R.id.btnChangeSource)
        btnSourceMobile = findViewById(R.id.btnSourceMobile)
        btnSourceCloud = findViewById(R.id.btnSourceCloud)
        btnChangeSourceCloud = findViewById(R.id.btnChangeSourceCloud)
        rowSourceQuickActions = findViewById(R.id.rowSourceQuickActions)
        tabSetModels = findViewById(R.id.tabSetModels)
        tabSetGen = findViewById(R.id.tabSetGen)
        tabSetEngine = findViewById(R.id.tabSetEngine)
        tabSetLog = findViewById(R.id.tabSetLog)
        sectionSetModels = findViewById(R.id.sectionSetModels)
        cardSettingsOther = findViewById(R.id.cardSettingsOther)
        sectionSetGen = findViewById(R.id.sectionSetGen)
        sectionSetEngine = findViewById(R.id.sectionSetEngine)
        sectionSetLog = findViewById(R.id.sectionSetLog)
        btnMobileUploadSingle = findViewById(R.id.btnMobileUploadSingle)
        btnMobileImportFolder = findViewById(R.id.btnMobileImportFolder)
        txtMobileUploadStatus = findViewById(R.id.txtMobileUploadStatus)
        containerMobileSlots = findViewById(R.id.containerMobileSlots)
        txtModeHint = findViewById(R.id.txtModeHint)
        rowPromptCategories = findViewById(R.id.rowPromptCategories)
        rowPromptChips = findViewById(R.id.rowPromptChips)
        screenHome = findViewById(R.id.screenHome)
        screenSettings = findViewById(R.id.screenSettings)
        screenGallery = findViewById(R.id.screenGallery)
        txtModelQuick = findViewById(R.id.txtModelQuick)
        txtAppVersion = findViewById(R.id.txtAppVersion)
        homeScroll = findViewById(R.id.settingsScroll)
        cardOutput = findViewById(R.id.cardOutput)
        imgOutputPreview = findViewById(R.id.imgOutputPreview)
        txtOutputPlaceholder = findViewById(R.id.txtOutputPlaceholder)
        txtOutputZoomBadge = findViewById(R.id.txtOutputZoomBadge)
        btnResetZoomOutput = findViewById(R.id.btnResetZoomOutput)
        btnZoomOutput = findViewById(R.id.btnZoomOutput)
        btnCompareOutput = findViewById(R.id.btnCompareOutput)
        btnOpenGallery = findViewById(R.id.btnOpenGallery)
        btnGalleryBack = findViewById(R.id.btnGalleryBack)
        txtGalleryTitle = findViewById(R.id.txtGalleryTitle)
        tabGalleryAll = findViewById(R.id.tabGalleryAll)
        tabGalleryFav = findViewById(R.id.tabGalleryFav)
        txtGalleryTabAll = findViewById(R.id.txtGalleryTabAll)
        txtGalleryTabFav = findViewById(R.id.txtGalleryTabFav)
        indGalleryAll = findViewById(R.id.indGalleryAll)
        indGalleryFav = findViewById(R.id.indGalleryFav)
        galleryScroll = findViewById(R.id.galleryScroll)
        galleryGridContainer = findViewById(R.id.galleryGridContainer)
        galleryEmptyCard = findViewById(R.id.galleryEmptyCard)
        txtGalleryEmptyTitle = findViewById(R.id.txtGalleryEmptyTitle)
        txtGalleryEmptySub = findViewById(R.id.txtGalleryEmptySub)
        btnClearPrompt = findViewById(R.id.btnClearPrompt)
        progressSettings = findViewById(R.id.progressSettings)
        txtSettingsStatus = findViewById(R.id.txtSettingsStatus)
        btnSettingsCancel = findViewById(R.id.btnSettingsCancel)
        chkUseMirror = findViewById(R.id.chkUseMirror)
        btnQuickLoad = findViewById(R.id.btnQuickLoad)
        btnQuickLog = findViewById(R.id.btnQuickLog)
        btnTurbo = findViewById(R.id.btnTurbo)
        chkTurbo = findViewById(R.id.chkTurbo)
        btnEngineSdcpp = findViewById(R.id.btnEngineSdcpp)
        btnEngineNpu = findViewById(R.id.btnEngineNpu)
        txtEngineChip = findViewById(R.id.txtEngineChip)
        txtDeviceHardware = findViewById(R.id.txtDeviceHardware)
        txtHardwareStatus = findViewById(R.id.txtHardwareStatus)
        btnAutoOptimize = findViewById(R.id.btnAutoOptimize)
        btnSetEngineSdcpp = findViewById(R.id.btnSetEngineSdcpp)
        btnSetEngineNpu = findViewById(R.id.btnSetEngineNpu)
        btnCardTurboUltra = findViewById(R.id.btnCardTurboUltra)
        btnCardTurboCrisp = findViewById(R.id.btnCardTurboCrisp)
        btnCardTurboOff = findViewById(R.id.btnCardTurboOff)
        txtCard1ComputeSummary = findViewById(R.id.txtCard1ComputeSummary)
        btnCard1Optimize = findViewById(R.id.btnCard1Optimize)
        editNpuSteps = findViewById(R.id.editNpuSteps)
        editNpuCfg = findViewById(R.id.editNpuCfg)
        editNpuDenoise = findViewById(R.id.editNpuDenoise)
        chkNpuOnlyMasked = findViewById(R.id.chkNpuOnlyMasked)
        btnUseNpuEngine = findViewById(R.id.btnUseNpuEngine)
        btnNpuWarmup = findViewById(R.id.btnNpuWarmup)
        btnNpuDelete = findViewById(R.id.btnNpuDelete)
        txtNpuDeviceInfo = findViewById(R.id.txtNpuDeviceInfo)
        txtNpuLogPreview = findViewById(R.id.txtNpuLogPreview)
    }

    private fun applyInsets() {
        val root = findViewById<View>(R.id.root)
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
    }

    private fun <T> adapter(items: List<T>) =
        ArrayAdapter(this, android.R.layout.simple_spinner_item, items).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

    private fun setupSpinners() {
        spinSampler.adapter = adapter(samplers)
        spinScheduler.adapter = adapter(schedulers)
        spinSize.adapter = adapter(sizes)
        spinArea.adapter = adapter(areas)
        spinWeights.adapter = adapter(weightTypes)
        spinCompute.adapter = adapter(computes)
        spinStyle.adapter = adapter(styles)
        spinTxtSize.adapter = adapter(txtSizes)
    }

    private fun setupListeners() {
        findViewById<Button>(R.id.btnImage).setOnClickListener { if (!restoringBlocks()) pickUnifiedImage() }
        emptySourceOverlay.setOnClickListener { if (!restoringBlocks()) pickUnifiedImage() }
        btnSourceMobile.setOnClickListener { if (!restoringBlocks()) pickUnifiedImage() }
        btnSourceCloud.setOnClickListener { if (!restoringBlocks()) openGirlsCloudSourcePicker() }
        btnChangeSource.setOnClickListener { if (!restoringBlocks()) pickUnifiedImage() }
        btnChangeSourceCloud.setOnClickListener { if (!restoringBlocks()) openGirlsCloudSourcePicker() }
        tabSetModels.setOnClickListener { selectSettingsTab(0) }
        tabSetGen.setOnClickListener { selectSettingsTab(1) }
        tabSetEngine.setOnClickListener { selectSettingsTab(2) }
        tabSetLog.setOnClickListener { selectSettingsTab(3) }
        btnMobileUploadSingle.setOnClickListener { if (!busy) startSingleMobileModelUploadPicker() }
        btnMobileImportFolder.setOnClickListener { if (!busy) startMobileModelFolderImport() }
        refreshMobileUploadSlots()
        btnOpenGallery.setOnClickListener { showGalleryScreen(true) }
        btnGalleryBack.setOnClickListener { showGalleryScreen(false) }
        tabGalleryAll.setOnClickListener {
            galleryFilterFav = false
            renderAppGallery()
        }
        tabGalleryFav.setOnClickListener {
            galleryFilterFav = true
            renderAppGallery()
        }
        findViewById<Button>(R.id.btnOpenSettings).setOnClickListener { showSettingsScreen(true) }
        btnQuickLoad.setOnClickListener { onQuickLoadClicked() }
        btnQuickLog.setOnClickListener { showQuickLogDialog() }
        btnTurbo.setOnClickListener { if (!busy) showTurboModeDialog() }
        chkTurbo.setOnCheckedChangeListener { _, isChecked ->
            if (!syncingTurbo) {
                if (isChecked && turboTier == 0) setTurboTier(2, fromUser = true)
                else if (!isChecked && turboTier != 0) setTurboTier(0, fromUser = true)
            }
        }
        btnEngineSdcpp.setOnClickListener { if (!busy) switchEngine("sdcpp", fromUser = true) }
        btnEngineNpu.setOnClickListener { if (!busy) switchEngine("npu", fromUser = true) }
        btnSetEngineSdcpp.setOnClickListener { if (!busy) switchEngine("sdcpp", fromUser = true) }
        btnSetEngineNpu.setOnClickListener { if (!busy) switchEngine("npu", fromUser = true) }
        btnAutoOptimize.setOnClickListener { if (!busy) applySmartAutoOptimize(fromUser = true) }
        btnCard1Optimize.setOnClickListener { if (!busy) applySmartAutoOptimize(fromUser = true) }
        btnCardTurboUltra.setOnClickListener { if (!busy) setTurboTier(1, fromUser = true) }
        btnCardTurboCrisp.setOnClickListener { if (!busy) setTurboTier(2, fromUser = true) }
        btnCardTurboOff.setOnClickListener { if (!busy) setTurboTier(0, fromUser = true) }

        findViewById<View>(R.id.hdrFeatSdInpaint).setOnClickListener { toggleFeatureCard(0) }
        findViewById<View>(R.id.hdrFeatNpuZip).setOnClickListener { toggleFeatureCard(1) }
        findViewById<View>(R.id.hdrFeatLama).setOnClickListener { toggleFeatureCard(2) }
        findViewById<View>(R.id.hdrFeatSamRmbg).setOnClickListener { toggleFeatureCard(3) }
        findViewById<View>(R.id.hdrFeatAddons).setOnClickListener { toggleFeatureCard(4) }

        findViewById<Button>(R.id.btnNpuDlRvHyper).setOnClickListener { if (!busy) onNpuModelClicked("rv_hyper_npu") }
        findViewById<Button>(R.id.btnNpuDlAbsReal).setOnClickListener { if (!busy) onNpuModelClicked("abs_reality_npu") }
        findViewById<Button>(R.id.btnNpuDlRealisian).setOnClickListener { if (!busy) onNpuModelClicked("realisian_v6_npu") }
        findViewById<Button>(R.id.btnNpuDlMnn).setOnClickListener { if (!busy) onNpuModelClicked("abs_reality_mnn") }
        btnUseNpuEngine.setOnClickListener { if (!busy) switchEngine("npu", fromUser = true) }
        btnNpuWarmup.setOnClickListener { if (!busy) warmupSelectedNpuServer() }
        btnNpuDelete.setOnClickListener { if (!busy) confirmDeleteNpuModel() }

        val hardwareListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                refreshHardwareStatusUi()
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        spinCompute.onItemSelectedListener = hardwareListener
        spinWeights.onItemSelectedListener = hardwareListener
        chkFastVae.setOnCheckedChangeListener { _, _ -> refreshHardwareStatusUi() }

        txtModelQuick.setOnClickListener {
            if (activeEngine == "npu") showNpuQuickPickerDialog() else showQuickModelDialog()
        }
        editSteps.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (::txtModelQuick.isInitialized) refreshQuickModelBar()
            }
        })
        findViewById<Button>(R.id.btnSettingsBack).setOnClickListener { showSettingsScreen(false) }
        btnSettingsCancel.setOnClickListener { btnCancel.performClick() }
        btnCompareOutput.setOnClickListener {
            if (currentResult() == null) return@setOnClickListener
            comparingOutput = !comparingOutput
            updateOutputPreview()
        }
        imgOutputPreview.onZoomChanged = { scale ->
            txtOutputZoomBadge.text = String.format(java.util.Locale.US, "%.1fx", scale)
        }
        btnResetZoomOutput.setOnClickListener {
            imgOutputPreview.resetZoom()
            appendLog("Output preview: zoom reset to 1.0x")
        }
        btnZoomOutput.setOnClickListener { showZoomOutputDialog() }
        findViewById<Button>(R.id.btnMageClear).setOnClickListener {
            if (busy) return@setOnClickListener
            val hadAnything = canvas.image != null || stylizeSource != null ||
                currentResult() != null || canvas.hasMask() || canvas.restoring
            if (!hadAnything) {
                toast("Nothing to clear")
                return@setOnClickListener
            }
            if (canvas.restoring) {
                canvas.finishRestore()?.recycle()
                restoreOrigTemp?.recycle()
                restoreOrigTemp = null
            }
            clearResults()
            clearCreateResults()
            SmartMaskEngine.clearSamCache()
            HairStyleStudioEngine.clearCache()
            stylizeSource?.recycle()
            stylizeSource = null
            canvas.clearImage()
            imgOutputPreview.resetZoom()
            autoSaved = false
            lastGeneratedGalleryId = null
            updateUi()
            toast(if (mode == 2 || mode == 3) "Preview cleared (prompt kept)" else "Source & preview cleared (prompt kept)")
        }
        btnClearPrompt.setOnClickListener {
            if (editPrompt.text.isBlank()) {
                toast("Positive prompt is already empty")
                return@setOnClickListener
            }
            editPrompt.setText("")
            renderPromptChips()
            updateTokenViewer()
            toast("Positive prompt cleared")
        }
        val denoiseButtons = listOf(
            R.id.btnDenoiseSubtle to "0.45",
            R.id.btnDenoiseBalanced to "0.65",
            R.id.btnDenoiseStrong to "0.85",
            R.id.btnDenoiseFull to "1.0"
        )
        for ((id, valStr) in denoiseButtons) {
            findViewById<Button>(id).setOnClickListener {
                editStrength.setText(valStr)
                updateDenoiseButtons()
            }
        }
        editStrength.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { updateDenoiseButtons() }
        })
        editPrompt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                renderPromptChips()
                updateTokenViewer()
            }
        })
        editNegative.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { updateTokenViewer() }
        })
        findViewById<Button>(R.id.btnTokenViewer).setOnClickListener {
            val box = findViewById<View>(R.id.layoutTokenViewer)
            val open = box.visibility != View.VISIBLE
            box.visibility = if (open) View.VISIBLE else View.GONE
            findViewById<Button>(R.id.btnTokenViewer).text = if (open) "Tokens ▴" else "Tokens ▾"
            if (open) updateTokenViewer()
        }
        setupPromptChips()
        btnBrush.setOnClickListener {
            canvas.tapSegmentMode = false
            canvas.poseMode = false
            canvas.erasing = !canvas.erasing
            updateUi()
        }
        findViewById<Button>(R.id.btnUndo).setOnClickListener { canvas.undo() }
        findViewById<Button>(R.id.btnClear).setOnClickListener { canvas.clearMask() }
        findViewById<Button>(R.id.btnInvert).setOnClickListener { canvas.invertMask() }
        findViewById<Button>(R.id.btnExpand).setOnClickListener { if (!busy && !restoringBlocks()) showExpandDialog() }
        findViewById<Button>(R.id.btnFit).setOnClickListener { canvas.resetView() }
        btnToggle.setOnClickListener {
            if (canvas.result != null && !restoringBlocks()) {
                canvas.showResult = !canvas.showResult
                updateUi()
            }
        }
        findViewById<SeekBar>(R.id.seekBrush).apply {
            canvas.brushSizePx = progress * resources.displayMetrics.density / 2f
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    canvas.brushSizePx = p * resources.displayMetrics.density / 2f
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        btnGenerate.setOnClickListener { generate() }
        btnCancel.setOnClickListener {
            if (downloadingNpu) {
                LocalDreamNpuEngine.cancelDownload()
                txtStatus.text = "Cancelling NPU .zip download… (progress saved)"
                txtSettingsStatus.text = "Cancelling NPU .zip download… (progress saved)"
                return@setOnClickListener
            }
            if (downloadingModel) {
                ModelDownloader.cancel()
                txtStatus.text = "Cancelling download… (progress saved)"
                return@setOnClickListener
            }
            if (activeEngine == "npu" && busy) {
                LocalDreamNpuEngine.cancel()
                txtStatus.text = "Cancelling NPU generation…"
                return@setOnClickListener
            }
            // In a queue, the first tap lets the current photo finish and then stops.
            if (queueRunning && !queueStop) {
                queueStop = true
                btnCancel.text = "Stop now"
                appendLog("Stopping the queue after the current photo…")
            } else if (queueRunning) {
                SdNative.cancel(false)
                txtStatus.text = "Cancelling…"
            }
            // With several images, the first tap keeps the ones already finished.
            else if (batchSize > 1 && !stopRequested) {
                stopRequested = true
                SdNative.cancel(true)
                btnCancel.text = "Stop now"
                appendLog("Stopping after the current image…")
            } else {
                SdNative.cancel(false)
                txtStatus.text = "Cancelling…"
            }
        }
        findViewById<Button>(R.id.btnPrev).setOnClickListener { showResultAt(currentIndex() - 1) }
        findViewById<Button>(R.id.btnNext).setOnClickListener { showResultAt(currentIndex() + 1) }
        canvas.onSwipe = { dir -> showResultAt(currentIndex() + dir) }
        btnTabInpaint.setOnClickListener { switchMode(0) }
        btnTabCreate.setOnClickListener { switchMode(1) }
        btnTabText.setOnClickListener { switchMode(2) }
        findViewById<Button>(R.id.btnTabVideo).setOnClickListener { switchMode(3) }
        findViewById<Button>(R.id.btnQueueAdd).setOnClickListener { addToQueue() }
        findViewById<Button>(R.id.btnQueueRun).setOnClickListener { runQueue() }
        findViewById<Button>(R.id.btnQueueClear).setOnClickListener { clearQueue() }
        findViewById<Button>(R.id.btnChooseMotion).setOnClickListener { if (!busy) pickFile(REQ_MOTION) }
        findViewById<Spinner>(R.id.spinFrames).apply {
            adapter = adapter(frameChoices)
            setSelection(prefs.getInt("frames", 0).coerceIn(0, frameChoices.size - 1))
        }
        findViewById<Button>(R.id.btnStylePhoto).setOnClickListener { pickImage(REQ_STYLE_IMAGE) }
        findViewById<Button>(R.id.btnCreateExpand).setOnClickListener { if (!busy && !restoringBlocks()) showExpandDialog() }
        btnSave.setOnClickListener { openSaveGalleryPopup() }
        btnSaveGallery.setOnClickListener { openSaveGalleryPopup() }
        btnSaveCloud.setOnClickListener { openSaveCloudPopup() }
        btnUseResult.setOnClickListener {
            if (restoringBlocks()) return@setOnClickListener
            if (mode != 0) {
                val bmp = createResults.getOrNull(createIndex) ?: return@setOnClickListener
                val copy = bmp.copy(Bitmap.Config.ARGB_8888, true)
                switchMode(0)
                clearResults()
                clearCreateResults()
                stylizeSource?.recycle()
                stylizeSource = copy.copy(Bitmap.Config.ARGB_8888, false)
                canvas.setImage(copy)
                txtStatus.text = "Paint over the part you want to change."
                updateUi()
                return@setOnClickListener
            }
            canvas.result?.let {
                val keep = it
                results.filter { r -> r !== keep }.forEach { r -> r.recycle() }
                results.clear(); resultSeeds.clear()
                canvas.setImage(keep)
                stylizeSource?.recycle()
                stylizeSource = keep.copy(Bitmap.Config.ARGB_8888, false)
                updateUi()
                toast("Result is now the input image")
            }
        }
        btnLastSeed.setOnClickListener {
            val s = (if (mode != 0) createSeeds.getOrNull(createIndex) else resultSeeds.getOrNull(resultIndex)) ?: lastSeed
            if (s >= 0) editSeed.setText(s.toString())
        }
        findViewById<Button>(R.id.btnChooseModel).setOnClickListener { pickModel() }
        findViewById<Button>(R.id.btnDlAbsReal).setOnClickListener { if (!busy) onCheckpointDownloadOrSelect(ModelDownloader.checkpoints.first { it.id == "absreal181" }) }
        findViewById<Button>(R.id.btnDlRv6).setOnClickListener { if (!busy) onCheckpointDownloadOrSelect(ModelDownloader.checkpoints.first { it.id == "rv6" }) }
        findViewById<Button>(R.id.btnDlRv51).setOnClickListener { if (!busy) onCheckpointDownloadOrSelect(ModelDownloader.checkpoints.first { it.id == "rv51" }) }
        findViewById<Button>(R.id.btnDlDelib).setOnClickListener { if (!busy) onCheckpointDownloadOrSelect(ModelDownloader.checkpoints.first { it.id == "delib6" }) }
        findViewById<Button>(R.id.btnDlSam).setOnClickListener { if (!busy) confirmDownloadSam() }
        findViewById<Button>(R.id.btnDlRmbg).setOnClickListener { if (!busy) confirmDownloadSpec(ModelDownloader.birefnetLite) }
        findViewById<Button>(R.id.btnDlHairParser).setOnClickListener { if (!busy) confirmDownloadSpec(ModelDownloader.faceParser) }
        findViewById<Button>(R.id.btnDlLama).setOnClickListener { if (!busy) confirmDownloadSpec(ModelDownloader.lamaInpaint) }
        findViewById<Button>(R.id.btnDlDetailer).setOnClickListener { if (!busy) confirmDownloadDetailer() }
        findViewById<Button>(R.id.btnDlUpscaler).setOnClickListener { if (!busy) confirmDownloadSpec(ModelDownloader.esrganX2) }
        findViewById<Button>(R.id.btnDlOpenPose).setOnClickListener { if (!busy) confirmDownloadSpec(ModelDownloader.openposeControlNet) }
        findViewById<Button>(R.id.btnClearOpenPose).setOnClickListener {
            if (busy) return@setOnClickListener
            try { SdNative.unloadControlNet() } catch (_: Throwable) { }
            openPoseLoaded = false
            canvas.posePoints = null
            canvas.poseMode = false
            toast("OpenPose ControlNet unloaded")
            updateUi()
        }
        btnAutoMask.setOnClickListener { if (!busy && !restoringBlocks()) toggleAutoTapMask() }
        btnRemoveBg.setOnClickListener { if (!busy && !restoringBlocks()) startRemoveBackground() }
        btnHairTryOn.setOnClickListener { if (!busy && !restoringBlocks()) openHairStyleStudio() }
        btnLamaErase.setOnClickListener { if (!busy && !restoringBlocks()) startLamaErase() }
        btnMagicEraser.setOnClickListener {
            if (busy || restoringBlocks()) return@setOnClickListener
            if (!canvas.hasMask()) {
                toast("Paint over the object you want to erase first")
                return@setOnClickListener
            }
            editPrompt.setText("clean background, empty space, seamless object removal, photorealistic background")
            editNegative.setText("blurry, artifacts, deformed, residual object")
            editStrength.setText("1.0")
            toast("Magic Eraser prompt set! Tap Generate")
            generate()
        }
        btnPoseMode.setOnClickListener { if (!busy && !restoringBlocks()) togglePoseDragMode() }
        btnPosePreset.setOnClickListener { if (!busy && !restoringBlocks()) showPosePresetDialog() }
        btnFixDetail.setOnClickListener { if (!busy && !restoringBlocks()) runManualFaceHandFix() }
        btnUpscale.setOnClickListener { if (!busy && !restoringBlocks()) runManualUpscale() }
        canvas.onTapSegment = { imgX, imgY, erase -> runTapSegment(imgX, imgY, erase) }
        findViewById<Button>(R.id.btnDlLora).setOnClickListener { if (!busy) confirmDownloadSpec(ModelDownloader.lcmLora) }
        findViewById<Button>(R.id.btnDlMotion).setOnClickListener { if (!busy) confirmDownloadSpec(ModelDownloader.motionModule) }
        findViewById<Button>(R.id.btnDlDescribe).setOnClickListener { if (!busy) confirmDownloadDescribe() }
        findViewById<Button>(R.id.btnDlTurnip).setOnClickListener { if (!busy) confirmDownloadSpec(ModelDownloader.turnipDriver) }
        btnLoadModel.setOnClickListener { loadModel() }
        findViewById<Button>(R.id.btnRestore).setOnClickListener { toggleRestore() }
        findViewById<Button>(R.id.btnCheckpoints).setOnClickListener { if (!busy) showCheckpoints() }
        findViewById<Button>(R.id.btnPresets).setOnClickListener { if (!busy) showPresets() }
        findViewById<Button>(R.id.btnDescribe).setOnClickListener { if (!busy) startDescribe() }
        findViewById<Button>(R.id.btnDescribeFiles).setOnClickListener {
            if (busy) return@setOnClickListener
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_DESCRIBE_FILES)
        }
        findViewById<Button>(R.id.btnDescribeRemove).setOnClickListener {
            if (busy) return@setOnClickListener
            Describer.remove(this)
            appendLog("Describe model files removed.")
            updateUi()
        }
        findViewById<Button>(R.id.btnSavePreset).setOnClickListener { if (!busy) askSavePreset() }
        findViewById<Button>(R.id.btnChooseLora).setOnClickListener { pickFile(REQ_LORA) }
        findViewById<Button>(R.id.btnInstallDriver).setOnClickListener { if (!busy) pickFile(REQ_DRIVER) }
        findViewById<Button>(R.id.btnRemoveDriver).setOnClickListener {
            if (busy) return@setOnClickListener
            GpuDriver.remove(this)
            updateUi()
            appendLog("Custom GPU driver removed. Close and reopen the app to go back to the system driver.")
        }
        findViewById<Button>(R.id.btnClearLora).setOnClickListener {
            if (busy || loraFile == null) return@setOnClickListener
            val removedLcm = loraFile?.name?.contains("lcm", ignoreCase = true) == true
            loraFile?.delete()
            loraFile = null
            savePrefs()
            if (!removedLcm) {
                appendLog("LoRA removed.")
            } else if (isLcmSetup()) {
                appendLog("LoRA removed. The loaded model is an LCM model, so keep LCM, about 6 steps and CFG 1.0.")
            } else {
                applyNormalSettings()
                appendLog("LoRA removed. Settings switched to Euler a, 20 steps, CFG 7 for a normal model.")
            }
            updateUi()
        }
        findViewById<Button>(R.id.btnCopyLog).setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("StableAndroid log", logBuffer.toString()))
            toast("Log copied")
        }
    }

    private val btnLastSeed: Button get() = findViewById(R.id.btnLastSeed)

    // ---------------------------------------------------------------- prefs

    private fun restorePrefs() {
        mode = prefs.getInt("mode", 0)
        loadPromptsFor(mode)
        editSteps.setText(prefs.getString("steps", "20"))
        editCfg.setText(prefs.getString("cfg", "7"))
        editSeed.setText(prefs.getString("seed", "-1"))
        editImages.setText(prefs.getString("images", "1"))
        editClipSkip.setText(prefs.getString("clipSkip", "-1"))
        val cores = try { SdNative.physicalCores() } catch (t: Throwable) { 4 }
        editThreads.setText(prefs.getString("threads", cores.coerceIn(1, 4).toString()))
        spinSampler.setSelection(prefs.getInt("sampler", 0))
        spinScheduler.setSelection(prefs.getInt("scheduler", 2))
        spinSize.setSelection(prefs.getInt("size", 1))
        spinArea.setSelection(prefs.getInt("area", 0))
        spinWeights.setSelection(prefs.getInt("weights", 0))
        spinCompute.setSelection(prefs.getInt("compute", 0))
        chkGpuSafe.isChecked = prefs.getBoolean("gpuSafe", true)
        findViewById<CheckBox>(R.id.chkGpuF32).apply {
            isChecked = prefs.getBoolean("gpuF32", false)
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("gpuF32", on).apply()
                toast("Close and reopen the app for this to take effect")
            }
        }
        chkGpuSafe.setOnCheckedChangeListener { _, on ->
            prefs.edit().putBoolean("gpuSafe", on).apply()
            toast("Close and reopen the app for this to take effect")
        }
        spinStyle.setSelection(prefs.getInt("style", 0))
        spinTxtSize.setSelection(prefs.getInt("txtSize", 0))
        chkBlend.isChecked = prefs.getBoolean("blend", true)
        findViewById<CheckBox>(R.id.chkColorMatch).isChecked = prefs.getBoolean("colorMatch", false)
        // Looked up here, not inside apply{}: there findViewById would search inside the SeekBar.
        val featherLabel: TextView = findViewById(R.id.txtFeather)
        findViewById<SeekBar>(R.id.seekFeather).apply {
            progress = prefs.getInt("feather", 16)
            val label = featherLabel
            fun show(p: Int) { label.text = "Edge feather: " + when { p < 5 -> "sharp"; p < 25 -> "normal"; p < 60 -> "soft"; else -> "very soft" } }
            show(progress)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) = show(p)
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        chkFlash.isChecked = prefs.getBoolean("flash", true)
        chkMmap.isChecked = prefs.getBoolean("mmap", false)
        chkTiling.isChecked = prefs.getBoolean("tiling", true)
        chkFastVae.isChecked = prefs.getBoolean("fastVae", false)
        findViewById<CheckBox>(R.id.chkSharpen).isChecked = prefs.getBoolean("sharpen", false)
        findViewById<CheckBox>(R.id.chkAutoSave).isChecked = false
        chkAutoDetailer.isChecked = prefs.getBoolean("autoDetailer", false)
        editControlStrength.setText(prefs.getString("controlStrength", "0.85"))
        editLoraStrength.setText(prefs.getString("loraStrength", "1.0"))
        prefs.getString("loraPath", null)?.let { p ->
            val f = File(p)
            if (f.exists()) loraFile = f
        }
        activeEngine = prefs.getString("activeEngine", "sdcpp") ?: "sdcpp"
        selectedNpuModelId = prefs.getString("selectedNpuModelId", "rv_hyper_npu") ?: "rv_hyper_npu"
        expandedFeatureCard = prefs.getInt("expandedFeatureCard", 0)
        featureCardsExpanded.fill(true)
        editNpuSteps.setText(prefs.getString("npuSteps", "10"))
        editNpuCfg.setText(prefs.getString("npuCfg", "2.0"))
        editNpuDenoise.setText(prefs.getString("npuDenoise", "0.85"))
        chkNpuOnlyMasked.isChecked = prefs.getBoolean("npuOnlyMasked", true)
        turboEnabled = prefs.getBoolean("turboEnabled", false)
        turboTier = prefs.getInt("turboTier", if (turboEnabled) 2 else 0).coerceIn(0, 2)
        turboEnabled = turboTier > 0
        syncingTurbo = true; chkTurbo.isChecked = turboEnabled; syncingTurbo = false
        prefs.getString("modelPath", null)?.let { p ->
            val f = File(p)
            if (f.exists()) modelFile = f
        }
        // Keep v11TuningApplied flagged without disabling Fast VAE (TAESD is enabled in v25 speed defaults).
        if (!prefs.getBoolean("v11TuningApplied", false)) {
            findViewById<CheckBox>(R.id.chkColorMatch).isChecked = false
            prefs.edit().putBoolean("v11TuningApplied", true).apply()
            savePrefs()
        }
        applyFeatureCardExpansion()
    }

    private fun savePrefs() {
        prefs.edit()
            .putString(promptKey(mode), editPrompt.text.toString())
            .putString(negativeKey(mode), editNegative.text.toString())
            .putString("steps", editSteps.text.toString())
            .putString("cfg", editCfg.text.toString())
            .putString(strengthKey(mode), editStrength.text.toString())
            .putString("seed", editSeed.text.toString())
            .putString("images", editImages.text.toString())
            .putString("clipSkip", editClipSkip.text.toString())
            .putString("threads", editThreads.text.toString())
            .putInt("sampler", spinSampler.selectedItemPosition)
            .putInt("scheduler", spinScheduler.selectedItemPosition)
            .putInt("size", spinSize.selectedItemPosition)
            .putInt("area", spinArea.selectedItemPosition)
            .putInt("weights", spinWeights.selectedItemPosition)
            .putInt("compute", spinCompute.selectedItemPosition)
            .putInt("style", spinStyle.selectedItemPosition)
            .putInt("txtSize", spinTxtSize.selectedItemPosition)
            .putInt("mode", mode)
            .putBoolean("blend", chkBlend.isChecked)
            .putBoolean("colorMatch", findViewById<CheckBox>(R.id.chkColorMatch).isChecked)
            .putInt("feather", findViewById<SeekBar>(R.id.seekFeather).progress)
            .putBoolean("flash", chkFlash.isChecked)
            .putBoolean("mmap", chkMmap.isChecked)
            .putBoolean("tiling", chkTiling.isChecked)
            .putBoolean("fastVae", chkFastVae.isChecked)
            .putBoolean("sharpen", findViewById<CheckBox>(R.id.chkSharpen).isChecked)
            .putBoolean("autoSave", findViewById<CheckBox>(R.id.chkAutoSave).isChecked)
            .putBoolean("autoDetailer", chkAutoDetailer.isChecked)
            .putString("controlStrength", editControlStrength.text.toString())
            .putString("modelPath", modelFile?.absolutePath)
            .putString("loraPath", loraFile?.absolutePath)
            .putString("loraStrength", editLoraStrength.text.toString())
            .putBoolean("turboEnabled", turboEnabled)
            .putInt("turboTier", turboTier)
            .putString("activeEngine", activeEngine)
            .putString("selectedNpuModelId", selectedNpuModelId)
            .putInt("expandedFeatureCard", expandedFeatureCard)
            .putString("npuSteps", editNpuSteps.text.toString())
            .putString("npuCfg", editNpuCfg.text.toString())
            .putString("npuDenoise", editNpuDenoise.text.toString())
            .putBoolean("npuOnlyMasked", chkNpuOnlyMasked.isChecked)
            .apply()
    }

    // ---------------------------------------------------------------- pickers

    @Deprecated("Activity result API without AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && requestCode == REQ_DESCRIBE_FILES && data != null) {
            val uris = mutableListOf<Uri>()
            data.clipData?.let { c -> for (i in 0 until c.itemCount) uris += c.getItemAt(i).uri }
            if (uris.isEmpty()) data.data?.let { uris += it }
            installDescribeFiles(uris)
            return
        }
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_DESCRIBE_IMAGE -> thread {
                try {
                    val bmp = ImageOps.load(contentResolver, uri, 1024)
                    ui.post { runDescribe(bmp, recycleAfter = true) }
                } catch (t: Throwable) { ui.post { toast("Couldn't open image: ${t.message}") } }
            }
            REQ_IMAGE -> openImage(uri)
            REQ_STYLE_IMAGE -> openStylizeImage(uri)
            REQ_MODEL -> importModel(uri)
            REQ_LORA -> importLora(uri)
            REQ_DRIVER -> installDriver(uri)
            REQ_MOTION -> importMotion(uri)
            REQ_RESTORE_EDITED -> {
                pendingRestoreEdited = uri
                toast("Now choose the original photo it was made from")
                pickImage(REQ_RESTORE_ORIGINAL)
            }
            REQ_RESTORE_ORIGINAL -> {
                val edited = pendingRestoreEdited
                pendingRestoreEdited = null
                if (edited != null) restoreFromFiles(edited, uri)
            }
            REQ_MODEL_FOLDER -> {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Throwable) { }
                prefs.edit().putString("modelFolder", uri.toString()).apply()
                showCheckpoints()
            }
            REQ_MOBILE_UPLOAD_SINGLE -> handleMobileSingleFilePicked(uri)
            REQ_MOBILE_IMPORT_FOLDER -> {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Throwable) { }
                handleMobileFolderImportPicked(uri)
            }
            REQ_SAVE_CUSTOM_FOLDER -> {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (_: Throwable) { }
                prefs.edit().putString("customGalleryTreeUri", uri.toString()).apply()
                saveResultToCustomFolder(uri, pendingSaveGalleryBitmap)
                pendingSaveGalleryBitmap = null
            }
        }
    }

    private fun pickImage(req: Int) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, req)
    }

    private fun pickModel() = pickFile(REQ_MODEL)

    private fun pickFile(req: Int) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, req)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra("inpaint_cloud_api")?.takeIf { it.isNotBlank() }?.let {
            GirlsCloudBridge.apiBaseOverride = it
        }
        intent.getStringExtra("inpaint_custom_chars_json")?.takeIf { it.isNotBlank() }?.let {
            GirlsCloudBridge.syncedCustomCharsJson = it
        }
        intent.getStringExtra("inpaint_photo_styles_json")?.takeIf { it.isNotBlank() }?.let {
            GirlsCloudBridge.syncedPhotoStylesJson = it
        }
        intent.getStringExtra("inpaint_source_url")?.takeIf { it.startsWith("http") }?.let { urlStr ->
            txtStatus.text = "Loading photo from Girls Cloud…"
            thread(name = "intent-cloud-photo") {
                try {
                    val bmp = GirlsCloudBridge.downloadBitmap(urlStr, 2048)
                    ui.post { setUnifiedSourceBitmap(bmp, false) }
                } catch (t: Throwable) {
                    ui.post { toast("Could not load photo: ${t.message}") }
                }
            }
            return
        }
        intent.getStringExtra("inpaint_source_uri")?.takeIf { it.isNotBlank() }?.let { uriStr ->
            try {
                openImage(Uri.parse(uriStr))
                return
            } catch (_: Throwable) { }
        }
        if (intent.action != Intent.ACTION_SEND) return
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        uri?.let {
            if (mode == 2) switchMode(0)
            if (mode == 3) { openStylizeImage(it); return }
            if (mode == 1) openStylizeImage(it) else openImage(it)
        }
    }

    private fun pickUnifiedImage() {
        if (mode == 0) pickImage(REQ_IMAGE) else pickImage(REQ_STYLE_IMAGE)
    }

    private fun setUnifiedSourceBitmap(bmp: Bitmap, fromStylize: Boolean) {
        if (canvas.restoring) {
            canvas.finishRestore()?.recycle()
            restoreOrigTemp?.recycle(); restoreOrigTemp = null
        }
        clearResults()
        clearCreateResults()
        val copyForStylize = bmp.copy(Bitmap.Config.ARGB_8888, false)
        stylizeSource?.recycle()
        stylizeSource = copyForStylize
        canvas.setImage(bmp)
        refreshStylizePreview()
        txtStatus.text = if (mode == 1 || fromStylize && mode != 0)
            "Photo ${bmp.width}×${bmp.height} ready. Enter prompt & tap Direct Edit."
        else
            "Photo ${bmp.width}×${bmp.height} ready. Paint mask over area to edit."
        updateUi()
    }

    private val explicitBodySizeRegex = Regex(
        """\b(slim|slimmer|lean|skinny|petite|thin|slender|toned|athletic|muscular|average|average\s+body|chubby|heavy|heavy-set|heavyset|thick|curvy|voluptuous|plump|bbw|plus[\s-]?size|full[\s-]?figured|fuller|stout|overweight|fat|obese|stocky|hour[\s-]?glass|pear[\s-]?shaped|wide\s+hips|big\s+hips|thick\s+thighs|heavy\s+thighs|slender\s+thighs|thin\s+legs|thick\s+legs|fat\s+thighs|narrow\s+waist|tiny\s+waist|thick\s+waist|big\s+belly|flat\s+belly|flat\s+stomach|muffin\s+top|lower\s+belly|pot\s+belly)\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Rule requested by user:
     * - If the user explicitly wrote body size keywords in the prompt, follow the prompt as-is.
     * - If the prompt has NO explicit size keywords and a source photo exists, lock body build
     *   to match the source photo's actual torso & limb proportions instead of drifting lean.
     */
    private fun applyBodySizeLogic(rawPrompt: String, hasSource: Boolean): String {
        val clean = rawPrompt.trim()
        if (!hasSource || clean.isEmpty()) return clean
        if (explicitBodySizeRegex.containsMatchIn(clean)) return clean
        return "$clean, same body build as source photo, matching torso and limb thickness, consistent natural body proportions"
    }

    private fun stripPoseWords(prompt: String, stripStanding: Boolean, stripSitting: Boolean): String {
        var s = prompt
        if (stripStanding) {
            s = s.replace(Regex("""\bstanding(\s+pose)?\b""", RegexOption.IGNORE_CASE), "")
        }
        if (stripSitting) {
            s = s.replace(Regex("""\b(sitting|seated)(\s+pose)?\b""", RegexOption.IGNORE_CASE), "")
        }
        return s.replace(Regex(""",\s*,"""), ",")
            .replace(Regex("""^\s*,\s*|\s*,\s*$"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    private fun updatePromptForExpand(option: Int, currentPrompt: String): String {
        val cur = currentPrompt.trim()
        return when (option) {
            0 -> {
                // Full Body 100% Head-to-Foot (Standing)
                val base = stripPoseWords(cur, stripStanding = false, stripSitting = true)
                if (base.isEmpty()) {
                    "head to foot full body portrait, standing pose, legs, knees, ankles, bare feet visible, matching skin tone and lighting, photorealistic"
                } else base
            }
            1 -> {
                // Sitting Pose
                val base = stripPoseWords(cur, stripStanding = true, stripSitting = false)
                when {
                    base.isEmpty() ->
                        "full body portrait, sitting pose, bent knees, thighs, calves, bare feet visible, relaxed posture, matching skin tone and lighting, photorealistic"
                    !Regex("""\b(sit|sitting|seated)\b""", RegexOption.IGNORE_CASE).containsMatchIn(base) ->
                        "sitting pose, bent knees, thighs and legs visible, $base"
                    else -> base
                }
            }
            2 -> {
                // Pose Change (Lying / Sleeping / Legs Spread)
                val base = stripPoseWords(cur, stripStanding = true, stripSitting = true)
                when {
                    base.isEmpty() ->
                        "full body portrait, lying on bed, sleeping pose, legs spread wide, bare feet visible, matching skin tone and lighting, photorealistic"
                    !Regex("""\b(lying|sleep|sleeping|reclining|spread)\b""", RegexOption.IGNORE_CASE).containsMatchIn(base) ->
                        "lying pose, sleeping, legs spread, full body, $base"
                    else -> base
                }
            }
            3 -> {
                // Bottom +60% Neutral (never force standing!)
                if (cur.isEmpty()) {
                    "full body portrait, matching body pose and proportions, legs, matching skin tone and lighting, photorealistic"
                } else cur
            }
            else -> {
                if (cur.isEmpty()) "natural framing, matching skin tone and lighting, photorealistic" else cur
            }
        }
    }

    private fun showExpandDialog() {
        if ((canvas.image ?: stylizeSource) == null) { toast("Upload a Source Image first"); return }
        val options = arrayOf(
            "Full Body 100% · Head-to-Foot (+110% ↓, +20% sides)",
            "Sitting Pose · Full Body (+65% ↓, +35% sides)",
            "Pose Change · Lying / Sleeping / Legs Spread (Wide)",
            "Expand Bottom +60% (Neutral · Keeps Sitting/Heavy)",
            "Zoom Out All Sides +30%",
        )
        var chosen = 0
        android.app.AlertDialog.Builder(this)
            .setTitle("Expand Canvas / Pose (Outpaint)")
            .setSingleChoiceItems(options, 0) { _, which -> chosen = which }
            .setPositiveButton("Expand Now") { _, _ -> expandCanvas(chosen) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun expandCanvas(option: Int) {
        val rawSrc = canvas.image ?: stylizeSource ?: return
        if (canvas.restoring) {
            canvas.finishRestore()?.recycle()
            restoreOrigTemp?.recycle(); restoreOrigTemp = null
        }
        clearResults()
        clearCreateResults()

        val rawW = rawSrc.width
        val rawH = rawSrc.height
        val targetPadT = when (option) {
            0, 1 -> (rawH * 0.05f).toInt().coerceAtLeast(12)
            2 -> (rawH * 0.35f).toInt().coerceAtLeast(48)
            4 -> (rawH * 0.30f).toInt().coerceAtLeast(32)
            else -> 0
        }
        val targetPadB = when (option) {
            0 -> (rawH * 1.10f).toInt().coerceAtLeast(96)
            1 -> (rawH * 0.65f).toInt().coerceAtLeast(72)
            2 -> (rawH * 0.85f).toInt().coerceAtLeast(84)
            3 -> (rawH * 0.60f).toInt().coerceAtLeast(64)
            else -> (rawH * 0.30f).toInt().coerceAtLeast(32)
        }
        val estH = rawH + targetPadT + targetPadB
        val minPadSide = when (option) {
            0 -> (rawW * 0.20f).toInt().coerceAtLeast(24)
            1 -> (rawW * 0.35f).toInt().coerceAtLeast(40)
            2 -> (rawW * 0.55f).toInt().coerceAtLeast(56)
            3 -> (rawW * 0.15f).toInt().coerceAtLeast(20)
            else -> (rawW * 0.30f).toInt().coerceAtLeast(32)
        }
        // Guarantee enough horizontal canvas width so Sitting/Spread/Heavy bodies aren't squeezed into vertical skinny legs
        val minRatioWH = when (option) {
            0 -> 0.52f
            1 -> 0.72f
            2 -> 0.92f
            3 -> 0.55f
            else -> 0f
        }
        val minWidthNeeded = (estH * minRatioWH).toInt()
        val extraSide = maxOf(0, (minWidthNeeded - (rawW + 2 * minPadSide)) / 2)
        val targetPadL = minPadSide + extraSide
        val targetPadR = targetPadL

        val estW = rawW + targetPadL + targetPadR
        val maxSide = 1280f
        val down = if (maxOf(estW, estH) > maxSide) maxSide / maxOf(estW, estH) else 1f
        val srcW = maxOf(64, (rawW * down).toInt())
        val srcH = maxOf(64, (rawH * down).toInt())
        val padL = (targetPadL * down).toInt()
        val padR = (targetPadR * down).toInt()
        val padT = (targetPadT * down).toInt()
        val padB = maxOf(32, (targetPadB * down).toInt())
        val newW = srcW + padL + padR
        val newH = srcH + padT + padB

        val scaledSrc = if (srcW == rawW && srcH == rawH) rawSrc else Bitmap.createScaledBitmap(rawSrc, srcW, srcH, true)
        val expanded = Bitmap.createBitmap(newW, newH, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(expanded)

        // Smooth ambient lighting backdrop without sharp vertical garment/hip mirroring
        // (sharp mirrored vertical lines previously tricked SD into drawing upright standing legs)
        val tinyAmbient = Bitmap.createScaledBitmap(scaledSrc, 12, 12, true)
        val ambientPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        c.drawBitmap(tinyAmbient, null, android.graphics.Rect(0, 0, newW, newH), ambientPaint)
        tinyAmbient.recycle()

        // Gentle atmospheric veil on padded canvas margins for clean blending
        val veil = Paint().apply { color = Color.argb(65, 18, 16, 22) }
        c.drawRect(0f, 0f, newW.toFloat(), newH.toFloat(), veil)

        // Draw original photo crisply in place
        c.drawBitmap(scaledSrc, padL.toFloat(), padT.toFloat(), null)
        if (scaledSrc !== rawSrc) scaledSrc.recycle()

        // Build ALPHA_8 mask covering all padded areas + ~4% overlap into original edge for seamless blend
        val maskBmp = Bitmap.createBitmap(newW, newH, Bitmap.Config.ALPHA_8)
        val mc = android.graphics.Canvas(maskBmp)
        val mp = Paint().apply { color = Color.WHITE }
        val overlap = maxOf(16, (minOf(srcW, srcH) * 0.04f).toInt())
        if (padB > 0) mc.drawRect(0f, (padT + srcH - overlap).toFloat(), newW.toFloat(), newH.toFloat(), mp)
        if (padT > 0) mc.drawRect(0f, 0f, newW.toFloat(), (padT + overlap).toFloat(), mp)
        if (padL > 0) mc.drawRect(0f, 0f, (padL + overlap).toFloat(), newH.toFloat(), mp)
        if (padR > 0) mc.drawRect((padL + srcW - overlap).toFloat(), 0f, newW.toFloat(), newH.toFloat(), mp)

        val copyForStylize = expanded.copy(Bitmap.Config.ARGB_8888, false)
        stylizeSource?.recycle()
        stylizeSource = copyForStylize
        canvas.setImageWithMask(expanded, maskBmp)
        maskBmp.recycle()

        // Auto-tune for seamless Outpainting
        spinArea.setSelection(1) // Whole image so model sees full body proportions & face
        editStrength.setText(if (option == 2 && mode == 1) "0.82" else "1.0")
        updateDenoiseButtons()
        findViewById<SeekBar>(R.id.seekFeather).progress = 26
        val updatedPrompt = updatePromptForExpand(option, editPrompt.text.toString())
        if (updatedPrompt != editPrompt.text.toString().trim()) {
            editPrompt.setText(updatedPrompt)
            renderPromptChips()
        }
        savePrefs()
        refreshStylizePreview()
        val label = when (option) {
            0 -> "Head-to-Foot 100%"
            1 -> "Sitting Full Body"
            2 -> "Wide Pose Change"
            3 -> "Bottom +60% Neutral"
            else -> "All Sides +30%"
        }
        txtStatus.text = if (mode == 1) {
            "Expanded ($label · ${newW}×${newH}) · Tap Direct Edit"
        } else {
            "Expanded ($label · ${newW}×${newH}) · Area: Whole image · Tap Inpaint"
        }
        appendLog("Outpaint expand applied: $label (${rawW}×${rawH} → ${newW}×${newH}), Area=Whole image")
        toast("Expanded $label!")
        updateUi()

        if (option == 2 && mode == 0) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Switch to Direct Edit for Pose Change?")
                .setMessage(
                    "In Mask Inpaint, the unmasked upper body stays upright in place.\n\n" +
                    "To change a half-body portrait into Lying / Sleeping / Legs Spread, switch to Direct Edit (Denoise 0.82) so the whole body can re-pose on the wide canvas."
                )
                .setPositiveButton("Switch to Direct Edit (0.82)") { _, _ ->
                    switchMode(1)
                    editStrength.setText("0.82")
                    updateDenoiseButtons()
                    savePrefs()
                    txtStatus.text = "Wide Pose canvas ready in Direct Edit (Denoise 0.82) · Tap Direct Edit"
                }
                .setNegativeButton("Keep Mask Inpaint", null)
                .show()
        }
    }

    private fun openStylizeImage(uri: Uri) {
        thread {
            try {
                val bmp = ImageOps.load(contentResolver, uri)
                ui.post { setUnifiedSourceBitmap(bmp, fromStylize = true) }
            } catch (t: Throwable) {
                ui.post { toast("Couldn't open image: ${t.message}") }
            }
        }
    }

    private fun clearCreateResults() {
        comparingOutput = false
        canvas.preview = null
        canvas.previewOriginal = null
        imgOutputPreview.bitmap = null
        imgOutputPreview.visibility = View.INVISIBLE
        lastOutputBitmapRef = null
        createResults.forEach { it.recycle() }
        createResults.clear(); createSeeds.clear(); createIndex = 0
    }

    /** Stylize tab: show the current result (hold to see the photo), or the photo itself. */
    private fun refreshStylizePreview() {
        if (mode == 0) return
        val res = createResults.getOrNull(createIndex)
        val src = if (mode == 1 || mode == 3) (stylizeSource ?: canvas.image) else null
        canvas.preview = res ?: src
        canvas.previewOriginal = if (res != null) src else null
    }

    private fun openImage(uri: Uri) {
        thread {
            try {
                val bmp = ImageOps.load(contentResolver, uri)
                ui.post { setUnifiedSourceBitmap(bmp, fromStylize = false) }
            } catch (t: Throwable) {
                ui.post { toast("Couldn't open image: ${t.message}") }
            }
        }
    }

    // ---------------------------------------------------------------- model

    private fun importModel(uri: Uri) {
        if (busy) return
        val (name, size) = ModelStore.queryName(this, uri)
        appendLog("Chosen: $name" + if (size > 0) " (${ModelStore.gb(size)})" else "")
        setBusy(true, "Copying $name into app storage…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread(name = "sd-import") {
            try {
                // Release the old model before deleting its file.
                SdNative.freeModel()
                ui.post { loadedModelName = null }
                val file = ModelStore.import(this, uri, "models", keepOthers = true) { copied, total ->
                    ui.post {
                        if (total > 0) {
                            progress.isIndeterminate = false
                            progress.max = 1000
                            progress.progress = (copied * 1000 / total).toInt()
                            txtStatus.text = "Copying model… ${ModelStore.gb(copied)} / ${ModelStore.gb(total)}"
                        } else {
                            txtStatus.text = "Copying model… ${ModelStore.gb(copied)}"
                        }
                    }
                }
                ui.post {
                    modelFile = file
                    savePrefs()
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    setBusy(false, "Model copied")
                    loadModel()
                }
            } catch (t: Throwable) {
                ui.post {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    setBusy(false, "Copy failed: ${t.message}")
                }
            }
        }
    }

    private fun importLora(uri: Uri) {
        if (busy) return
        val (name, size) = ModelStore.queryName(this, uri)
        if (size > 1024L * 1024 * 1024) {
            toast("That file is over 1 GB, so it looks like a full model, not a LoRA")
            return
        }
        setBusy(true, "Copying LoRA $name…")
        thread(name = "sd-lora-import") {
            try {
                val file = ModelStore.import(this, uri, "loras") { _, _ -> }
                ModelStore.checkFile(file)?.let { file.delete(); throw IllegalStateException(it) }
                ui.post {
                    loraFile = file
                    appendLog("LoRA: ${file.name} (${file.length() / (1024 * 1024)} MB). It is applied on the next run.")
                    if (file.name.contains("lcm", ignoreCase = true)) {
                        spinSampler.setSelection(samplers.indexOfFirst { it.label == "LCM" })
                        spinScheduler.setSelection(0)
                        editSteps.setText("6")
                        editCfg.setText("1.0")
                        appendLog("LCM LoRA detected: set sampler LCM, 6 steps, CFG 1.0.")
                    } else {
                        appendLog("If this is an LCM LoRA, set Sampler to LCM, Steps to 6 and CFG to 1.0 yourself " +
                            "(the file name doesn't say, so the settings were left alone).")
                    }
                    savePrefs()
                    setBusy(false, "LoRA ready")
                }
            } catch (t: Throwable) {
                ui.post { setBusy(false, "LoRA failed: ${t.message}") }
            }
        }
    }

    private fun installDriver(uri: Uri) {
        thread {
            try {
                val info = GpuDriver.install(this, uri)
                prefs.edit().putBoolean("driverEnabled", true).apply()
                ui.post {
                    appendLog("Installed GPU driver: ${info.name}. Close and reopen the app, then choose " +
                        "Run on: GPU (Vulkan) and tap Load.")
                    toast("Driver installed. Close and reopen the app to use it.")
                    updateUi()
                }
            } catch (t: Throwable) {
                ui.post { appendLog("E Driver install failed: ${t.message}"); toast("Driver install failed: ${t.message}") }
            }
        }
    }

    private fun loraStrength() = (editLoraStrength.text.toString().toFloatOrNull() ?: 1f).coerceIn(-2f, 2f)

    private fun loadModel() {
        val file = modelFile ?: run { toast("Choose a model file first"); return }
        if (busy) return
        val threads = editThreads.text.toString().toIntOrNull() ?: 4
        val wtype = (spinWeights.selectedItem as Choice).value
        val flash = chkFlash.isChecked
        val mmap = chkMmap.isChecked
        val computeMode = (spinCompute.selectedItem as Choice).value
        val fastVae = chkFastVae.isChecked
        val videoTabAtLoad = mode == 3
        if (videoTabAtLoad && motionFile() == null) toast("No motion module chosen yet, so video won't work until you add one")
        // ggml looks at the GPU while loading even for CPU runs, so a custom driver counts as "in use".
        val wantGpu = computeMode != 0
        if (customDriverActive) markGpuInFlight(true)
        val name = file.name
        setBusy(true, if (wantGpu) "Loading $name on the GPU…" else "Loading $name…")
        val started = System.currentTimeMillis()
        thread(name = "sd-load") {
            try {
                ModelStore.checkFile(file)?.let { throw IllegalStateException(it) }
                SdNative.freeModel()
                var backend = "cpu"
                var gpuName = ""
                if (wantGpu) {
                    markGpuInFlight(true)
                    val devices = SdNative.listDevices().lines().filter { it.isNotBlank() }
                    ui.post { appendLog("Devices:\n" + devices.joinToString("\n") { "  " + it.replace('\t', ' ') }) }
                    val vk = devices.firstOrNull { it.startsWith("vulkan", ignoreCase = true) }
                    if (vk != null) {
                        val dev = vk.substringBefore('\t').lowercase()
                        backend = when (computeMode) {
                            2 -> "all=$dev,vae=cpu"
                            3 -> "all=cpu,diffusion=$dev"
                            else -> dev
                        }
                        gpuName = vk.substringAfter('\t', "")
                    } else {
                        ui.post { appendLog("No usable Vulkan GPU found. Using the CPU instead.") }
                    }
                }
                val taesd = if (fastVae) taesdFile()?.absolutePath else null
                if (fastVae && taesd == null) ui.post { appendLog("Fast VAE file missing from this build; using the normal VAE.") }
                // The motion module costs memory, so it is only loaded when Load is tapped on the Video tab.
                val motion = if (videoTabAtLoad) motionFile()?.absolutePath else null
                val version = SdNative.loadModel(file.absolutePath, null, threads, wtype, flash, mmap, backend, taesd, motion)
                loadedWithMotion = motion != null
                loadedWithTae = taesd != null
                loadedIsInpaint = version.contains("Inpaint", ignoreCase = true)
                markGpuInFlight(false)
                loadedBackend = backend
                val secs = (System.currentTimeMillis() - started) / 1000
                ui.post {
                    loadedModelName = name
                    val where = if (backend == "cpu") "CPU" else "GPU ${gpuName.ifEmpty { backend }}"
                    setBusy(false, "Loaded $version on $where in ${secs}s" + if (loadedWithTae) " · fast VAE" else "")
                    if (name.contains("lcm", ignoreCase = true) && prefs.getString("autoTuned", null) != name) {
                        prefs.edit().putString("autoTuned", name).apply()
                        spinSampler.setSelection(samplers.indexOfFirst { it.label == "LCM" })
                        spinScheduler.setSelection(0)
                        editSteps.setText("6")
                        editCfg.setText("1.5")
                        appendLog("LCM model detected: set sampler LCM, 6 steps, CFG 1.5 (LCM models need 4–8 steps and CFG 1–2).")
                    }
                    if (!version.contains("Inpaint", ignoreCase = true)) {
                        appendLog("Note: \"$version\" isn't an inpainting model. It will still repaint the " +
                            "masked area, but an SD 1.5 *inpainting* checkpoint blends far better (use Denoise ~0.6–0.8).")
                        if (mode == 0) editStrength.setText("0.75")
                        else prefs.edit().putString(strengthKey(0), "0.75").apply()
                    }
                    updateUi()
                }
            } catch (t: Throwable) {
                markGpuInFlight(false)
                ui.post {
                    loadedModelName = null
                    appendLog("E ${t.message}")
                    setBusy(false, "Load failed: ${t.message}")
                    updateUi()
                }
            }
        }
    }

    // ---------------------------------------------------------------- generate

    // ---------------------------------------------------------------- checkpoint list

    private fun modelFolder(): Uri? = prefs.getString("modelFolder", null)?.let { Uri.parse(it) }

    private fun chooseModelFolder() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_MODEL_FOLDER)
    }

    /** Lists checkpoints in the chosen folder plus the app's own copies; tap one to load it. */
    private fun showCheckpoints() {
        val folder = modelFolder()
        thread {
            val entries = ModelStore.listCheckpoints(this, folder)
            ui.post {
                val labels = entries.map { e ->
                    val state = when {
                        e.local != null && e.local.name == loadedModelName -> "loaded"
                        e.local != null -> "ready"
                        else -> "needs copying first"
                    }
                    "${e.name}\n${ModelStore.gb(e.size)} · $state"
                }
                val b = android.app.AlertDialog.Builder(this)
                    .setTitle(if (folder == null) "Checkpoints (no folder chosen)" else "Checkpoints")
                    .setPositiveButton("Choose folder") { _, _ -> chooseModelFolder() }
                    .setNegativeButton("Close", null)
                if (entries.isEmpty()) {
                    b.setMessage(if (folder == null) "Choose the folder where you keep your .safetensors checkpoints."
                        else "No checkpoints found directly in that folder (files under 900 MB and sub-folders are ignored).")
                } else {
                    b.setItems(labels.toTypedArray()) { _, i ->
                        val e = entries[i]
                        when {
                            e.local != null -> { modelFile = e.local; savePrefs(); updateUi(); loadModel() }
                            e.uri != null -> importModel(e.uri)
                        }
                    }
                    if (ModelStore.library(this).isNotEmpty()) b.setNeutralButton("Delete a copy") { _, _ -> showDeleteCopies() }
                }
                b.show()
            }
        }
    }

    private fun showDeleteCopies() {
        val copies = ModelStore.library(this)
        val labels = copies.map { "${it.name}\n${ModelStore.gb(it.length())}" + if (it.name == loadedModelName) " · loaded" else "" }
        android.app.AlertDialog.Builder(this)
            .setTitle("Delete which copy from the app?")
            .setItems(labels.toTypedArray()) { _, i ->
                val f = copies[i]
                if (f.name == loadedModelName) {
                    SdNative.freeModel()
                    loadedModelName = null
                }
                if (modelFile?.absolutePath == f.absolutePath) modelFile = null
                f.delete()
                savePrefs()
                appendLog("Deleted the app's copy of ${f.name}. Your original file is untouched.")
                updateUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------------------------------------------------------- describe (Florence-2)

    private fun installDescribeFiles(uris: List<Uri>) {
        if (uris.isEmpty() || busy) return
        setBusy(true, "Copying describe files…")
        thread(name = "describe-install") {
            val msg = try { Describer.install(this, uris) } catch (t: Throwable) { "E Describe files: ${t.message}" }
            ui.post { appendLog(msg); setBusy(false, msg.take(80)); toast(msg) }
        }
    }

    private var describeDetail = 1

    private fun startDescribe() {
        if (!Describer.installed(this)) {
            toast("Add the describe model first: Model section → Choose describe files")
            appendLog("Describe needs 4 Florence-2 files (vision_encoder, embed_tokens, encoder_model, decoder_model). " +
                "Still needed: ${Describer.missing(this).joinToString()}")
            return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("How much detail?")
            .setItems(arrayOf("Short", "Detailed", "Very detailed (paragraph)")) { _, which ->
                describeDetail = which
                val src = when (mode) { 0 -> canvas.image; 1, 3 -> stylizeSource; else -> null }
                if (src != null) runDescribe(src, recycleAfter = false)
                else {
                    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(i, REQ_DESCRIBE_IMAGE)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runDescribe(image: Bitmap, recycleAfter: Boolean) {
        if (busy) return
        val threads = editThreads.text.toString().toIntOrNull() ?: 4
        val detail = describeDetail
        // Work on a small private copy so the source can't change underneath us.
        val scale = 768f / maxOf(image.width, image.height)
        val copy = Bitmap.createScaledBitmap(image, maxOf(1, (image.width * scale).toInt()),
            maxOf(1, (image.height * scale).toInt()), true).let {
                if (it === image) image.copy(Bitmap.Config.ARGB_8888, false) else it
            }
        if (recycleAfter) image.recycle()
        setBusy(true, "Describing…")
        val started = System.currentTimeMillis()
        thread(name = "describe") {
            try {
                val text = Describer.describe(this, copy, detail, threads) { stage -> ui.post { txtStatus.text = stage } }
                val secs = (System.currentTimeMillis() - started) / 1000.0
                ui.post {
                    if (text.isBlank()) {
                        setBusy(false, "Describe returned nothing")
                    } else {
                        val old = editPrompt.text.toString().trim()
                        if (old.isNotEmpty()) appendLog("Previous prompt: $old")
                        editPrompt.setText(text)
                        appendLog("Described in ${"%.1f".format(secs)}s: $text")
                        setBusy(false, "Description added to the prompt (${"%.0f".format(secs)}s)")
                    }
                }
            } catch (t: Throwable) {
                ui.post { appendLog("E Describe failed: ${t.message}"); setBusy(false, "Describe failed: ${t.message}") }
            } finally {
                copy.recycle()
            }
        }
    }

    // ---------------------------------------------------------------- presets (one list per tab)

    private fun tabName() = when (mode) { 0 -> "Inpaint"; 1 -> "Img2Img"; 2 -> "Text"; else -> "Video" }

    private fun presetStore(): org.json.JSONObject =
        try { org.json.JSONObject(prefs.getString("presets_$mode", "{}") ?: "{}") }
        catch (_: Throwable) { org.json.JSONObject() }

    private fun presetNames() = presetStore().keys().asSequence().sortedBy { it.lowercase() }.toList()

    private fun currentSettings() = org.json.JSONObject().apply {
        put("negative", editNegative.text.toString())
        put("sampler", spinSampler.selectedItemPosition)
        put("scheduler", spinScheduler.selectedItemPosition)
        put("steps", editSteps.text.toString())
        put("cfg", editCfg.text.toString())
        put("images", editImages.text.toString())
        put("clipSkip", editClipSkip.text.toString())
        put("style", spinStyle.selectedItemPosition)
        if (mode != 2) {
            put("strength", editStrength.text.toString())
            put("size", spinSize.selectedItemPosition)
        } else {
            put("txtSize", spinTxtSize.selectedItemPosition)
        }
        if (mode == 0) {
            put("area", spinArea.selectedItemPosition)
            put("blend", chkBlend.isChecked)
            put("colorMatch", findViewById<CheckBox>(R.id.chkColorMatch).isChecked)
            put("feather", findViewById<SeekBar>(R.id.seekFeather).progress)
        }
    }

    private fun applySettings(j: org.json.JSONObject) {
        fun sel(sp: Spinner, key: String) {
            if (j.has(key)) sp.setSelection(j.getInt(key).coerceIn(0, sp.count - 1))
        }
        fun txt(e: EditText, key: String) { if (j.has(key)) e.setText(j.getString(key)) }
        txt(editNegative, "negative"); txt(editSteps, "steps"); txt(editCfg, "cfg")
        txt(editImages, "images"); txt(editClipSkip, "clipSkip"); txt(editStrength, "strength")
        sel(spinSampler, "sampler"); sel(spinScheduler, "scheduler"); sel(spinStyle, "style")
        sel(spinSize, "size"); sel(spinTxtSize, "txtSize"); sel(spinArea, "area")
        if (j.has("blend")) chkBlend.isChecked = j.getBoolean("blend")
        if (j.has("colorMatch")) findViewById<CheckBox>(R.id.chkColorMatch).isChecked = j.getBoolean("colorMatch")
        if (j.has("feather")) findViewById<SeekBar>(R.id.seekFeather).progress = j.getInt("feather")
        savePrefs()
    }

    private fun askSavePreset() {
        val input = EditText(this).apply {
            hint = "Name, e.g. Fast LCM"
            setSingleLine()
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Save ${tabName()} settings as")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) { toast("Give the preset a name"); return@setPositiveButton }
                val store = presetStore()
                val replaced = store.has(name)
                store.put(name, currentSettings())
                prefs.edit().putString("presets_$mode", store.toString()).apply()
                toast(if (replaced) "Preset \"$name\" updated" else "Preset \"$name\" saved")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showPresets() {
        val names = presetNames()
        if (names.isEmpty()) {
            toast("No ${tabName()} presets yet. Set things up and tap Save settings.")
            return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("${tabName()} presets")
            .setItems(names.toTypedArray()) { _, i ->
                applySettings(presetStore().getJSONObject(names[i]))
                toast("Applied \"${names[i]}\"")
            }
            .setNeutralButton("Delete…") { _, _ ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("Delete which preset?")
                    .setItems(names.toTypedArray()) { _, i ->
                        val store = presetStore()
                        store.remove(names[i])
                        prefs.edit().putString("presets_$mode", store.toString()).apply()
                        toast("Deleted \"${names[i]}\"")
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    /** True when the loaded model or the chosen LoRA is an LCM one (judged by file name). */
    private fun isLcmSetup() = loadedModelName?.contains("lcm", ignoreCase = true) == true ||
        loraFile?.name?.contains("lcm", ignoreCase = true) == true

    private fun applyLcmSettings() {
        spinSampler.setSelection(samplers.indexOfFirst { it.label == "LCM" }.coerceAtLeast(0))
        spinScheduler.setSelection(schedulers.indexOfFirst { it.label == "LCM" }.coerceAtLeast(0))
        editSteps.setText("6")
        editCfg.setText("1.2")
        editLoraStrength.setText("0.95")
        chkFastVae.isChecked = true
    }

    private fun applyNormalSettings() {
        spinSampler.setSelection(samplers.indexOfFirst { it.label == "Euler a" })
        spinScheduler.setSelection(0)
        editSteps.setText("20")
        editCfg.setText("7")
    }

    /** One line describing the sampling settings, for the log. */
    private fun settingsLine(): String =
        "sampler ${(spinSampler.selectedItem as Choice).label}, scheduler ${(spinScheduler.selectedItem as Choice).label}, " +
            "steps ${editSteps.text}, CFG ${editCfg.text}, LoRA " +
            (loraFile?.let { "${it.name} @ ${loraStrength()}" } ?: "none")

    /**
     * Catches the two mismatches that waste a long run: the LCM sampler without an LCM
     * model/LoRA, and normal settings with one. Returns true if a dialog was shown.
     */
    private fun warnOnSettingsMismatch(run: () -> Unit): Boolean {
        if (activeEngine == "npu") return false
        val lcmSampler = (spinSampler.selectedItem as Choice).label == "LCM"
        val steps = editSteps.text.toString().toIntOrNull() ?: 20
        val cfg = editCfg.text.toString().toFloatOrNull() ?: 7f
        val lcm = isLcmSetup()
        // A LoRA whose name doesn't say what it is might be an LCM one: don't second-guess it.
        val unknownLora = loraFile != null && !lcm
        val (message, fix) = when {
            lcmSampler && !lcm && !unknownLora ->
                "The LCM sampler only works with an LCM model or the LCM LoRA, and neither is in use. " +
                    "Results will be poor.\n\nSwitch to Euler a, 20 steps, CFG 7? (Slower, but correct for this model. " +
                    "Or cancel and add the LCM LoRA.)" to { applyNormalSettings() }
            lcm && (!lcmSampler || cfg > 3.0f || steps > 14) ->
                "An LCM model or LoRA is in use, but the settings are for a normal model " +
                    "(sampler ${(spinSampler.selectedItem as Choice).label}, $steps steps, CFG $cfg). " +
                    "That is much slower and usually gives burnt images.\n\nSwitch to LCM, 8 steps, CFG 1.6?" to { applyLcmSettings() }
            else -> return false
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Settings don't match the model")
            .setMessage(message)
            .setPositiveButton("Fix and run") { _, _ -> fix(); skipSettingsCheck = true; run() }
            .setNeutralButton("Run anyway") { _, _ -> skipSettingsCheck = true; run() }
            .setNegativeButton("Cancel", null)
            .show()
        return true
    }

    private var skipSettingsCheck = false

    /** Everything one inpaint run needs, captured from the screen at the moment it was requested. */
    private class InpaintParams(
        val prompt: String, val negative: String, val steps: Int, val cfg: Float, val strength: Float,
        val seed: Long, val sampler: Int, val scheduler: Int, val size: Int, val onlyMasked: Boolean,
        val blend: Boolean, val colorMatch: Boolean, val feather: Float, val clipSkip: Int,
        val tiling: Boolean, val count: Int, val summary: String,
    )

    private fun readInpaintParams(): InpaintParams {
        var seed = editSeed.text.toString().toLongOrNull() ?: -1L
        if (seed < 0) seed = Random.nextLong(0, Int.MAX_VALUE.toLong())
        val expandedDress = DressStylePhysics.expandDressStylePhysics(
            applyBodySizeLogic(editPrompt.text.toString(), canvas.image != null),
            editNegative.text.toString()
        )
        return InpaintParams(
            prompt = expandedDress.prompt,
            negative = expandedDress.negative,
            steps = (editSteps.text.toString().toIntOrNull() ?: 20).coerceIn(1, 150),
            cfg = editCfg.text.toString().toFloatOrNull() ?: 7f,
            strength = (editStrength.text.toString().toFloatOrNull() ?: 1f).coerceIn(0.01f, 1f),
            seed = seed,
            sampler = (spinSampler.selectedItem as Choice).value,
            scheduler = (spinScheduler.selectedItem as Choice).value,
            size = (spinSize.selectedItem as Choice).value,
            onlyMasked = (spinArea.selectedItem as Choice).value == 1,
            blend = chkBlend.isChecked,
            colorMatch = findViewById<CheckBox>(R.id.chkColorMatch).isChecked,
            // Slider 0–100 -> soft edge of 0.4%–20% of the mask's longer side.
            feather = 0.004f + 0.196f * (findViewById<SeekBar>(R.id.seekFeather).progress / 100f),
            clipSkip = editClipSkip.text.toString().toIntOrNull() ?: -1,
            tiling = chkTiling.isChecked && !loadedWithTae,
            count = (editImages.text.toString().toIntOrNull() ?: 1).coerceIn(1, 8),
            summary = settingsLine(),
        )
    }

    /**
     * Inpaints on the worker thread, one image at a time, handing each finished full-size image
     * to [onImage] as soon as it is ready. Returns how many were made. If the user stops part
     * way, the images already finished are kept.
     */
    private fun inpaintCore(image: Bitmap, mask: Bitmap, p: InpaintParams, prefix: String = "",
                            onImage: (index: Int, result: Bitmap) -> Unit): Int {
        val job = ImageOps.prepare(image, mask, p.onlyMasked, p.size, 32, p.feather)
            ?: throw IllegalStateException("Paint a mask over the area you want to change first")
        ui.post {
            appendLog("Inpainting ${p.count}× ${job.width}×${job.height} from region " +
                "${job.region.toShortString()}, denoise ${p.strength}, seeds ${p.seed}–${p.seed + p.count - 1}\n  " + p.summary)
        }
        var made = 0
        try {
            for (k in 0 until p.count) {
                if (k > 0 && (stopRequested || queueStop)) break
                statusPrefix = prefix + if (p.count > 1) "Image ${k + 1}/${p.count} · " else ""
                if (loadedBackend != "cpu") markGpuInFlight(true)
                val posePts = canvas.posePoints
                val controlRgb = if (posePts != null && ensureOpenPoseControlNetReady()) {
                    renderPoseForRegion(image.width, image.height, job.region, job.width, job.height, posePts)
                } else null
                val ctrlStr = (editControlStrength.text.toString().toFloatOrNull() ?: 0.85f).coerceIn(0.2f, 1.5f)
                val out = try {
                    if (controlRgb != null) {
                        SdNative.inpaintControl(job.rgb, job.mask, job.width, job.height, p.prompt, p.negative,
                            p.steps, p.cfg, p.strength, p.seed + k, p.sampler, p.scheduler, p.clipSkip, p.tiling, 1,
                            loraFile?.absolutePath, loraStrength(), controlRgb, ctrlStr, SdNative.CONTROL_OPENPOSE)
                    } else {
                        SdNative.inpaint(job.rgb, job.mask, job.width, job.height, p.prompt, p.negative,
                            p.steps, p.cfg, p.strength, p.seed + k, p.sampler, p.scheduler, p.clipSkip, p.tiling, 1,
                            loraFile?.absolutePath, loraStrength())
                    }
                } catch (t: Throwable) {
                    markGpuInFlight(false)
                    if (made > 0 && stopRequested) break
                    throw t
                }
                markGpuInFlight(false)
                val gen = ImageOps.fromRgb(out, job.width, job.height)
                var f = ImageOps.composite(image, mask, job, gen, p.blend, p.colorMatch)
                gen.recycle()
                if (chkAutoDetailer.isChecked && !stopRequested) {
                    val threads = editThreads.text.toString().toIntOrNull()?.coerceIn(1, 8) ?: 4
                    val (fixed, nFixed) = AutoDetailer.refineFacesAndHands(
                        this, f, p.prompt, p.negative, p.steps, p.cfg, p.seed + k,
                        p.sampler, p.scheduler, p.clipSkip, loraFile?.absolutePath, loraStrength(),
                        threads, fixFaces = true, fixHands = true
                    ) { st -> ui.post { txtStatus.text = st } }
                    if (nFixed > 0 && fixed !== f) {
                        f.recycle()
                        f = fixed
                        ui.post { appendLog("ADetailer refined $nFixed face/hand region(s).") }
                    } else if (fixed !== f) {
                        fixed.recycle()
                    }
                }
                onImage(k, f)
                made++
            }
        } finally {
            statusPrefix = prefix
        }
        return made
    }

    private fun hideKeyboardAndFocus() {
        currentFocus?.let { v ->
            try {
                getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(v.windowToken, 0)
            } catch (_: Throwable) { }
            v.clearFocus()
        }
    }

    private fun generate() {
        hideKeyboardAndFocus()
        if (restoringBlocks()) {
            txtStatus.text = "Tap 'Done restoring' before running Inpaint"
            return
        }
        if (mode == 3) { createVideo(); return }
        if (mode != 0) { create(); return }
        if (busy) return
        if (activeEngine == "npu") { generateViaNpuInpaint(); return }
        if (loadedModelName == null) {
            if (modelFile != null) {
                txtStatus.text = "Model not loaded yet — loading ${modelFile!!.name}…"
                loadModel()
            } else {
                txtStatus.text = "No model downloaded yet — select a model to download"
                showDownloadModelDialog()
            }
            return
        }
        if (!skipSettingsCheck && warnOnSettingsMismatch { generate() }) {
            txtStatus.text = "Confirm sampler/LoRA settings popup to run"
            return
        }
        skipSettingsCheck = false
        val image = canvas.image ?: run {
            txtStatus.text = "Upload a Source Image first"
            toast("Tap Source Image to add a photo first")
            return
        }
        if (!canvas.hasMask()) {
            txtStatus.text = "Paint red mask over area to change (or use Direct Edit)"
            toast("Paint a mask on the image first, or switch to Direct Edit")
            return
        }
        val mask = canvas.mask ?: return
        // If a result is showing, inpaint on top of the original again.
        canvas.showResult = false

        val p = readInpaintParams()
        val maskCopy = mask.copy(Bitmap.Config.ALPHA_8, false)
        lastSeed = p.seed
        batchSize = p.count
        stopRequested = false
        btnCancel.text = if (p.count > 1) "Stop" else "Cancel"
        savePrefs()
        autoSaved = false
        setBusy(true, "Preparing…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val started = System.currentTimeMillis()

        thread(name = "sd-gen") {
            try {
                val n = inpaintCore(image, maskCopy, p) { k, f ->
                    // Show and save each image the moment it is finished.
                    ui.post {
                        if (k == 0) clearResults()
                        results += f
                        resultSeeds += p.seed + k
                        recordRecentInpaint(f, p.seed + k, "Inpaint", p.prompt)
                        autoSaveIfHidden(listOf(f))
                        if (k == 0) { showResultAt(0); scrollToOutputPreview() } else updateUi()
                    }
                }
                val secs = (System.currentTimeMillis() - started) / 1000.0
                ui.post {
                    statusPrefix = ""
                    setBusy(false, "Done: $n image${if (n == 1) "" else "s"} in ${"%.0f".format(secs)}s")
                    if (results.isNotEmpty() && !canvas.showResult) showResultAt(resultIndex)
                }
            } catch (t: Throwable) {
                markGpuInFlight(false)
                val hint = if (loadedBackend != "cpu") " · Tap Log → Switch CPU" else ""
                ui.post { statusPrefix = ""; setBusy(false, "Failed: ${t.message}$hint"); pollNative(); gpuFailureHint() }
            } finally {
                maskCopy.recycle()
                ui.post { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
        }
    }

    // ---------------------------------------------------------------- video (AnimateDiff trial)

    private fun motionFile(): File? =
        ModelStore.dir(this, "motion").listFiles()?.firstOrNull { it.isFile && !it.name.endsWith(".part") }

    private fun importMotion(uri: Uri) {
        if (busy) return
        val (name, _) = ModelStore.queryName(this, uri)
        setBusy(true, "Copying motion module $name…")
        thread(name = "motion-import") {
            try {
                val file = ModelStore.import(this, uri, "motion") { copied, total ->
                    ui.post { if (total > 0) txtStatus.text = "Copying motion module… ${ModelStore.gb(copied)} / ${ModelStore.gb(total)}" }
                }
                ModelStore.checkFile(file)?.let { file.delete(); throw IllegalStateException(it) }
                ui.post {
                    appendLog("Motion module: ${file.name}. Go to the Video tab and tap Load to use it.")
                    setBusy(false, "Motion module ready")
                }
            } catch (t: Throwable) {
                ui.post { setBusy(false, "Motion module failed: ${t.message}") }
            }
        }
    }

    /** Plays the clip in the preview while the Video tab is showing. */
    private val videoTicker = object : Runnable {
        override fun run() {
            if (mode != 3) return
            val frames = galResults[3]
            if (!busy && frames.size > 1) {
                galIndex[3] = (galIndex[3] + 1) % frames.size
                canvas.previewOriginal = null
                canvas.preview = frames[galIndex[3]]
            }
            ui.postDelayed(this, 1000L / videoFps)
        }
    }

    private fun createVideo() {
        hideKeyboardAndFocus()
        if (busy) return
        if (loadedModelName == null) {
            if (modelFile != null) loadModel() else showDownloadModelDialog()
            return
        }
        if (motionFile() == null) { toast("Add a motion module first: Model → Choose motion module"); return }
        if (!loadedWithMotion) { toast("Tap Load (Model section) while on the Video tab to load the motion module"); return }
        val source = stylizeSource ?: run { toast("Tap Photo to choose a picture first"); return }
        val expandedVideoDress = DressStylePhysics.expandVideoMotionDressPhysics(
            editPrompt.text.toString().trim(),
            editNegative.text.toString().trim()
        )
        val prompt = expandedVideoDress.prompt
        val negative = expandedVideoDress.negative
        val steps = (editSteps.text.toString().toIntOrNull() ?: 20).coerceIn(1, 150)
        val cfg = editCfg.text.toString().toFloatOrNull() ?: 7f
        val strength = (editStrength.text.toString().toFloatOrNull() ?: 0.75f).coerceIn(0.05f, 1f)
        var seed = editSeed.text.toString().toLongOrNull() ?: -1L
        if (seed < 0) seed = Random.nextLong(0, Int.MAX_VALUE.toLong())
        val sampler = (spinSampler.selectedItem as Choice).value
        val scheduler = (spinScheduler.selectedItem as Choice).value
        val size = (spinSize.selectedItem as Choice).value
        val clipSkip = editClipSkip.text.toString().toIntOrNull() ?: -1
        val frames = (findViewById<Spinner>(R.id.spinFrames).selectedItem as Choice).value
        prefs.edit().putInt("frames", findViewById<Spinner>(R.id.spinFrames).selectedItemPosition).apply()

        lastSeed = seed
        batchSize = 1
        stopRequested = false
        btnCancel.text = "Cancel"
        savePrefs()
        autoSaved = false
        setBusy(true, "Preparing video…")
        statusPrefix = "Video ($frames frames) · "
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val started = System.currentTimeMillis()

        thread(name = "sd-video") {
            try {
                val scale = size.toFloat() / maxOf(source.width, source.height)
                val w = maxOf(64, Math.round(source.width * scale / 64f) * 64)
                val h = maxOf(64, Math.round(source.height * scale / 64f) * 64)
                val scaled = Bitmap.createScaledBitmap(source, w, h, true)
                val rgb = ImageOps.rgbBytes(scaled)
                if (scaled !== source) scaled.recycle()
                ui.post {
                    appendLog("Video: $frames frames at ${w}×$h, denoise $strength, seed $seed\n  " + settingsLine() +
                        "\n  (the LoRA is not used for video)")
                }
                if (loadedBackend != "cpu") markGpuInFlight(true)
                val out = SdNative.video(rgb, w, h, prompt, negative, steps, cfg, strength, seed, sampler, scheduler,
                    clipSkip, frames, videoFps)
                markGpuInFlight(false)
                val frame = w * h * 3
                val n = out.size / frame
                val imgs = (0 until n).map { ImageOps.fromRgb(out, w, h, it * frame) }
                val secs = (System.currentTimeMillis() - started) / 1000.0
                ui.post {
                    statusPrefix = ""
                    galResults[3].forEach { it.recycle() }
                    galResults[3].clear(); galSeeds[3].clear(); galIndex[3] = 0
                    galResults[3] += imgs
                    galSeeds[3] += List(n) { seed }
                    videoBytes = out; videoW = w; videoH = h
                    setBusy(false, "Video done: $n frames in ${"%.0f".format(secs)}s (${"%.0f".format(secs / 60)} min)")
                    appendLog("Video finished: $n frames in ${"%.0f".format(secs)}s (manual save only)")
                    if (mode == 3) { canvas.preview = imgs.firstOrNull(); updateUi() }
                }
            } catch (t: Throwable) {
                markGpuInFlight(false)
                statusPrefix = ""
                ui.post { setBusy(false, "Video failed: ${t.message}"); pollNative(); gpuFailureHint() }
            } finally {
                ui.post { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
        }
    }

    /** Saves the last clip to Pictures/StableAndroid as a looping GIF. */
    private fun saveVideoGif() {
        val bytes = videoBytes ?: return
        val w = videoW; val h = videoH
        thread(name = "gif-save") {
            val tmp = File(filesDir, "clip.gif")
            try {
                if (!SdNative.writeGif(tmp.absolutePath, bytes, w, h, videoFps)) throw IllegalStateException("couldn't write the GIF")
                val resolver = applicationContext.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "video_${System.currentTimeMillis()}.gif")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/gif")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MyDreamWomen_Inpaint")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore insert failed")
                resolver.openOutputStream(uri)?.use { o -> tmp.inputStream().use { it.copyTo(o) } }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                ui.post { autoSaved = true; appendLog("Saved the clip as a GIF in Pictures/StableAndroid"); updateUi() }
            } catch (t: Throwable) {
                ui.post { appendLog("E Saving the GIF failed: ${t.message}"); toast("Saving the GIF failed: ${t.message}") }
            } finally {
                tmp.delete()
            }
        }
    }

    // ---------------------------------------------------------------- restore-original brush

    /** A scaled copy of the source photo made for an Img2Img restore; recycled when it ends. */
    private var restoreOrigTemp: Bitmap? = null

    /** True (with a hint) while the restore brush is active, so other actions wait for Done. */
    private fun restoringBlocks(): Boolean {
        if (!canvas.restoring) return false
        toast("Tap Done restoring first")
        return true
    }

    private fun toggleRestore() {
        if (busy) return
        if (canvas.restoring) { finishRestore(); return }
        val hasCurrent = (mode == 0 && results.isNotEmpty()) ||
            (mode == 1 && createResults.isNotEmpty() && stylizeSource != null)
        val options = mutableListOf<String>()
        if (hasCurrent) options += "The result on screen"
        options += "An image I saved earlier…"
        android.app.AlertDialog.Builder(this)
            .setTitle("Restore the original into…")
            .setItems(options.toTypedArray()) { _, which ->
                if (options[which].startsWith("The result")) restoreCurrent()
                else {
                    toast("First choose the edited image")
                    pickImage(REQ_RESTORE_EDITED)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun restoreCurrent() {
        when (mode) {
            0 -> {
                val base = results.getOrNull(resultIndex) ?: return
                val orig = canvas.image ?: return
                if (!canvas.startRestore(base, orig)) { toast("The result and the photo are different sizes"); return }
                restoreStarted()
            }
            1 -> {
                val res = createResults.getOrNull(createIndex) ?: return
                val src = stylizeSource ?: return
                beginRestoreWith(res.copy(Bitmap.Config.ARGB_8888, false), src.copy(Bitmap.Config.ARGB_8888, false),
                    createSeeds.getOrNull(createIndex) ?: -1L)
            }
        }
    }

    private var pendingRestoreEdited: Uri? = null

    /** Second step of "an image I saved earlier": both pictures are chosen, load and line them up. */
    private fun restoreFromFiles(edited: Uri, original: Uri) {
        setBusy(true, "Opening the two images…")
        thread {
            try {
                val e = ImageOps.load(contentResolver, edited)
                val o = ImageOps.load(contentResolver, original)
                // The two must be the same picture: the original is fitted exactly over the edit,
                // with no moving or resizing, so their shapes have to match.
                val ra = e.width.toFloat() / e.height
                val rb = o.width.toFloat() / o.height
                if (kotlin.math.abs(ra - rb) / ra > 0.03f) {
                    e.recycle(); o.recycle()
                    throw IllegalStateException("those two images are different shapes, so they aren't an edit and its " +
                        "original (${e.width}×${e.height} and ${o.width}×${o.height})")
                }
                ui.post {
                    setBusy(false, "Images opened")
                    beginRestoreWith(e, o, -1L)
                }
            } catch (t: Throwable) {
                ui.post { setBusy(false, "Couldn't start restoring: ${t.message}") }
            }
        }
    }

    /**
     * Starts the restore brush in the Inpaint tab with [edited] as the picture and [original]
     * fitted over it. Works at the larger of the two sizes, so restored parts keep the
     * original's full detail. Takes ownership of both bitmaps.
     */
    private fun beginRestoreWith(edited: Bitmap, original: Bitmap, seed: Long) {
        val useOrigSize = original.width.toLong() * original.height > edited.width.toLong() * edited.height
        val w = if (useOrigSize) original.width else edited.width
        val h = if (useOrigSize) original.height else edited.height
        fun fit(b: Bitmap): Bitmap {
            if (b.width == w && b.height == h) {
                if (b.isMutable) return b
                val m = b.copy(Bitmap.Config.ARGB_8888, true)
                b.recycle()
                return m
            }
            val s = Bitmap.createScaledBitmap(b, w, h, true)
            if (s !== b) b.recycle()
            return s
        }
        val base = fit(edited)
        val orig = fit(original)
        if (mode != 0) switchMode(0)
        if (mode != 0) { base.recycle(); orig.recycle(); return }
        clearResults()
        canvas.setImage(base)
        results += base.copy(Bitmap.Config.ARGB_8888, false)
        resultSeeds += seed
        resultIndex = 0
        restoreOrigTemp = orig
        if (!canvas.startRestore(base, orig)) { orig.recycle(); restoreOrigTemp = null; toast("Couldn't line the two images up"); return }
        restoreStarted()
    }

    private fun restoreStarted() {
        btnBrush.text = if (canvas.erasing) "Eraser ✓" else "Brush"
        appendLog("Restore: started (${canvas.image?.width}×${canvas.image?.height})")
        txtStatus.text = "Paint where the original should come back. Two fingers to zoom. Tap Done restoring when finished."
        updateUi()
    }

    private fun finishRestore() {
        val out = canvas.finishRestore()
        restoreOrigTemp?.recycle(); restoreOrigTemp = null
        btnBrush.text = if (canvas.erasing) "Eraser ✓" else "Brush"
        if (out == null) {
            txtStatus.text = "Nothing was restored (no painted area was found)"
            appendLog("Restore: finished with nothing painted")
            if (results.isNotEmpty()) showResultAt(resultIndex) else updateUi()
            return
        }
        val i = resultIndex.coerceIn(0, maxOf(0, results.size - 1))
        if (results.isEmpty()) { results += out; resultSeeds += -1L } else {
            val old = results[i]
            results[i] = out
            canvas.result = out
            old.recycle()
        }
        autoSaved = false
        txtStatus.text = "Original restored over about ${canvas.lastRestoredPercent}% of the picture"
        appendLog("Restore: original painted back over about ${canvas.lastRestoredPercent}% of a ${out.width}×${out.height} image")
        recordRecentInpaint(out, resultSeeds.getOrNull(i) ?: -1L, "Restore Original", editPrompt.text.toString())
        showResultAt(i)
    }

    // ---------------------------------------------------------------- inpaint queue

    private class QueueItem(val id: Int, val name: String, val params: InpaintParams)
    private val queue = mutableListOf<QueueItem>()
    private var queueNextId = 1
    @Volatile private var queueRunning = false
    @Volatile private var queueStop = false

    private fun queueDir() = File(filesDir, "queue").apply { mkdirs() }

    /** Stores the open photo, its mask and the current settings as one queued job. */
    private fun addToQueue() {
        if (busy || restoringBlocks()) return
        val image = canvas.image ?: run { toast("Open an image first"); return }
        val mask = canvas.mask ?: return
        if (!canvas.hasMask()) { toast("Paint a mask over the area to change first"); return }
        val p = readInpaintParams()
        val id = queueNextId++
        val imgCopy = image.copy(Bitmap.Config.ARGB_8888, false)
        val maskCopy = mask.copy(Bitmap.Config.ALPHA_8, false)
        setBusy(true, "Adding to queue…")
        thread(name = "queue-add") {
            try {
                File(queueDir(), "$id.img.png").outputStream().use { imgCopy.compress(Bitmap.CompressFormat.PNG, 100, it) }
                // ALPHA_8 can't be written directly; store the alpha in an ARGB image.
                val px = ImageOps.alphaOf(maskCopy)
                val argb = Bitmap.createBitmap(IntArray(px.size) { (px[it].toInt() and 0xFF) shl 24 },
                    maskCopy.width, maskCopy.height, Bitmap.Config.ARGB_8888)
                File(queueDir(), "$id.mask.png").outputStream().use { argb.compress(Bitmap.CompressFormat.PNG, 100, it) }
                argb.recycle()
                ui.post {
                    queue += QueueItem(id, "Photo $id (${imgCopy.width}×${imgCopy.height})", p)
                    canvas.clearMask()
                    setBusy(false, "Added. ${queue.size} in the queue. Open the next photo, or tap Run queue.")
                }
            } catch (t: Throwable) {
                ui.post { setBusy(false, "Couldn't add to the queue: ${t.message}") }
            } finally {
                imgCopy.recycle(); maskCopy.recycle()
            }
        }
    }

    private fun clearQueue() {
        if (busy) return
        queue.clear()
        queueDir().listFiles()?.forEach { it.delete() }
        txtStatus.text = "Queue cleared"
        updateUi()
    }

    private fun runQueue() {
        if (busy || restoringBlocks()) return
        if (queue.isEmpty()) { toast("The queue is empty. Paint a mask and tap Add to queue."); return }
        if (loadedModelName == null) {
            if (modelFile != null) loadModel() else showDownloadModelDialog()
            return
        }
        if (!skipSettingsCheck && warnOnSettingsMismatch { runQueue() }) return
        skipSettingsCheck = false
        val items = queue.toList()
        queueRunning = true
        queueStop = false
        batchSize = 1
        stopRequested = false
        btnCancel.text = "Stop"
        setBusy(true, "Starting the queue…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val started = System.currentTimeMillis()
        thread(name = "sd-queue") {
            var done = 0
            var saved = 0
            var failed = 0
            for ((i, item) in items.withIndex()) {
                if (queueStop) break
                statusPrefix = "Photo ${i + 1}/${items.size} · "
                ui.post { appendLog("Queue: ${item.name}, ${i + 1} of ${items.size}") }
                var image: Bitmap? = null
                var mask: Bitmap? = null
                try {
                    val imgFile = File(queueDir(), "${item.id}.img.png")
                    val maskFile = File(queueDir(), "${item.id}.mask.png")
                    image = android.graphics.BitmapFactory.decodeFile(imgFile.absolutePath)
                        ?: throw IllegalStateException("queued photo is missing")
                    val maskArgb = android.graphics.BitmapFactory.decodeFile(maskFile.absolutePath)
                        ?: throw IllegalStateException("queued mask is missing")
                    mask = maskArgb.extractAlpha()
                    maskArgb.recycle()
                    inpaintCore(image, mask, item.params, "Photo ${i + 1}/${items.size} · ") { _, f ->
                        try { writePng(f); saved++ } catch (_: Throwable) { }
                        f.recycle()
                    }
                    done++
                    imgFile.delete(); maskFile.delete()
                    ui.post { queue.removeAll { it.id == item.id }; updateUi() }
                } catch (t: Throwable) {
                    markGpuInFlight(false)
                    if (queueStop) break          // cancelled by the user: leave it queued
                    failed++
                    ui.post { appendLog("E Queue: ${item.name} failed: ${t.message}. Moving on.") }
                } finally {
                    image?.recycle(); mask?.recycle()
                }
            }
            statusPrefix = ""
            queueRunning = false
            val secs = (System.currentTimeMillis() - started) / 1000
            ui.post {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val msg = "Queue ${if (queueStop) "stopped" else "finished"}: $done photo${if (done == 1) "" else "s"} done, " +
                    "$saved image${if (saved == 1) "" else "s"} saved" + (if (failed > 0) ", $failed failed" else "") +
                    (if (queue.isNotEmpty()) ", ${queue.size} still queued" else "") + " (${secs}s)"
                appendLog(msg)
                setBusy(false, msg)
            }
        }
    }

    private fun clearResults() {
        comparingOutput = false
        canvas.result = null
        canvas.showResult = false
        imgOutputPreview.bitmap = null
        imgOutputPreview.visibility = View.INVISIBLE
        lastOutputBitmapRef = null
        results.forEach { it.recycle() }
        results.clear(); resultSeeds.clear(); resultIndex = 0
    }

    private fun currentIndex() = if (mode != 0) createIndex else resultIndex

    private fun currentResult(): Bitmap? =
        if (mode != 0) createResults.getOrNull(createIndex) else canvas.result

    private fun showResultAt(i: Int) {
        if (canvas.restoring) return
        if (mode != 0) {
            if (createResults.isEmpty()) return
            createIndex = ((i % createResults.size) + createResults.size) % createResults.size
            refreshStylizePreview()
            updateUi()
            return
        }
        if (results.isEmpty()) return
        resultIndex = ((i % results.size) + results.size) % results.size
        canvas.result = results[resultIndex]
        canvas.showResult = true
        updateUi()
    }

    private fun promptKey(m: Int) = when (m) { 0 -> "prompt"; 1 -> "prompt_create"; 2 -> "prompt_text"; else -> "prompt_video" }
    private fun negativeKey(m: Int) = when (m) { 0 -> "negative"; 1 -> "negative_create"; 2 -> "negative_text"; else -> "negative_video" }

    private fun strengthKey(m: Int) = when (m) { 0 -> "strength"; 3 -> "strength_video"; else -> "strength_stylize" }

    private fun loadPromptsFor(m: Int) {
        editStrength.setText(prefs.getString(strengthKey(m), when (m) { 0 -> "1.0"; 3 -> "0.75"; else -> "0.6" }))
        if (m == 3) {
            editPrompt.setText(prefs.getString(promptKey(3), ""))
            editNegative.setText(prefs.getString(negativeKey(3), "blurry, low quality, deformed, static, watermark, text"))
        } else if (m == 0) {
            editPrompt.setText(prefs.getString(promptKey(0), ""))
            editNegative.setText(prefs.getString(negativeKey(0), "blurry, low quality, deformed, watermark, text"))
        } else if (m == 2) {
            editPrompt.setText(prefs.getString(promptKey(2), ""))
            editNegative.setText(prefs.getString(negativeKey(2),
                "blurry, low quality, deformed, bad anatomy, extra fingers, watermark, text"))
        } else {
            editPrompt.setText(prefs.getString(promptKey(1), ""))
            editNegative.setText(prefs.getString(negativeKey(1),
                "blurry, low quality, deformed, bad anatomy, extra fingers, watermark, text"))
        }
    }

    private fun switchMode(m: Int) {
        if (busy || m == mode) return
        if (restoringBlocks()) return
        savePrefs()          // stores the current tab's prompts
        mode = m
        loadPromptsFor(m)
        savePrefs()
        updateDenoiseButtons()
        renderPromptChips()
        applyMode()
    }

    private fun applyMode() {
        val create = mode != 0
        val text = mode == 2
        canvas.previewMode = create
        if (create) refreshStylizePreview() else { canvas.preview = null; canvas.previewOriginal = null }
        val inpaintVis = if (create) View.GONE else View.VISIBLE
        findViewById<View>(R.id.rowTools).visibility = inpaintVis
        findViewById<View>(R.id.rowBottomErasers).visibility = inpaintVis
        findViewById<View>(R.id.rowBrush).visibility = inpaintVis
        findViewById<View>(R.id.cellArea).visibility = inpaintVis
        findViewById<View>(R.id.cellWorkSize).visibility = if (text) View.GONE else View.VISIBLE
        findViewById<View>(R.id.cellStrength).visibility = if (text) View.GONE else View.VISIBLE
        findViewById<View>(R.id.cellTxtSize).visibility = if (text) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btnStylePhoto).visibility = if (text) View.GONE else View.VISIBLE
        findViewById<View>(R.id.btnCreateExpand).visibility = if (mode == 1) View.VISIBLE else View.GONE
        chkBlend.visibility = inpaintVis
        findViewById<View>(R.id.rowFeather).visibility = inpaintVis
        findViewById<View>(R.id.chkColorMatch).visibility = inpaintVis
        findViewById<View>(R.id.rowCreate).visibility = if (create) View.VISIBLE else View.GONE
        findViewById<View>(R.id.chkSharpen).visibility = if (create && mode != 3) View.VISIBLE else View.GONE
        findViewById<View>(R.id.rowVideo).visibility = if (mode == 3) View.VISIBLE else View.GONE
        findViewById<View>(R.id.rowQueue).visibility = inpaintVis
        btnGenerate.text = when (mode) { 0 -> "Inpaint"; 1 -> "Direct Edit"; 2 -> "Create"; else -> "Make video" }
        txtModeHint.text = when (mode) {
            0 -> "Mode A (Mask Inpaint): Paint over area to change, then pick or type prompt"
            1 -> "Mode B (Direct Edit): Edits whole image from prompt without mask"
            2 -> "Text to Image: Generate from prompt only"
            else -> "Video: Animate Source Image with motion module"
        }
        findViewById<View>(R.id.rowDenoiseQuick).visibility = if (text) View.GONE else View.VISIBLE
        styleModeTab(btnTabInpaint, mode == 0)
        styleModeTab(btnTabCreate, mode == 1)
        styleModeTab(btnTabText, mode == 2)
        styleModeTab(findViewById<Button>(R.id.btnTabVideo), mode == 3)
        if (mode == 3) {
            if (!prefs.getBoolean("videoTuned", false)) {
                // AnimateDiff needs normal (non-LCM) sampling; start small so the first try is quick.
                prefs.edit().putBoolean("videoTuned", true).apply()
                spinSampler.setSelection(samplers.indexOfFirst { it.label == "Euler" })
                spinScheduler.setSelection(schedulers.indexOfFirst { it.label == "Karras" })
                editSteps.setText("20"); editCfg.setText("7"); editStrength.setText("0.75")
                spinSize.setSelection(sizes.indexOfFirst { it.value == 256 })
                appendLog("Video tab: set Euler, Karras, 20 steps, CFG 7, denoise 0.75, working size 256. " +
                    "These sampler settings are shared with the other tabs, so switch back (or use a preset) afterwards.")
            }
            ui.removeCallbacks(videoTicker)
            ui.post(videoTicker)
        }
        btnUseResult.text = if (create) "Edit in Inpaint" else "Keep & continue"
        editPrompt.hint = when (mode) {
            0 -> "what should appear in the masked area"
            1 -> "what the photo should become, e.g. a man with a beard in a red jacket, oil painting"
            else -> "describe the image, e.g. a lighthouse on a cliff at sunset, dramatic clouds"
        }

        updateUi()
    }

    /** Stylize tab: redraw the whole photo in the chosen style (img2img, no mask). */
    private fun create() {
        hideKeyboardAndFocus()
        if (busy) return
        if (activeEngine == "npu") { createViaNpu(); return }
        if (loadedModelName == null) {
            if (modelFile != null) loadModel() else showDownloadModelDialog()
            return
        }
        if (!skipSettingsCheck && warnOnSettingsMismatch { create() }) return
        skipSettingsCheck = false
        val textMode = mode == 2
        val source = if (textMode) null else (stylizeSource ?: canvas.image ?: run { toast("Tap Source Image to add a photo first"); return })
        val style = spinStyle.selectedItem as Style
        val rawUserPrompt = editPrompt.text.toString().trim()
        if (rawUserPrompt.isEmpty() && (textMode || style.tags.isEmpty())) {
            toast(if (textMode) "Describe the image first" else "Pick a style or describe the result"); return
        }
        val userPrompt = applyBodySizeLogic(rawUserPrompt, !textMode && source != null)
        val (txtW, txtH) = txtDims[(spinTxtSize.selectedItem as Choice).value]
        val sharpen = findViewById<CheckBox>(R.id.chkSharpen).isChecked
        val combinedRawPrompt = listOf(style.tags, userPrompt).filter { it.isNotEmpty() }.joinToString(", ")
        val combinedRawNegative = listOf(editNegative.text.toString().trim(), style.negative)
            .filter { it.isNotEmpty() }.joinToString(", ")
        val expandedCreateDress = DressStylePhysics.expandDressStylePhysics(combinedRawPrompt, combinedRawNegative)
        val prompt = expandedCreateDress.prompt
        val negative = expandedCreateDress.negative
        val steps = (editSteps.text.toString().toIntOrNull() ?: 20).coerceIn(1, 150)
        val cfg = editCfg.text.toString().toFloatOrNull() ?: 7f
        val strength = (editStrength.text.toString().toFloatOrNull() ?: 0.6f).coerceIn(0.05f, 1f)
        var seed = editSeed.text.toString().toLongOrNull() ?: -1L
        if (seed < 0) seed = Random.nextLong(0, Int.MAX_VALUE.toLong())
        val sampler = (spinSampler.selectedItem as Choice).value
        val scheduler = (spinScheduler.selectedItem as Choice).value
        val size = (spinSize.selectedItem as Choice).value
        val clipSkip = editClipSkip.text.toString().toIntOrNull() ?: -1
        val tiling = chkTiling.isChecked && !loadedWithTae
        val count = (editImages.text.toString().toIntOrNull() ?: 1).coerceIn(1, 8)

        lastSeed = seed
        batchSize = count
        stopRequested = false
        btnCancel.text = if (count > 1) "Stop" else "Cancel"
        savePrefs()
        autoSaved = false
        setBusy(true, "Preparing…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val started = System.currentTimeMillis()

        thread(name = "sd-stylize") {
            try {
                // Whole photo scaled so its long side is about the working size (multiples of 64).
                var w = txtW
                var h = txtH
                var rgb: ByteArray? = null
                var fullMask: ByteArray? = null
                if (source != null) {
                    val scale = size.toFloat() / maxOf(source.width, source.height)
                    w = maxOf(64, Math.round(source.width * scale / 64f) * 64)
                    h = maxOf(64, Math.round(source.height * scale / 64f) * 64)
                    val scaled = Bitmap.createScaledBitmap(source, w, h, true)
                    rgb = ImageOps.rgbBytes(scaled)
                    if (scaled !== source) scaled.recycle()
                    fullMask = ByteArray(w * h) { 255.toByte() }
                } else if (loadedIsInpaint) {
                    // Inpainting models can't run from text alone: give them a blank grey
                    // canvas with everything masked, which is the same as repainting it all.
                    rgb = ByteArray(w * h * 3) { 127 }
                    fullMask = ByteArray(w * h) { 255.toByte() }
                    ui.post { appendLog("Inpainting model in the Text tab: using a blank canvas. A normal SD 1.5 model gives better results here.") }
                }
                ui.post {
                    appendLog((if (textMode) "Text to image" else "Img2Img (denoise $strength)") +
                        " $count× ${w}×$h, style ${style.label}, seeds $seed–${seed + count - 1}\n  " + settingsLine())
                }
                var made = 0
                for (k in 0 until count) {
                    if (k > 0 && stopRequested) break
                    statusPrefix = if (count > 1) "Image ${k + 1}/$count · " else ""
                    if (loadedBackend != "cpu") markGpuInFlight(true)
                    val posePts = canvas.posePoints
                    val controlRgb = if (posePts != null && ensureOpenPoseControlNetReady()) {
                        PoseOverlay.renderOpenPoseRgb(w, h, posePts)
                    } else null
                    val ctrlStr = (editControlStrength.text.toString().toFloatOrNull() ?: 0.85f).coerceIn(0.2f, 1.5f)
                    val out = try {
                        if (controlRgb != null) {
                            SdNative.inpaintControl(rgb, fullMask, w, h, prompt, negative, steps, cfg,
                                if (textMode) 1f else strength, seed + k,
                                sampler, scheduler, clipSkip, tiling, 1, loraFile?.absolutePath, loraStrength(),
                                controlRgb, ctrlStr, SdNative.CONTROL_OPENPOSE)
                        } else {
                            SdNative.inpaint(rgb, fullMask, w, h, prompt, negative, steps, cfg,
                                if (textMode) 1f else strength, seed + k,
                                sampler, scheduler, clipSkip, tiling, 1, loraFile?.absolutePath, loraStrength())
                        }
                    } catch (t: Throwable) {
                        markGpuInFlight(false)
                        if (made > 0 && stopRequested) break
                        throw t
                    }
                    markGpuInFlight(false)
                    var img = ImageOps.fromRgb(out, w, h)
                    if (chkAutoDetailer.isChecked && !stopRequested) {
                        val threads = editThreads.text.toString().toIntOrNull()?.coerceIn(1, 8) ?: 4
                        val (fixed, nFixed) = AutoDetailer.refineFacesAndHands(
                            this, img, prompt, negative, steps, cfg, seed + k,
                            sampler, scheduler, clipSkip, loraFile?.absolutePath, loraStrength(),
                            threads, fixFaces = true, fixHands = true
                        ) { st -> ui.post { txtStatus.text = st } }
                        if (nFixed > 0 && fixed !== img) {
                            img.recycle()
                            img = fixed
                        } else if (fixed !== img) {
                            fixed.recycle()
                        }
                    }
                    if (sharpen && !stopRequested) {
                        val better = sharpenFaces(img, k + 1, count, prompt, negative, steps, cfg, seed + k,
                            sampler, scheduler, clipSkip, tiling)
                        if (better !== img) img.recycle()
                        img = better
                    }
                    val finished = img
                    val first = made == 0
                    // Show and save each image the moment it is finished.
                    ui.post {
                        if (first) clearCreateResults()
                        createResults += finished
                        createSeeds += seed + k
                        if (mode != 3) {
                            val mLabel = if (mode == 2) "Text2Img" else "Img2Img"
                            recordRecentInpaint(finished, seed + k, mLabel, prompt)
                        }
                        autoSaveIfHidden(listOf(finished))
                        if (first) { showResultAt(0); scrollToOutputPreview() } else updateUi()
                    }
                    made++
                }
                statusPrefix = ""
                val n = made
                val secs = (System.currentTimeMillis() - started) / 1000.0
                ui.post {
                    setBusy(false, "Done: $n image${if (n == 1) "" else "s"} in ${"%.0f".format(secs)}s")
                }
            } catch (t: Throwable) {
                markGpuInFlight(false)
                ui.post { statusPrefix = ""; setBusy(false, "Failed: ${t.message}"); pollNative(); gpuFailureHint() }
            } finally {
                ui.post { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
        }
    }

    /** True when the results on screen were already written by auto-save. */
    private var autoSaved = false

    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33 || prefs.getBoolean("askedNotif", false)) return
        prefs.edit().putBoolean("askedNotif", true).apply()
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 10)
        }
    }

    /** Manual Save Only: never writes to public Mobile Gallery automatically after generation. */
    private fun autoSaveIfHidden(images: List<Bitmap>) {
        // Intentionally no-op for public MediaStore gallery (user must tap Save Gallery / Save Cloud).
    }

    private fun writePng(bmp: Bitmap) {
        val resolver = applicationContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "sd_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MyDreamWomen_Inpaint")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("MediaStore insert failed")
        resolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }

    @Volatile private var statusPrefix = ""

    /**
     * Enlarges [img] ×2, finds faces with Android's built-in detector and redraws each one at
     * full working size, so eyes and features get far more pixels. Runs on the worker thread.
     * Returns the enlarged image (with or without redrawn faces); never throws.
     */
    private fun sharpenFaces(img: Bitmap, index: Int, total: Int, prompt: String, negative: String,
                             steps: Int, cfg: Float, seed: Long, sampler: Int, scheduler: Int,
                             clipSkip: Int, tiling: Boolean): Bitmap {
        val bw = (img.width * 2) and 1.inv()
        val bh = img.height * 2
        var big = Bitmap.createScaledBitmap(img, bw, bh, true)
        try {
            val probe = big.copy(Bitmap.Config.RGB_565, false)
            val found = arrayOfNulls<android.media.FaceDetector.Face>(4)
            val count = android.media.FaceDetector(bw, bh, 4).findFaces(probe, found)
            probe.recycle()
            val faces = found.take(count).filterNotNull().filter { it.confidence() >= 0.3f }
            if (faces.isEmpty()) {
                ui.post { appendLog("Sharpen faces: no face found in image $index, so it was only enlarged.") }
                return big
            }
            faces.forEachIndexed { f, face ->
                val mid = android.graphics.PointF().also { face.getMidPoint(it) }
                val eyes = face.eyesDistance()
                val mask = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8)
                android.graphics.Canvas(mask).drawOval(
                    mid.x - eyes * 1.5f, mid.y - eyes * 1.6f, mid.x + eyes * 1.5f, mid.y + eyes * 2.2f,
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
                val job = ImageOps.prepare(big, mask, true, 512, 32)
                if (job != null) {
                    statusPrefix = "Sharpening face ${f + 1}/${faces.size}" +
                        (if (total > 1) " (image $index/$total)" else "") + " · "
                    ui.post { appendLog("Sharpen faces: image $index face ${f + 1}, region ${job.region.toShortString()} at ${job.width}×${job.height}") }
                    if (loadedBackend != "cpu") markGpuInFlight(true)
                    val out = SdNative.inpaint(job.rgb, job.mask, job.width, job.height,
                        "$prompt, detailed face, sharp detailed eyes", negative, maxOf(steps, 8), cfg, 0.45f, seed,
                        sampler, scheduler, clipSkip, tiling, 1, loraFile?.absolutePath, loraStrength())
                    markGpuInFlight(false)
                    val gen = ImageOps.fromRgb(out, job.width, job.height)
                    val next = ImageOps.composite(big, mask, job, gen, true)
                    gen.recycle()
                    big.recycle()
                    big = next
                }
                mask.recycle()
            }
        } catch (t: Throwable) {
            markGpuInFlight(false)
            ui.post { appendLog("Sharpen faces stopped: ${t.message}. Keeping the enlarged image.") }
        }
        return big
    }

    private fun saveResult(targetBitmap: Bitmap? = null) {
        if (restoringBlocks()) return
        if (targetBitmap == null && mode == 3) { saveVideoGif(); return }
        val bmp = targetBitmap ?: currentResult() ?: return
        val copy = try { bmp.copy(Bitmap.Config.ARGB_8888, false) } catch (_: Throwable) { null } ?: return
        thread {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "inpaint_${System.currentTimeMillis()}.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MyDreamWomen_Inpaint")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore insert failed")
                contentResolver.openOutputStream(uri)?.use { copy.compress(Bitmap.CompressFormat.PNG, 100, it) }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
                ui.post {
                    autoSaved = true
                    updateUi()
                    toast("Saved to Pictures/MyDreamWomen_Inpaint")
                }
            } catch (t: Throwable) {
                ui.post { toast("Save failed: ${t.message}") }
            } finally {
                copy.recycle()
            }
        }
    }

    // ---------------------------------------------------------------- ui state

    private fun setBusy(b: Boolean, status: String) {
        val wasBusy = busy
        busy = b
        txtStatus.text = status
        if (b) {
            askNotificationPermissionOnce()
            WorkService.start(this, status)
        } else if (wasBusy) {
            WorkService.finish(this, status, announce = !visible)
        }
        progress.isIndeterminate = b
        progressSettings.isIndeterminate = b
        txtSettingsStatus.text = status
        if (!b) {
            genStartedAtMs = 0L
            progress.isIndeterminate = false
            progress.progress = 0
            progressSettings.isIndeterminate = false
            progressSettings.progress = 0
            pollNative()
        } else if (!downloadingModel) {
            genStartedAtMs = System.currentTimeMillis()
            ui.removeCallbacks(poller)
            ui.post(poller)
        }
        updateUi()
    }

    private fun pollNative() {
        val log = try { SdNative.drainLog() } catch (t: Throwable) { "" }
        if (log.isNotEmpty()) appendLog(log.trimEnd())
        if (!busy || downloadingModel) return
        val p = SdNative.progress()
        val step = p[0]; val total = p[1]; val img = p[2]
        val stage = SdNative.stage()
        val imgLabel = if (statusPrefix.isNotEmpty()) statusPrefix
            else if (batchSize > 1 && img > 0) "Image ${img.coerceAtMost(batchSize)}/$batchSize · " else ""
        if (step > 0 && total > 0) {
            progress.isIndeterminate = false
            progress.max = total
            progress.progress = step
            val t = SdNative.lastStepTime()
            val speed = if (t > 0) " · ${"%.1f".format(t)}s/it" else ""
            val statusText = imgLabel + "Step $step/$total$speed" + if (stage.isNotEmpty()) " · $stage" else ""
            txtStatus.text = statusText
            txtSettingsStatus.text = statusText
            progressSettings.isIndeterminate = false
            progressSettings.max = total
            progressSettings.progress = step
            WorkService.update(this, imgLabel + "Step $step/$total$speed", step, total)
        } else if (stage.isNotEmpty() && !txtStatus.text.contains("Step ")) {
            txtStatus.text = "$imgLabel$stage"
            txtSettingsStatus.text = "$imgLabel$stage"
        } else if (genStartedAtMs > 0L && !txtStatus.text.contains("Step ")) {
            val waitSecs = ((System.currentTimeMillis() - genStartedAtMs) / 1000L).coerceAtLeast(0L)
            if (waitSecs >= 1L) {
                val dev = if (loadedBackend == "cpu") "CPU" else "GPU"
                val waitMsg = "${imgLabel}Preparing on $dev… ${waitSecs}s"
                txtStatus.text = waitMsg
                txtSettingsStatus.text = waitMsg
            }
        }
    }

    private fun appendLog(s: String) {
        try { File(filesDir, "session.log").appendText(s + "\n") } catch (_: Throwable) { }
        logBuffer.append(s).append('\n')
        if (logBuffer.length > 30_000) logBuffer.delete(0, logBuffer.length - 30_000)
        txtLog.text = logBuffer.takeLast(6_000)
    }

    private fun updateUi() {
        val loaded = loadedModelName != null
        txtModel.text = when {
            loaded -> "Loaded: $loadedModelName"
            modelFile != null -> "Ready: ${modelFile!!.name} (${ModelStore.gb(modelFile!!.length())}, not loaded)"
            else -> "No .safetensors chosen. Use an SD 1.5 inpainting checkpoint for best results."
        }
        val hasSrc = canvas.image != null || stylizeSource != null
        emptySourceOverlay.visibility = if (mode != 2 && !hasSrc) View.VISIBLE else View.GONE
        rowSourceQuickActions.visibility = if (mode != 2 && hasSrc) View.VISIBLE else View.GONE
        btnChangeSource.visibility = if (mode != 2 && hasSrc) View.VISIBLE else View.GONE
        val ready = (loaded || activeEngine == "npu") && (mode == 2 || hasSrc)
        btnGenerate.isEnabled = !busy
        btnGenerate.alpha = if (!busy && ready) 1f else 0.55f
        btnCancel.visibility = if (busy) View.VISIBLE else View.GONE
        btnTabText.isEnabled = !busy
        findViewById<View>(R.id.btnTabVideo).isEnabled = !busy
        findViewById<Button>(R.id.btnQueueAdd).isEnabled = !busy && canvas.image != null
        findViewById<Button>(R.id.btnQueueRun).apply { isEnabled = !busy && loaded && queue.isNotEmpty(); text = "Run queue (${queue.size})" }
        findViewById<Button>(R.id.btnQueueClear).isEnabled = !busy && queue.isNotEmpty()
        findViewById<TextView>(R.id.txtMotion).text = motionFile()?.let {
            "Video motion module: ${it.name}" + if (loadedWithMotion) " (loaded)" else " (tap Load while on the Video tab)"
        } ?: "Video motion module: none"
        btnTabInpaint.isEnabled = !busy
        findViewById<Button>(R.id.btnExpand).isEnabled = !busy && hasSrc
        findViewById<Button>(R.id.btnCreateExpand).isEnabled = !busy && hasSrc
        btnTabCreate.isEnabled = !busy
        if (mode == 1) canvas.previewHint = "Tap Source Image to choose a photo"
        if (mode == 2) canvas.previewHint = "Type a prompt and tap Create"
        btnCancel.isEnabled = busy && (loaded || downloadingModel || downloadingNpu || activeEngine == "npu")
        btnSettingsCancel.isEnabled = btnCancel.isEnabled
        btnSettingsCancel.visibility = if (busy) View.VISIBLE else View.GONE
        refreshQuickModelBar()
        refreshHardwareStatusUi()
        val dlBtns = listOf(
            R.id.btnDlAbsReal, R.id.btnDlRv6, R.id.btnDlRv51, R.id.btnDlDelib,
            R.id.btnDlLora, R.id.btnDlMotion, R.id.btnDlDescribe, R.id.btnDlTurnip,
            R.id.btnDlSam, R.id.btnDlRmbg, R.id.btnDlHairParser, R.id.btnDlLama, R.id.btnDlDetailer, R.id.btnDlUpscaler, R.id.btnDlOpenPose,
            R.id.btnNpuDlRvHyper, R.id.btnNpuDlAbsReal, R.id.btnNpuDlRealisian, R.id.btnNpuDlMnn
        )
        btnAutoMask.isEnabled = !busy && hasSrc
        btnRemoveBg.isEnabled = !busy && (hasSrc || currentResult() != null)
        btnHairTryOn.isEnabled = !busy && (hasSrc || currentResult() != null)
        btnLamaErase.isEnabled = !busy && (hasSrc || !LaMaEraserEngine.isInstalled(this))
        btnMagicEraser.isEnabled = !busy && (hasSrc || currentResult() != null)
        btnPoseMode.isEnabled = !busy && hasSrc
        btnPosePreset.isEnabled = !busy && hasSrc
        btnBrush.text = if (canvas.erasing) "Eraser ✓" else "Brush"
        btnBrush.setTextColor(if (canvas.erasing) 0xFFFFFFFF.toInt() else 0xFF0E1B2B.toInt())
        btnBrush.setBackgroundResource(if (canvas.erasing) R.drawable.bg_mage_pill_active else 0)
        btnAutoMask.text = if (canvas.tapSegmentMode) "🎯 Tap: ON" else "🎯 Auto Tap"
        btnAutoMask.setTextColor(if (canvas.tapSegmentMode) 0xFFFFFFFF.toInt() else 0xFF4B56E8.toInt())
        btnAutoMask.setBackgroundResource(if (canvas.tapSegmentMode) R.drawable.bg_mage_pill_active else 0)
        btnPoseMode.text = if (canvas.poseMode) "🕺 Drag: ON" else "🕺 Pose"
        btnPoseMode.setTextColor(if (canvas.poseMode) 0xFFFFFFFF.toInt() else 0xFF4B56E8.toInt())
        btnPoseMode.setBackgroundResource(if (canvas.poseMode) R.drawable.bg_mage_pill_active else 0)
        btnFixDetail.isEnabled = !busy && loaded && (currentResult() != null || canvas.image != null)
        btnUpscale.isEnabled = !busy && (currentResult() != null || canvas.image != null)
        for (id in dlBtns) findViewById<Button>(id).isEnabled = !busy
        refreshDownloadButtonBadges()
        refreshTurboUi()
        updateOutputPreview()
        btnLoadModel.isEnabled = !busy && modelFile != null
        findViewById<Button>(R.id.btnRestore).apply {
            visibility = if (mode == 0 || mode == 1) View.VISIBLE else View.GONE
            isEnabled = !busy
            text = if (canvas.restoring) "Done restoring" else "Restore Original"
        }
        findViewById<TextView>(R.id.txtDescribe).text = Describer.missing(this).let { m ->
            val have = 4 - m.size
            when (m.size) {
                0 -> "✓ Describe model: 4/4 ONNX files downloaded & ready"
                4 -> "Describe model: 0/4 downloaded (needs 4 Florence-2 .onnx files)"
                else -> "Describe model: $have/4 downloaded (needs ${m.joinToString()})"
            }
        }
        findViewById<Button>(R.id.btnDescribe).text = if (mode == 2) "Describe an image" else "Describe image"
        findViewById<TextView>(R.id.txtDriver).text = GpuDriver.installed(this)?.let {
            "GPU driver: ${it.name}" + when {
                customDriverActive -> " (active)"
                !prefs.getBoolean("driverEnabled", true) -> " (turned off after a crash)"
                else -> " (restart the app to use it)"
            }
        } ?: ("GPU driver: system" + if (customDriverActive) " (restart the app to apply)" else "")
        txtLora.text = loraFile?.let { "LoRA: ${it.name}" } ?: "LoRA: none (optional add-on, e.g. an LCM LoRA for 4–8 step runs)"
        val canSave = !busy && currentResult() != null
        btnSave.isEnabled = canSave
        btnSaveGallery.isEnabled = canSave
        btnSaveCloud.isEnabled = canSave
        btnSaveGallery.text = if (autoSaved && currentResult() != null) "📱 Saved ✓" else "📱 Save Gallery"
        btnUseResult.isEnabled = !busy && currentResult() != null
        btnToggle.isEnabled = canvas.result != null
        btnToggle.text = if (canvas.showResult) "Original" else "Result"
        if (mode != 0) {
            rowResults.visibility = if (createResults.isNotEmpty()) View.VISIBLE else View.GONE
            if (createResults.isNotEmpty()) {
                txtResult.text = "Result ${createIndex + 1}/${createResults.size} · seed ${createSeeds[createIndex]}" +
                    if (mode == 1) " · hold to compare" else ""
                if (mode == 3) txtResult.text = "Clip: ${createResults.size} frames · seed ${createSeeds.firstOrNull() ?: ""}"
            }
        } else rowResults.visibility = if (results.isNotEmpty()) View.VISIBLE else View.GONE
        if (mode == 0 && results.isNotEmpty()) {
            txtResult.text = "Result ${resultIndex + 1}/${results.size} · seed ${resultSeeds[resultIndex]}" +
                if (canvas.showResult) "" else " (showing original)"
        }
        if (!busy) btnCancel.text = "Cancel"
    }

    /** Shows why the app last exited (e.g. killed for low memory) and the tail of that session's log. */
    private fun showPreviousSession() {
        val cur = File(filesDir, "session.log")
        val prev = File(filesDir, "previous.log")
        if (cur.exists()) { prev.delete(); cur.renameTo(prev) }
        val lines = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val am = getSystemService(ActivityManager::class.java)
                am.getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull()?.let { info ->
                    val reason = when (info.reason) {
                        ApplicationExitInfo.REASON_LOW_MEMORY -> "killed by Android for low memory"
                        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
                        ApplicationExitInfo.REASON_CRASH -> "app crash"
                        ApplicationExitInfo.REASON_ANR -> "not responding (ANR)"
                        ApplicationExitInfo.REASON_SIGNALED -> "killed by signal ${info.status}"
                        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by user"
                        ApplicationExitInfo.REASON_EXIT_SELF -> "exited normally"
                        else -> "reason code ${info.reason}"
                    }
                    val pssMb = info.pss / 1024
                    val rssMb = info.rss / 1024
                    lines += "Last exit: $reason (memory at exit: PSS ${pssMb} MB, RSS ${rssMb} MB)" +
                        (info.description?.let { " – $it" } ?: "")
                }
            } catch (_: Throwable) { }
        }
        if (prev.exists()) {
            val tail = try { prev.readLines().takeLast(40) } catch (_: Throwable) { emptyList() }
            if (tail.isNotEmpty()) {
                lines += "--- end of previous session log ---"
                lines += tail
                lines += "--- current session ---"
            }
        }
        if (lines.isNotEmpty()) appendLog(lines.joinToString("\n"))
    }

    /**
     * ggml reads these when it first sets up the GPU, so they must be set before any
     * native call. "Safe mode" turns off matrix-core (cooperative matrix), integer-dot and
     * bfloat16 shaders, which Qualcomm's stock driver often fails to build.
     */
    /** Writes any uncaught error to the session log, so the next launch can show what happened. */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val logFile = File(filesDir, "session.log")
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val trace = android.util.Log.getStackTraceString(error).lines().take(25).joinToString("\n")
                logFile.appendText("E APP CRASH on ${thread.name}:\n$trace\n")
            } catch (_: Throwable) { }
            previous?.uncaughtException(thread, error)
        }
    }

    private var customDriverActive = false
    private var startupNotes = ""

    /** Opens the installed Turnip driver, if any. Must run before any other native call. */
    private fun applyGpuDriver() {
        val p = getSharedPreferences("settings", MODE_PRIVATE)
        val info = GpuDriver.installed(this) ?: return
        if (!p.getBoolean("driverEnabled", true)) return
        if (p.getBoolean("gpuInFlight", false)) {
            // The app died while this driver was in use: don't load it again automatically.
            p.edit().putBoolean("driverEnabled", false).apply()
            startupNotes += "The custom GPU driver was in use when the app closed, so it has been turned off. " +
                "Tap 'Install Turnip (.zip)' to try another version.\n"
            return
        }
        customDriverActive = try {
            SdNative.setGpuDriver(applicationInfo.nativeLibraryDir, info.dir.absolutePath, info.library,
                cacheDir.absolutePath)
        } catch (t: Throwable) { false }
        startupNotes += if (customDriverActive) "GPU driver: ${info.name} (custom)\n"
            else "Custom GPU driver ${info.name} could not be opened; using the system driver.\n"
    }

    private fun applyGpuEnv() {
        // Clear anything a library may have queued in the cache folder by earlier builds.
        try { cacheDir.listFiles()?.forEach { it.deleteRecursively() } } catch (_: Throwable) { }
        try { android.system.Os.setenv("ORT_DISABLE_TELEMETRY", "1", true) } catch (_: Throwable) { }
        applyGpuDriver()
        val safe = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("gpuSafe", true)
        val flags = listOf("GGML_VK_DISABLE_COOPMAT", "GGML_VK_DISABLE_COOPMAT2",
            "GGML_VK_DISABLE_INTEGER_DOT_PRODUCT", "GGML_VK_DISABLE_BFLOAT16",
            "GGML_VK_DISABLE_FUSION", "GGML_VK_DISABLE_MULTI_ADD", "GGML_VK_DISABLE_GRAPH_OPTIMIZE")
        // Half-precision GPU maths can overflow to NaN on some drivers (grey/black images).
        val f32 = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("gpuF32", false)
        try {
            if (f32) android.system.Os.setenv("GGML_VK_DISABLE_F16", "1", true)
            else android.system.Os.unsetenv("GGML_VK_DISABLE_F16")
        } catch (_: Throwable) { }
        try {
            for (f in flags) {
                if (safe) android.system.Os.setenv(f, "1", true) else android.system.Os.unsetenv(f)
            }
        } catch (_: Throwable) { }
    }

    /** Copies the bundled TAESD weights out of the APK once; null if this build has none. */
    private fun taesdFile(): File? {
        val out = File(filesDir, "taesd.safetensors")
        return try {
            assets.open("taesd.safetensors").use { input ->
                if (!out.exists() || out.length() != input.available().toLong()) {
                    out.outputStream().use { input.copyTo(it) }
                }
            }
            out
        } catch (_: Throwable) { null }
    }

    private fun gpuFailureHint() {
        if (loadedBackend == "cpu") return
        appendLog("GPU run failed. Things to try, in order: tick 'GPU safe mode' and restart the app; " +
            "choose 'GPU + CPU for VAE'; or switch back to CPU. Please send this log.")
    }

    /** Set while the GPU is in use; if the app dies meanwhile, the next launch falls back to CPU. */
    private fun markGpuInFlight(on: Boolean) {
        prefs.edit().putBoolean("gpuInFlight", on).commit()
    }

    private fun checkGpuCrashMarker() {
        if (!prefs.getBoolean("gpuInFlight", false)) return
        markGpuInFlight(false)
        spinCompute.setSelection(0)
        prefs.edit().putInt("compute", 0).apply()
        appendLog("The app closed while using the GPU last time, so it has been switched back to CPU. " +
            "Copy this log and send it over; you can pick GPU again under Model → Run on.")
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---------------------------------------------------------------- Mage UI & quick prompt chips

    private fun styleModeTab(btn: Button, active: Boolean) {
        btn.setBackgroundResource(if (active) R.drawable.bg_mage_pill_active else R.drawable.bg_mage_pill_inactive)
        btn.setTextColor(if (active) Color.parseColor("#FFFFFF") else Color.parseColor("#33475B"))
    }

    private fun updateDenoiseButtons() {
        val cur = editStrength.text.toString().trim().toFloatOrNull()
        val pairs = listOf(
            R.id.btnDenoiseSubtle to 0.45f,
            R.id.btnDenoiseBalanced to 0.65f,
            R.id.btnDenoiseStrong to 0.85f,
            R.id.btnDenoiseFull to 1.0f
        )
        for ((id, target) in pairs) {
            val b = findViewById<Button>(id)
            val active = cur != null && kotlin.math.abs(cur - target) < 0.03f
            b.setBackgroundResource(if (active) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_chip)
            b.setTextColor(if (active) Color.parseColor("#4B56E8") else Color.parseColor("#0E1B2B"))
        }
    }

    private data class PromptChip(val label: String, val tag: String)

    private fun chipCategories(): LinkedHashMap<String, List<PromptChip>> = linkedMapOf(
        "உடை மடிப்பு" to listOf(
            PromptChip("புடவை முட்டி வரை சொருகி", "traditional full-length saree pulled upward and tucked snugly at knee level waist with thick bunched fabric folds around waist and hips, bare calves below knees"),
            PromptChip("நைட்டி முட்டி வரை சொருகி", "full-length cotton nighty lifted upward and tucked into waist around knee height with thick bunched wrinkled fabric folds, bare calves below knees"),
            PromptChip("பாவாடை முட்டி வரை ஏற்றி", "long pavadai skirt hem hitched upward to knee level and gathered tightly into waist with crinkled bunched pleats, bare calves below knees"),
            PromptChip("மடித்து கட்டிய புடவை", "cotton saree pleated and tucked firmly at waist in heavy realistic cloth folds above knees, natural drape tension"),
            PromptChip("சாதாரண புடவை", "traditional full-length saree with crisp vertical center pleats and flowing pallu draped over shoulder"),
            PromptChip("நைட்டி", "comfortable full-length cotton house nighty dress with natural soft fabric drape"),
            PromptChip("நீள பாவாடை", "traditional long flowing pavadai skirt down to ankles with soft gathered waist folds"),
            PromptChip("நாகரிகமான நேர்த்தியான புடவை", "traditional full floor-length saree draped modestly to ankles, crisp vertical center pleats, neatly pinned pallu and smooth unbroken hemline")
        ),
        "உடல்வாகு" to listOf(
            PromptChip("பூசினாற்போல", "plump"),
            PromptChip("குள்ளமான / சிறிய உடல்வாகு", "petite"),
            PromptChip("இறுக்கமான மெலிந்த உடல்வாகு", "lean"),
            PromptChip("தசைப்பிடிப்பான உடல்வாகு", "muscular"),
            PromptChip("சராசரி உடல்வாகு", "average body"),
            PromptChip("வளைவு நெளிவான உடல்வாகு", "curvy"),
            PromptChip("கொழுகொழுப்பான உடல்வாகு", "chubby"),
            PromptChip("சதைப்பற்றான உடல்வாகு", "heavy-set"),
            PromptChip("பெரிய / பருமனான உடல்வாகு", "plus-size"),
            PromptChip("எடுப்பான உடல்வாகு", "full-figured")
        ),
        "வயிறு & தொடை" to listOf(
            PromptChip("தட்டையான வயிறு", "flat belly"),
            PromptChip("இடுப்பு மடிப்பு", "muffin top"),
            PromptChip("அடிவயிற்றுத் தொப்பை", "lower belly"),
            PromptChip("பருமனான தொடை", "thick thighs"),
            PromptChip("கனமான தொடை", "heavy thighs"),
            PromptChip("அகன்ற இடுப்பு", "wide hips"),
            PromptChip("பெரிய பின்பகுதி", "big butt"),
            PromptChip("மெலிந்த இடுப்பு", "slimmer waist"),
            PromptChip("மெலிந்த தொடை", "slender thighs")
        ),
        "நிலை & முழு உடல்" to listOf(
            PromptChip("தலை முதல் கால் வரை", "head to foot"),
            PromptChip("முழு உடல்", "full body portrait"),
            PromptChip("நிற்கும் நிலை", "standing pose"),
            PromptChip("உட்கார்ந்த நிலை", "sitting pose"),
            PromptChip("கால் விரித்து உட்கார்ந்து", "sitting legs apart"),
            PromptChip("மடக்கிய முழங்கால்", "bent knees"),
            PromptChip("படுக்கையில் படுத்து", "lying on bed"),
            PromptChip("தூங்கும் நிலை", "sleeping pose"),
            PromptChip("கால் விரித்த நிலை", "legs spread wide"),
            PromptChip("திறந்த கால்கள்", "open legs"),
            PromptChip("மண்டியிட்ட நிலை", "kneeling pose"),
            PromptChip("வெறும் பாதம்", "bare feet")
        ),
        "மார்பகம்" to listOf(
            PromptChip("பெரிய மார்பகம்", "large breasts"),
            PromptChip("மிகப் பெரிய மார்பகம்", "huge breasts"),
            PromptChip("நடுத்தர மார்பகம்", "medium breasts"),
            PromptChip("சிறிய மார்பகம்", "small breasts"),
            PromptChip("உறுதியான மார்பகம்", "perky breasts"),
            PromptChip("இயற்கை தொங்கும் மார்பகம்", "natural sagging breasts"),
            PromptChip("கனமான மார்பகம்", "heavy breasts"),
            PromptChip("உப்பிய காம்பு", "puffy nipples"),
            PromptChip("விறைத்த காம்பு", "erect nipples"),
            PromptChip("சிறிய காம்பு", "small nipples"),
            PromptChip("பெரிய கருவளையம்", "large areola"),
            PromptChip("கருமையான கருவளையம்", "dark areola"),
            PromptChip("இளஞ்சிவப்பு காம்பு", "pink nipples"),
            PromptChip("உள்ளடங்கிய காம்பு", "inverted nipples")
        ),
        "NSFW" to listOf(
            PromptChip("உடை இல்லாமல்", "nude"),
            PromptChip("நிர்வாணம்", "naked"),
            PromptChip("தணிக்கை இல்லை", "uncensored"),
            PromptChip("இயற்கை தோல்", "photorealistic skin"),
            PromptChip("இயற்கை வெளிச்சம்", "natural lighting"),
            PromptChip("துல்லிய உடல் அமைப்பு", "anatomically detailed")
        ),
        "ஆண்" to listOf(
            PromptChip("தசைப்பிடிப்பான ஆண்", "muscular man"),
            PromptChip("பெரிய ஆணுறுப்பு", "big cock"),
            PromptChip("தடித்த தண்டு", "thick shaft"),
            PromptChip("விறைத்த நிலை", "erect penis"),
            PromptChip("நரம்பு தெரியும்", "veiny"),
            PromptChip("அகன்ற தோள்பட்டை", "broad shoulders")
        ),
        "முடி" to listOf(
            PromptChip("இயற்கை அந்தரங்க முடி", "natural pubic hair"),
            PromptChip("அடர்த்தியான அந்தரங்க முடி", "thick pubic hair"),
            PromptChip("சீரமைக்கப்பட்ட முடி", "trimmed pubic hair"),
            PromptChip("முடி நிறைந்த பிறப்புறுப்பு", "hairy pussy"),
            PromptChip("இயற்கை உடல் முடி", "natural body hair"),
            PromptChip("அக்குள் முடி", "armpit hair"),
            PromptChip("மார்பு முடி", "chest hair")
        )
    )

    private fun loadCustomChips(): MutableList<String> {
        val raw = prefs.getString("custom_prompt_chips", "[]") ?: "[]"
        val list = mutableListOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) list += s
            }
        } catch (_: Throwable) { }
        return list
    }

    private fun saveCustomChips(list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString("custom_prompt_chips", arr.toString()).apply()
    }

    private fun setupPromptChips() {
        renderCategoryTabs()
        renderPromptChips()
        updateDenoiseButtons()
        updateTokenViewer()
    }

    private fun estimateClipTokens(text: String): Pair<Int, List<Pair<String, Int>>> {
        val clean = text.trim()
        if (clean.isEmpty()) return 0 to emptyList()
        val matcher = Regex("""[A-Za-z0-9']+|[.,!?;:\-()/\[\]]|[^\sA-Za-z0-9.,!?;:\-()/\[\]']+""")
        val pieces = mutableListOf<Pair<String, Int>>()
        var total = 0
        for (m in matcher.findAll(clean)) {
            val w = m.value
            val t = when {
                w.length == 1 && !w[0].isLetterOrDigit() -> 1
                w.all { it.code < 128 } -> {
                    if (w.length <= 7) 1 else ((w.length + 4) / 5)
                }
                else -> maxOf(1, (w.toByteArray().size + 1) / 2)
            }
            pieces += w to t
            total += t
        }
        return total to pieces
    }

    private fun updateTokenViewer() {
        val txtSummary = findViewById<TextView>(R.id.txtTokenSummary) ?: return
        val prog = findViewById<ProgressBar>(R.id.progTokens) ?: return
        val txtNeg = findViewById<TextView>(R.id.txtTokenNegSummary)
        val rowPills = findViewById<LinearLayout>(R.id.rowTokenPills)
        val viewer = findViewById<View>(R.id.layoutTokenViewer)

        val promptText = editPrompt.text.toString()
        val (posTokens, pieces) = estimateClipTokens(promptText)
        val hasNonAscii = promptText.any { it.code >= 128 }
        val chunkLimit = if (posTokens <= 75) 75 else ((posTokens - 1) / 75 + 1) * 75
        val chunkNum = ((maxOf(1, posTokens) - 1) / 75) + 1
        val balance = chunkLimit - posTokens

        val summaryColor = when {
            hasNonAscii -> Color.parseColor("#D97706")
            posTokens > 75 -> Color.parseColor("#0891B2")
            posTokens >= 60 -> Color.parseColor("#4B56E8")
            else -> Color.parseColor("#33475B")
        }
        val chunkTag = if (posTokens > 75) " (Chunk $chunkNum)" else ""
        val warnTag = if (hasNonAscii) " · ⚠ English tags சிறந்தது" else ""
        val dressGuardTag = if (DressStylePhysics.hasDressTuckCue(promptText)) " · 👗 Dress Fold Guard ON" else ""
        txtSummary.text = "Tokens: $posTokens / $chunkLimit$chunkTag · மீதி (Balance): $balance$warnTag$dressGuardTag"
        txtSummary.setTextColor(summaryColor)

        prog.max = chunkLimit
        prog.progress = posTokens.coerceAtMost(chunkLimit)
        prog.progressTintList = android.content.res.ColorStateList.valueOf(summaryColor)

        if (viewer != null && viewer.visibility == View.VISIBLE && rowPills != null) {
            val (negTokens, _) = estimateClipTokens(editNegative.text.toString())
            val negLimit = if (negTokens <= 75) 75 else ((negTokens - 1) / 75 + 1) * 75
            txtNeg?.text = "Negative Prompt: $negTokens / $negLimit · மீதி (Balance): ${negLimit - negTokens}"

            rowPills.removeAllViews()
            val d = resources.displayMetrics.density
            var running = 0
            for ((word, tCount) in pieces) {
                running += tCount
                val inChunk1 = running <= 75
                val pill = TextView(this).apply {
                    text = if (tCount > 1) "$word (${tCount}t)" else word
                    textSize = 10.5f
                    setPadding((7 * d).toInt(), (3 * d).toInt(), (7 * d).toInt(), (3 * d).toInt())
                    setBackgroundResource(if (inChunk1) R.drawable.bg_mage_chip else R.drawable.bg_mage_chip_active)
                    setTextColor(if (inChunk1) Color.parseColor("#33475B") else Color.parseColor("#4B56E8"))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = (4 * d).toInt() }
                }
                rowPills.addView(pill)
            }
            if (pieces.isEmpty()) {
                rowPills.addView(TextView(this).apply {
                    text = "Prompt box காலியாக உள்ளது — மேலே தமிழ் chips-ஐத் தட்டவும்"
                    textSize = 10.5f
                    setTextColor(Color.parseColor("#476074"))
                })
            }
        }
    }

    private fun renderCategoryTabs() {
        rowPromptCategories.removeAllViews()
        val cats = listOf("All") + chipCategories().keys.toList() + listOf("Custom")
        val d = resources.displayMetrics.density
        for (cat in cats) {
            val active = cat == selectedChipCategory
            val btn = Button(this).apply {
                text = cat
                isAllCaps = false
                textSize = 11f
                setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
                setBackgroundResource(if (active) R.drawable.bg_mage_pill_active else R.drawable.bg_mage_pill_inactive)
                setTextColor(if (active) Color.parseColor("#FFFFFF") else Color.parseColor("#33475B"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (30 * d).toInt()
                ).apply { marginEnd = (6 * d).toInt() }
                setOnClickListener {
                    selectedChipCategory = cat
                    renderCategoryTabs()
                    renderPromptChips()
                }
            }
            rowPromptCategories.addView(btn)
        }
    }

    private fun renderPromptChips() {
        rowPromptChips.removeAllViews()
        val d = resources.displayMetrics.density
        val custom = loadCustomChips().map { PromptChip(it, it) }
        val groups = chipCategories()
        val chips: List<PromptChip> = when (selectedChipCategory) {
            "All" -> custom + groups.values.flatten()
            "Custom" -> custom
            else -> groups[selectedChipCategory].orEmpty()
        }
        val activeTokens = editPrompt.text.toString()
            .split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        val addBtn = Button(this).apply {
            text = "+ Custom"
            isAllCaps = false
            textSize = 12f
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            setBackgroundResource(R.drawable.bg_mage_chip_active)
            setTextColor(Color.parseColor("#4B56E8"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (34 * d).toInt()
            ).apply { marginEnd = (6 * d).toInt() }
            setOnClickListener { askAddCustomChip() }
        }
        rowPromptChips.addView(addBtn)

        val customSet = custom.map { it.tag.lowercase() }.toSet()
        val fullPromptText = editPrompt.text.toString()
        for (item in chips.distinctBy { it.tag.lowercase() }) {
            val isOn = DressStylePhysics.isChipActive(fullPromptText, item.tag)
            val isCustom = customSet.contains(item.tag.lowercase())
            val chip = Button(this).apply {
                text = if (isOn) "✓ ${item.label}" else "+ ${item.label}"
                isAllCaps = false
                textSize = 12f
                setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
                setBackgroundResource(if (isOn) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_chip)
                setTextColor(if (isOn) Color.parseColor("#4B56E8") else Color.parseColor("#33475B"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (34 * d).toInt()
                ).apply { marginEnd = (6 * d).toInt() }
                setOnClickListener { togglePromptTag(item.tag) }
                if (isCustom) {
                    setOnLongClickListener {
                        android.app.AlertDialog.Builder(this@MainActivity)
                            .setTitle("Remove custom chip?")
                            .setMessage("Delete '${item.label}' from custom chips?")
                            .setPositiveButton("Delete") { _, _ ->
                                val list = loadCustomChips().filterNot { it.equals(item.tag, ignoreCase = true) }
                                saveCustomChips(list)
                                renderPromptChips()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                        true
                    }
                }
            }
            rowPromptChips.addView(chip)
        }
    }

    private fun togglePromptTag(tag: String) {
        val updated = DressStylePhysics.toggleTag(editPrompt.text.toString(), tag)
        editPrompt.setText(updated)
        editPrompt.setSelection(updated.length)
    }

    private fun askAddCustomChip() {
        val input = EditText(this).apply {
            hint = "Enter prompt tag, e.g. curvy, thick hair"
            setSingleLine()
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Add custom prompt chip")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val tag = input.text.toString().trim()
                if (tag.isEmpty()) return@setPositiveButton
                val list = loadCustomChips()
                if (list.none { it.equals(tag, ignoreCase = true) }) {
                    list.add(0, tag)
                    saveCustomChips(list)
                }
                renderPromptChips()
                toast("Added '$tag' (long-press to remove)")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------------------------------------------------------- Output Preview, Zoom & Settings Screen

    private fun showSettingsScreen(show: Boolean) {
        screenSettings.visibility = if (show) View.VISIBLE else View.GONE
        if (::screenGallery.isInitialized) screenGallery.visibility = View.GONE
        screenHome.visibility = if (show) View.GONE else View.VISIBLE
        if (show) {
            refreshMobileUploadSlots()
            applyFeatureCardExpansion()
            selectSettingsTab(0)
            refreshHardwareStatusUi()
        }
        if (!show) savePrefs()
        updateUi()
    }

    private fun showGalleryScreen(show: Boolean) {
        screenGallery.visibility = if (show) View.VISIBLE else View.GONE
        screenSettings.visibility = View.GONE
        screenHome.visibility = if (show) View.GONE else View.VISIBLE
        if (show) {
            refreshAppGalleryFromDisk()
        }
        updateUi()
    }

    private fun scrollToOutputPreview() {
        homeScroll.post {
            homeScroll.smoothScrollTo(0, cardOutput.top)
        }
    }

    private fun updateOutputPreview() {
        cardOutput.visibility = View.VISIBLE
        val res = currentResult()
        if (res == null) {
            imgOutputPreview.bitmap = null
            imgOutputPreview.visibility = View.INVISIBLE
            txtOutputPlaceholder.visibility = View.VISIBLE
            txtOutputZoomBadge.text = "1.0x"
            lastOutputBitmapRef = null
            btnCompareOutput.isEnabled = false
            btnCompareOutput.text = "Before / After"
            btnCompareOutput.setBackgroundResource(R.drawable.bg_mage_chip)
            btnResetZoomOutput.isEnabled = false
            btnZoomOutput.isEnabled = false
            return
        }
        txtOutputPlaceholder.visibility = View.GONE
        imgOutputPreview.visibility = View.VISIBLE
        val orig = if (mode == 0) canvas.image else (stylizeSource ?: canvas.image)
        val shown = if (comparingOutput && orig != null) orig else res
        if (lastOutputBitmapRef !== res) {
            lastOutputBitmapRef = res
            imgOutputPreview.resetZoom()
        }
        imgOutputPreview.bitmap = shown
        btnCompareOutput.isEnabled = orig != null
        btnResetZoomOutput.isEnabled = true
        btnZoomOutput.isEnabled = true
        btnCompareOutput.text = if (comparingOutput) "Showing: Original" else "Before / After"
        btnCompareOutput.setBackgroundResource(if (comparingOutput) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_chip)
    }

    private fun applyVersionBadge() {
        val coreBadge = try { getString(R.string.inpaint_version_badge) } catch (_: Throwable) { "V0.1.0" }
        val badgeText = try {
            val pkg = packageManager.getPackageInfo(packageName, 0)
            val buildNo = if (Build.VERSION.SDK_INT >= 28) pkg.longVersionCode else @Suppress("DEPRECATION") pkg.versionCode.toLong()
            if (packageName == "com.nvmkdream.inpaint.stableandroid") {
                "${pkg.versionName ?: coreBadge} · Build $buildNo"
            } else {
                "Inpaint $coreBadge · App ${pkg.versionName ?: ""} ($buildNo)"
            }
        } catch (_: Throwable) {
            coreBadge
        }
        txtAppVersion.text = badgeText
        appendLog("Version info: $badgeText")
    }

    private fun refreshAppGalleryFromDisk() {
        if (!::galleryStore.isInitialized) return
        thread(name = "load-app-gallery") {
            val loaded = galleryStore.loadAll()
            ui.post {
                galleryItems = loaded
                renderAppGallery()
            }
        }
    }

    private fun recordRecentInpaint(bmp: Bitmap, seed: Long, modeName: String, promptText: String) {
        if (bmp.isRecycled || !::galleryStore.isInitialized) return
        val copy = try { bmp.copy(Bitmap.Config.ARGB_8888, false) } catch (_: Throwable) { null } ?: return
        thread(name = "save-app-gallery") {
            try {
                val saved = galleryStore.saveGenerated(copy, promptText, modeName, seed)
                val all = galleryStore.loadAll()
                ui.post {
                    lastGeneratedGalleryId = saved.id
                    galleryItems = all
                    renderAppGallery()
                    appendLog("App Gallery: stored [$modeName] ${copy.width}x${copy.height} (seed=$seed) · total=${all.size}")
                }
            } catch (t: Throwable) {
                ui.post { appendLog("App Gallery store failed: ${t.message}") }
            } finally {
                copy.recycle()
            }
        }
    }

    private fun renderAppGallery() {
        if (!::btnOpenGallery.isInitialized) return
        btnOpenGallery.text = if (galleryItems.isEmpty()) "🖼 Gallery" else "🖼 Gallery (${galleryItems.size})"
        txtGalleryTitle.text = "Gallery (${galleryItems.size})"
        val showingFav = galleryFilterFav
        txtGalleryTabAll.setTextColor(Color.parseColor(if (!showingFav) "#4B56E8" else "#33475B"))
        txtGalleryTabFav.setTextColor(Color.parseColor(if (showingFav) "#4B56E8" else "#33475B"))
        indGalleryAll.setBackgroundColor(if (!showingFav) Color.parseColor("#4B56E8") else Color.TRANSPARENT)
        indGalleryFav.setBackgroundColor(if (showingFav) Color.parseColor("#4B56E8") else Color.TRANSPARENT)

        val shown = if (showingFav) galleryItems.filter { it.isFavorite } else galleryItems
        if (shown.isEmpty()) {
            galleryScroll.visibility = View.GONE
            galleryEmptyCard.visibility = View.VISIBLE
            txtGalleryEmptyTitle.text = if (showingFav) "No favorites yet" else "No images yet"
            txtGalleryEmptySub.text = if (showingFav) {
                "Tap the heart icon on any image to save it to Favorites."
            } else {
                "Generated images appear here automatically.\nMobile Gallery & Cloud only save when you press Save."
            }
            return
        }
        galleryEmptyCard.visibility = View.GONE
        galleryScroll.visibility = View.VISIBLE
        GalleryScreenUi.renderGrid(
            ctx = this,
            container = galleryGridContainer,
            items = shown,
            onOpen = { item -> openGalleryItemFullscreen(item) },
            onToggleFavorite = { item -> toggleGalleryFavorite(item.id) },
            onDeleteConfirmed = { item -> deleteGalleryItem(item.id) }
        )
    }

    private fun toggleGalleryFavorite(id: String) {
        thread(name = "fav-app-gallery") {
            val updated = galleryStore.toggleFavorite(id)
            ui.post {
                galleryItems = updated
                renderAppGallery()
            }
        }
    }

    private fun deleteGalleryItem(id: String) {
        thread(name = "del-app-gallery") {
            val updated = galleryStore.delete(id)
            ui.post {
                galleryItems = updated
                renderAppGallery()
                toast("Deleted from gallery")
            }
        }
    }

    private fun openGalleryItemFullscreen(item: AppGalleryItem) {
        GalleryScreenUi.showFullscreen(
            ctx = this,
            initialItem = item,
            onGetFresh = { id -> galleryItems.firstOrNull { it.id == id } },
            onToggleFavorite = { it -> toggleGalleryFavorite(it.id) },
            onSaveGallery = { _, bmp -> openSaveGalleryPopupForBitmap(bmp) },
            onSaveCloud = { it, bmp -> openSaveCloudPopupForBitmap(bmp, it.id) },
            onUseInInpaint = { _, bmp ->
                val copy = bmp.copy(Bitmap.Config.ARGB_8888, true)
                showGalleryScreen(false)
                if (mode != 0) switchMode(0)
                setUnifiedSourceBitmap(copy, fromStylize = false)
                toast("Loaded into Inpaint source")
            },
            onReusePrompt = { promptText ->
                showGalleryScreen(false)
                editPrompt.setText(promptText)
                renderPromptChips()
                updateTokenViewer()
                toast("Prompt loaded")
            },
            onDeleteConfirmed = { it -> deleteGalleryItem(it.id) }
        )
    }

    private fun showZoomOutputDialog() {
        val res = currentResult() ?: return
        val orig = if (mode == 0) canvas.image else (stylizeSource ?: canvas.image)
        var showOrig = false

        val dlg = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#EBF7FC"))
        }
        val zoomView = ZoomImageView(this).apply {
            bitmap = res
        }
        root.addView(zoomView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val d = resources.displayMetrics.density
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            setBackgroundColor(Color.parseColor("#EBF7FC"))
        }
        val hint = TextView(this).apply {
            text = "Pinch to zoom · Double-tap"
            textSize = 12f
            setTextColor(Color.parseColor("#33475B"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClose = Button(this).apply {
            text = "✕ Close"
            isAllCaps = false
            textSize = 12f
            setTextColor(Color.parseColor("#0E1B2B"))
            setBackgroundResource(R.drawable.bg_mage_btn_secondary)
            setOnClickListener { dlg.dismiss() }
        }
        topBar.addView(hint)
        topBar.addView(btnClose)
        root.addView(topBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        ))

        val botBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
            setBackgroundColor(Color.parseColor("#F5FFFFFF"))
        }
        val btnCmp = Button(this).apply {
            text = "Before / After"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.parseColor("#0E1B2B"))
            setBackgroundResource(R.drawable.bg_mage_btn_secondary)
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply { marginEnd = (8 * d).toInt() }
            setOnClickListener {
                if (orig == null) return@setOnClickListener
                showOrig = !showOrig
                zoomView.bitmap = if (showOrig) orig else res
                text = if (showOrig) "Showing Original" else "Before / After"
            }
        }
        val btnDl = Button(this).apply {
            text = "⬇ Download PNG"
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_mage_btn_primary)
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f)
            setOnClickListener { saveResult() }
        }
        botBar.addView(btnCmp)
        botBar.addView(btnDl)
        root.addView(botBar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ))

        dlg.setContentView(root)
        dlg.show()
    }

    // ---------------------------------------------------------------- In-app Model Auto-Downloader (All Models)

    private fun onCheckpointDownloadOrSelect(spec: ModelDownloader.Spec) {
        if (busy) return
        if (ModelDownloader.isDownloaded(this, spec)) {
            val f = ModelDownloader.targetFile(this, spec)
            modelFile = f
            savePrefs()
            updateUi()
            android.app.AlertDialog.Builder(this)
                .setTitle("✓ Already Downloaded")
                .setMessage("${spec.title} is already saved inside the app (${ModelStore.gb(f.length())}).\n\nLoad it into memory now?")
                .setPositiveButton("Load Model") { _, _ -> loadModel() }
                .setNegativeButton("Keep Selected", null)
                .show()
        } else {
            confirmDownloadSpec(spec)
        }
    }

    private fun refreshDownloadButtonBadges() {
        fun styleCheckpointBtn(id: Int, spec: ModelDownloader.Spec, shortName: String, sizeLabel: String, primaryDefault: Boolean) {
            val btn = findViewById<Button>(id)
            val downloaded = ModelDownloader.isDownloaded(this, spec)
            val part = ModelDownloader.partBytes(this, spec)
            val isSelected = modelFile?.name == spec.fileName
            btn.text = when {
                downloaded && isSelected && loadedModelName == spec.fileName -> "✓ Loaded: $shortName ($sizeLabel)"
                downloaded && isSelected -> "✓ Downloaded · Selected: $shortName (Tap to Load)"
                downloaded -> "✓ Downloaded: $shortName ($sizeLabel · Tap to Select)"
                part > 1024 * 1024 -> "⏯ Resume: $shortName (${ModelStore.gb(part)} saved)"
                else -> "⬇ Auto-Download: $shortName ($sizeLabel)"
            }
            btn.setBackgroundResource(
                when {
                    downloaded -> R.drawable.bg_mage_chip_active
                    primaryDefault -> R.drawable.bg_mage_btn_primary
                    else -> R.drawable.bg_mage_btn_secondary
                }
            )
            btn.setTextColor(if (!downloaded && primaryDefault) 0xFFFFFFFF.toInt() else if (downloaded) 0xFF4B56E8.toInt() else 0xFF0E1B2B.toInt())
        }

        styleCheckpointBtn(R.id.btnDlAbsReal, ModelDownloader.checkpoints.first { it.id == "absreal181" }, "AbsoluteReality v1.8.1 Inpaint", "3.97 GB", true)
        styleCheckpointBtn(R.id.btnDlRv6, ModelDownloader.checkpoints.first { it.id == "rv6" }, "Realistic Vision V6.0 Inpaint", "1.99 GB", false)
        styleCheckpointBtn(R.id.btnDlRv51, ModelDownloader.checkpoints.first { it.id == "rv51" }, "Realistic Vision V5.1 Inpaint", "1.99 GB", false)
        styleCheckpointBtn(R.id.btnDlDelib, ModelDownloader.checkpoints.first { it.id == "delib6" }, "Deliberate v6 Inpaint", "1.99 GB", false)

        val samOk = ModelDownloader.samInstalled(this)
        findViewById<TextView>(R.id.txtSam).text = if (samOk) "✓ Auto Tap Mask (SlimSAM): Ready" else "Auto Tap Mask (SlimSAM): not downloaded (13 MB)"
        findViewById<Button>(R.id.btnDlSam).apply {
            text = if (samOk) "✓ Downloaded: SlimSAM Auto-Mask (13 MB · Ready)" else "⬇ Get Auto Tap Mask · SlimSAM (13 MB)"
            setBackgroundResource(if (samOk) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        val rmbgOk = ModelDownloader.isDownloaded(this, ModelDownloader.birefnetLite)
        findViewById<TextView>(R.id.txtRmbg).text = if (rmbgOk) "✓ Remove BG (BiRefNet Lite): Ready" else "Remove BG (BiRefNet Lite · RMBG 2.0): not downloaded"
        findViewById<Button>(R.id.btnDlRmbg).apply {
            text = if (rmbgOk) "✓ Downloaded: BiRefNet Lite (109 MB · Ready)" else "⬇ Get Remove BG · BiRefNet Lite (109 MB)"
            setBackgroundResource(if (rmbgOk) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        val hairOk = ModelDownloader.isDownloaded(this, ModelDownloader.faceParser)
        val hairPart = ModelDownloader.partBytes(this, ModelDownloader.faceParser)
        findViewById<TextView>(R.id.txtHairParser).text = when {
            hairOk -> "✓ Hair & Face Parser (Option 1 ONNX): Ready"
            hairPart > 512 * 1024 -> "Hair & Face Parser (ONNX): ${hairPart / (1024 * 1024)} MB / 85 MB saved"
            else -> "Hair & Face Parser (Option 1 ONNX): not downloaded (85 MB)"
        }
        findViewById<Button>(R.id.btnDlHairParser).apply {
            text = when {
                hairOk -> "✓ Downloaded: Hair & Face Parser (85 MB · Ready)"
                hairPart > 512 * 1024 -> "⏯ Resume: Hair & Face Parser (${hairPart / (1024 * 1024)} MB / 85 MB)"
                else -> "⬇ Get Hair & Face Parser · ONNX (85 MB)"
            }
            setBackgroundResource(if (hairOk) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        val lamaOk = ModelDownloader.isDownloaded(this, ModelDownloader.lamaInpaint)
        val lamaPart = ModelDownloader.partBytes(this, ModelDownloader.lamaInpaint)
        findViewById<TextView>(R.id.txtLama).text = when {
            lamaOk -> "✓ LaMa Magic Eraser (ONNX): Ready (1-3s no-prompt erase)"
            lamaPart > 512 * 1024 -> "LaMa Magic Eraser (ONNX): ${lamaPart / (1024 * 1024)} MB / 198 MB saved"
            else -> "LaMa Magic Eraser (ONNX): not downloaded (198 MB)"
        }
        findViewById<Button>(R.id.btnDlLama).apply {
            text = when {
                lamaOk -> "✓ Downloaded: LaMa Magic Eraser (198 MB · Ready)"
                lamaPart > 512 * 1024 -> "⏯ Resume: LaMa Magic Eraser (${lamaPart / (1024 * 1024)} MB / 198 MB)"
                else -> "⬇ Get LaMa Magic Eraser · Instant ONNX (198 MB)"
            }
            setBackgroundResource(if (lamaOk) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        val detOk = ModelDownloader.detailerInstalled(this)
        findViewById<TextView>(R.id.txtDetailer).text = if (detOk) "✓ Face & Hand Detector (YuNet + YOLOv8n): Ready" else "Face & Hand Auto-Fix (ADetailer): Face fallback ready · Get full 12 MB"
        findViewById<Button>(R.id.btnDlDetailer).apply {
            text = if (detOk) "✓ Downloaded: Face & Hand Detector (12 MB · Ready)" else "⬇ Get Face & Hand Detector (12 MB)"
            setBackgroundResource(if (detOk) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        val upOk = ModelDownloader.isDownloaded(this, ModelDownloader.esrganX2)
        findViewById<TextView>(R.id.txtUpscaler).text = if (upOk) "✓ GPU Upscaler (RealESRGAN x2+): Ready" else "GPU Upscaler (RealESRGAN x2+): not downloaded (64 MB)"
        findViewById<Button>(R.id.btnDlUpscaler).apply {
            text = if (upOk) "✓ Downloaded: RealESRGAN x2+ (64 MB · Ready)" else "⬇ Get RealESRGAN x2+ Upscaler (64 MB)"
            setBackgroundResource(if (upOk) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        val poseOk = ModelDownloader.isDownloaded(this, ModelDownloader.openposeControlNet)
        findViewById<TextView>(R.id.txtOpenPose).text = when {
            openPoseLoaded -> "✓ OpenPose ControlNet: Loaded & Active"
            poseOk -> "✓ OpenPose ControlNet: Downloaded (auto-loads on Pose Inpaint)"
            else -> "OpenPose ControlNet (Pose Change): not downloaded (689 MB)"
        }
        findViewById<Button>(R.id.btnDlOpenPose).apply {
            text = if (poseOk) "✓ Downloaded: OpenPose ControlNet (689 MB · Ready)" else "⬇ Get OpenPose ControlNet (689 MB)"
            setBackgroundResource(if (poseOk) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        findViewById<Button>(R.id.btnDlLora).apply {
            val spec = ModelDownloader.lcmLora
            val downloaded = ModelDownloader.isDownloaded(this@MainActivity, spec)
            val part = ModelDownloader.partBytes(this@MainActivity, spec)
            text = when {
                downloaded -> "✓ Downloaded: LCM LoRA SD 1.5 (128 MB · Ready)"
                part > 512 * 1024 -> "⏯ Resume: LCM LoRA (${part / (1024 * 1024)} MB / 128 MB)"
                else -> "⬇ Auto-Download: LCM LoRA SD 1.5 (128 MB)"
            }
            setBackgroundResource(if (downloaded) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        findViewById<Button>(R.id.btnDlMotion).apply {
            val spec = ModelDownloader.motionModule
            val downloaded = ModelDownloader.isDownloaded(this@MainActivity, spec)
            val part = ModelDownloader.partBytes(this@MainActivity, spec)
            text = when {
                downloaded -> "✓ Downloaded: AnimateDiff v3 Motion (1.56 GB · Ready)"
                part > 1024 * 1024 -> "⏯ Resume: AnimateDiff v3 (${ModelStore.gb(part)} saved)"
                else -> "⬇ Auto-Download: AnimateDiff v3 Motion Module (1.56 GB)"
            }
            setBackgroundResource(if (downloaded) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        findViewById<Button>(R.id.btnDlDescribe).apply {
            val have = ModelDownloader.describeDownloadedCount(this@MainActivity)
            val dir = File(filesDir, "describe")
            val partial = ModelDownloader.describeFiles.any { ModelDownloader.partBytes(this@MainActivity, it, dir) > 256 * 1024 }
            text = when {
                have == ModelDownloader.describeFiles.size -> "✓ Downloaded: Florence-2 Describe (4/4 files · Ready)"
                have > 0 || partial -> "⏯ Resume: Florence-2 Describe ($have/4 files saved · 262 MB)"
                else -> "⬇ Auto-Download: Florence-2 Describe Bundle (4 files · 262 MB)"
            }
            setBackgroundResource(if (have == ModelDownloader.describeFiles.size) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        findViewById<Button>(R.id.btnDlTurnip).apply {
            val installed = GpuDriver.installed(this@MainActivity)
            text = if (installed != null)
                "✓ Installed: ${installed.name} (Tap to Reinstall)"
            else
                "⬇ Auto-Download: Mesa Turnip Adreno Driver v26 R8 (3.3 MB)"
            setBackgroundResource(if (installed != null) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_secondary)
        }

        // Update 5 Feature Card Status Badges + Honor NPU .zip buttons
        val hasSdBase = modelFile != null || ModelStore.library(this).isNotEmpty()
        val hasLcm = findLcmLoraFile() != null
        findViewById<TextView>(R.id.txtBadgeFeatSd).text = when {
            loadedModelName != null -> "✓ Loaded: ${shortModelLabel(loadedModelName!!)} · LCM: ${if (hasLcm) "Ready" else "Not set"}"
            hasSdBase -> "✓ Checkpoint Ready · LCM: ${if (hasLcm) "Ready" else "Optional"}"
            else -> "Not downloaded · Tap to get SD 1.5 Inpaint & LCM"
        }
        val npuSpecs = LocalDreamNpuEngine.catalog()
        val installedNpuCount = npuSpecs.count { LocalDreamNpuEngine.isInstalled(this, it) }
        val selNpuSpec = activeNpuSpec()
        findViewById<TextView>(R.id.txtBadgeFeatNpu).text = when {
            activeEngine == "npu" && LocalDreamNpuEngine.isInstalled(this, selNpuSpec) ->
                "⚡ ACTIVE: ${selNpuSpec.title} ($installedNpuCount .zip ready)"
            installedNpuCount > 0 -> "✓ $installedNpuCount .zip ready (${selNpuSpec.title})"
            else -> "Snapdragon ${LocalDreamNpuEngine.getSocModel()} · Tap to get NPU .zip"
        }
        findViewById<TextView>(R.id.txtBadgeFeatLama).text = if (lamaOk) "✓ Ready (1-3s no-prompt erase)" else "Not downloaded (198 MB ONNX)"
        findViewById<TextView>(R.id.txtBadgeFeatSam).text =
            "SlimSAM: ${if (samOk) "✓" else "13 MB"} · Remove BG: ${if (rmbgOk) "✓" else "109 MB"}"
        findViewById<TextView>(R.id.txtBadgeFeatAddons).text =
            "Face/Hand: ${if (detOk) "✓" else "12 MB"} · Up2x: ${if (upOk) "✓" else "64 MB"} · Pose: ${if (poseOk) "✓" else "689 MB"}"

        val btnIdMap = listOf(
            "rv_hyper_npu" to R.id.btnNpuDlRvHyper,
            "abs_reality_npu" to R.id.btnNpuDlAbsReal,
            "realisian_v6_npu" to R.id.btnNpuDlRealisian,
            "abs_reality_mnn" to R.id.btnNpuDlMnn,
        )
        for ((id, btnId) in btnIdMap) {
            val spec = npuSpecs.first { it.id == id }
            val installed = LocalDreamNpuEngine.isInstalled(this, spec)
            val part = LocalDreamNpuEngine.partBytes(this, spec)
            val isSel = selectedNpuModelId == spec.id
            findViewById<Button>(btnId).apply {
                text = when {
                    installed && isSel -> "✓ Selected & Ready: ${spec.title}"
                    installed -> "✓ Ready (Tap to Select): ${spec.title}"
                    part > 1024 * 1024 -> "⏯ Resume ${spec.title} (${ModelStore.gb(part)} saved)"
                    else -> "⬇ Get ${spec.title} (${spec.subtitle.substringAfterLast("·").trim()})"
                }
                setBackgroundResource(
                    when {
                        installed && isSel -> R.drawable.bg_mage_chip_active
                        installed -> R.drawable.bg_mage_btn_secondary
                        spec.id == "rv_hyper_npu" -> R.drawable.bg_mage_btn_primary
                        else -> R.drawable.bg_mage_btn_secondary
                    }
                )
                setTextColor(
                    when {
                        !installed && spec.id == "rv_hyper_npu" -> 0xFFFFFFFF.toInt()
                        installed && isSel -> 0xFF4B56E8.toInt()
                        else -> 0xFF0E1B2B.toInt()
                    }
                )
            }
        }
        val npuSelInstalled = LocalDreamNpuEngine.isInstalled(this, selNpuSpec)
        btnUseNpuEngine.text = if (activeEngine == "npu") "✓ NPU Engine Active" else "⚡ Activate NPU"
        btnUseNpuEngine.setBackgroundResource(if (activeEngine == "npu") R.drawable.bg_mage_chip_active else R.drawable.bg_mage_btn_primary)
        btnUseNpuEngine.setTextColor(if (activeEngine == "npu") 0xFF4B56E8.toInt() else 0xFFFFFFFF.toInt())
        btnNpuWarmup.isEnabled = !busy && npuSelInstalled
        btnNpuDelete.isEnabled = !busy && npuSelInstalled
        val npuLogs = LocalDreamNpuEngine.recentLog()
        if (npuLogs.isNotBlank()) {
            txtNpuLogPreview.visibility = View.VISIBLE
            txtNpuLogPreview.text = npuLogs.lines().takeLast(4).joinToString("\n")
        } else {
            txtNpuLogPreview.visibility = View.GONE
        }
    }

    private fun findLcmLoraFile(): File? {
        val exact = ModelDownloader.targetFile(this, ModelDownloader.lcmLora)
        if (ModelDownloader.isDownloaded(this, ModelDownloader.lcmLora)) return exact
        return ModelStore.dir(this, "loras").listFiles()?.firstOrNull {
            it.isFile && it.name.contains("lcm", ignoreCase = true) && it.length() > 1_000_000L
        }
    }

    private fun activeNpuSpec(): LocalDreamNpuEngine.NpuModelSpec =
        LocalDreamNpuEngine.findSpec(selectedNpuModelId)
            ?: LocalDreamNpuEngine.firstInstalledSpec(this)
            ?: LocalDreamNpuEngine.catalog().first()

    private fun toggleFeatureCard(index: Int) {
        if (index in featureCardsExpanded.indices) {
            featureCardsExpanded[index] = !featureCardsExpanded[index]
            expandedFeatureCard = index
        }
        applyFeatureCardExpansion()
        savePrefs()
    }

    private fun applyFeatureCardExpansion() {
        val bodies = listOf(
            R.id.bodyFeatSdInpaint to R.id.arrowFeatSd,
            R.id.bodyFeatNpuZip to R.id.arrowFeatNpu,
            R.id.bodyFeatLama to R.id.arrowFeatLama,
            R.id.bodyFeatSamRmbg to R.id.arrowFeatSam,
            R.id.bodyFeatAddons to R.id.arrowFeatAddons,
        )
        bodies.forEachIndexed { i, (bodyId, arrowId) ->
            val open = featureCardsExpanded.getOrElse(i) { true }
            findViewById<View>(bodyId).visibility = if (open) View.VISIBLE else View.GONE
            findViewById<TextView>(arrowId).text = if (open) "▾" else "▸"
        }
    }

    private fun applySmartDefaultsIfNeeded() {
        if (prefs.getBoolean("v25SpeedDefaultsApplied", false)) return
        chkFastVae.isChecked = true
        spinArea.setSelection(0) // Only masked
        if (detectedVulkanName.isNotEmpty() && spinCompute.selectedItemPosition == 0) {
            spinCompute.setSelection(1) // GPU (Vulkan)
        }
        val (ramGb, _) = LocalDreamNpuEngine.getDeviceRamGb(this)
        if (ramGb in 1.0..9.5 && spinWeights.selectedItemPosition == 0) {
            spinWeights.setSelection(2) // Q8_0 (less RAM)
        }
        if (turboTier == 0 && turboEnabled) turboTier = 2
        if (turboTier > 0) {
            setTurboTier(turboTier, fromUser = false)
        }
        prefs.edit().putBoolean("v25SpeedDefaultsApplied", true).apply()
        savePrefs()
        appendLog("Auto-tuned v25 speed defaults: Compute=${(spinCompute.selectedItem as Choice).label}, FastVAE=${chkFastVae.isChecked}, Weights=${(spinWeights.selectedItem as Choice).label}")
    }

    private fun applySmartAutoOptimize(fromUser: Boolean) {
        if (detectedVulkanName.isNotEmpty()) {
            spinCompute.setSelection(1) // GPU (Vulkan)
        }
        chkFastVae.isChecked = true
        chkFlash.isChecked = true
        chkTiling.isChecked = true
        spinArea.setSelection(0) // Only masked
        val (ramGb, _) = LocalDreamNpuEngine.getDeviceRamGb(this)
        if (ramGb in 1.0..9.5) {
            spinWeights.setSelection(2) // Q8_0
        }
        if (activeEngine == "sdcpp" && turboTier == 0) {
            setTurboTier(2, fromUser = false) // Turbo Crisp 512px · 6st
        } else {
            savePrefs()
            updateUi()
        }
        refreshHardwareStatusUi()
        if (fromUser) {
            val needReload = loadedModelName != null && (loadedBackend == "cpu" && detectedVulkanName.isNotEmpty() || !loadedWithTae)
            val msg = if (needReload)
                "⚡ Auto-Optimized! Tap Load/Switch on Home to apply Vulkan GPU & Fast VAE."
            else
                "⚡ Auto-Optimized: ${(spinCompute.selectedItem as Choice).label} + Fast VAE ON!"
            toast(msg)
            txtSettingsStatus.text = msg
        }
    }

    private fun refreshHardwareStatusUi() {
        if (!::txtDeviceHardware.isInitialized) return
        val hwSummary = LocalDreamNpuEngine.getDeviceSummary(this)
        val vkText = if (detectedVulkanName.isNotEmpty()) "Vulkan GPU: $detectedVulkanName" else "Vulkan GPU: Not found (CPU)"
        val binText = if (LocalDreamNpuEngine.isBinaryBundled(this)) "QNN Binary ✓" else "QNN Binary pending CI"
        txtDeviceHardware.text = "$hwSummary\n$vkText · $binText"
        txtNpuDeviceInfo.text =
            "Single .zip engine (CLIP + UNet + VAE Encoder/Decoder bundled). Detected: ${LocalDreamNpuEngine.getSocModel()} (${LocalDreamNpuEngine.getChipsetSuffix() ?: "CPU/MNN"}). Select a model below:"

        val computeLabel = (spinCompute.selectedItem as? Choice)?.label ?: "CPU"
        val computeShort = when (spinCompute.selectedItemPosition) {
            1 -> "GPU (Vulkan)"
            2 -> "GPU+CPU VAE"
            3 -> "GPU Diff Only"
            else -> "CPU"
        }
        val fastVaeStr = if (chkFastVae.isChecked) "ON" else "OFF"
        val weightsShort = ((spinWeights.selectedItem as? Choice)?.label ?: "F16").substringBefore(" ")
        val turboStr = when (turboTier) {
            1 -> "⚡ Turbo Ultra (384px·5st)"
            2 -> "✨ Turbo Crisp (512px·6st)"
            else -> "Quality (Off)"
        }
        val engLabel = if (activeEngine == "npu") "⚡ Honor NPU .zip" else "🎨 SD.cpp Pro"
        txtHardwareStatus.text =
            "Engine: $engLabel · Compute: $computeLabel · Fast VAE: $fastVaeStr · Weights: $weightsShort"
        txtCard1ComputeSummary.text = "$computeShort · Fast VAE: $fastVaeStr · $weightsShort · $turboStr"

        txtEngineChip.text = if (activeEngine == "npu") {
            "NPU ${LocalDreamNpuEngine.getSocModel()}"
        } else {
            val gpuTag = if (spinCompute.selectedItemPosition == 0) "CPU" else "Vulkan"
            val vaeTag = if (chkFastVae.isChecked) "FastVAE" else "FullVAE"
            "$gpuTag · $vaeTag"
        }

        val isNpu = activeEngine == "npu"
        btnEngineSdcpp.setBackgroundResource(if (!isNpu) R.drawable.bg_mage_pill_active else R.drawable.bg_mage_pill_inactive)
        btnEngineSdcpp.setTextColor(if (!isNpu) 0xFFFFFFFF.toInt() else 0xFF33475B.toInt())
        btnEngineNpu.setBackgroundResource(if (isNpu) R.drawable.bg_mage_pill_active else R.drawable.bg_mage_pill_inactive)
        btnEngineNpu.setTextColor(if (isNpu) 0xFFFFFFFF.toInt() else 0xFF33475B.toInt())

        btnSetEngineSdcpp.setBackgroundResource(if (!isNpu) R.drawable.bg_mage_pill_active else R.drawable.bg_mage_pill_inactive)
        btnSetEngineSdcpp.setTextColor(if (!isNpu) 0xFFFFFFFF.toInt() else 0xFF33475B.toInt())
        btnSetEngineNpu.setBackgroundResource(if (isNpu) R.drawable.bg_mage_pill_active else R.drawable.bg_mage_pill_inactive)
        btnSetEngineNpu.setTextColor(if (isNpu) 0xFFFFFFFF.toInt() else 0xFF33475B.toInt())
    }

    private fun switchEngine(target: String, fromUser: Boolean) {
        if (target == activeEngine) {
            if (fromUser && target == "npu" && LocalDreamNpuEngine.firstInstalledSpec(this) == null) {
                featureCardsExpanded[1] = true; expandedFeatureCard = 1
                showSettingsScreen(true)
                toast("Download an Honor NPU .zip model from Card 2 first")
            }
            return
        }
        activeEngine = target
        if (target == "npu") {
            if (loadedModelName != null) {
                SdNative.freeModel()
                loadedModelName = null
                openPoseLoaded = false
                appendLog("Freed SD.cpp RAM before switching to Honor NPU .zip engine.")
            }
            if (fromUser) {
                val installed = LocalDreamNpuEngine.firstInstalledSpec(this)
                if (installed == null) {
                    toast("⚡ NPU Engine selected — tap Card 2 in Settings to get a .zip model (~959 MB)")
                    featureCardsExpanded[1] = true; expandedFeatureCard = 1
                    showSettingsScreen(true)
                } else {
                    toast("⚡ Switched to Honor NPU .zip (${installed.title})")
                }
            }
        } else {
            LocalDreamNpuEngine.unload()
            if (fromUser) toast("🎨 Switched to SD.cpp Pro Engine")
        }
        savePrefs()
        updateUi()
    }

    private fun shortModelLabel(fileName: String): String = when {
        fileName.contains("V6.0", ignoreCase = true) -> "RV 6.0 Inpaint"
        fileName.contains("V5.1", ignoreCase = true) -> "RV 5.1 Inpaint"
        fileName.contains("Deliberate", ignoreCase = true) -> "Deliberate v6 Inpaint"
        fileName.contains("Absolute", ignoreCase = true) -> "AbsoluteReality 1.8.1"
        else -> fileName.substringBeforeLast('.')
    }

    private fun refreshQuickModelBar() {
        if (activeEngine == "npu") {
            val spec = activeNpuSpec()
            val ready = LocalDreamNpuEngine.isInstalled(this, spec)
            val stepsTxt = editNpuSteps.text.toString().ifBlank { "10" }
            val tag = if (spec.isNpu) "NPU" else "MNN"
            txtModelQuick.text = if (ready) {
                "⚡ ${spec.title.substringBefore(" (")} · ${stepsTxt}st · $tag"
            } else {
                "⚡ No NPU .zip installed · Tap Get .zip"
            }
            txtModelQuick.setTextColor(if (ready) 0xFF0D9488.toInt() else 0xFF4B56E8.toInt())
            btnQuickLoad.isEnabled = !busy
            if (ready) {
                btnQuickLoad.text = "Warm"
                btnQuickLoad.setBackgroundResource(R.drawable.bg_mage_chip)
                btnQuickLoad.setTextColor(0xFF0D9488.toInt())
            } else {
                btnQuickLoad.text = "Get .zip"
                btnQuickLoad.setBackgroundResource(R.drawable.bg_mage_btn_primary)
                btnQuickLoad.setTextColor(0xFFFFFFFF.toInt())
            }
            return
        }
        val loaded = loadedModelName != null
        val stepsTxt = editSteps.text.toString().ifBlank { "20" }
        val devTxt = if (loadedBackend == "cpu") "CPU" else "GPU"
        val modeTag = when (turboTier) {
            1 -> "Ultra ${stepsTxt}st"
            2 -> "Crisp ${stepsTxt}st"
            else -> "${stepsTxt}st"
        }
        txtModelQuick.text = when {
            loaded -> "✓ ${shortModelLabel(loadedModelName!!)} · $modeTag · $devTxt"
            modelFile != null -> "⚠ ${shortModelLabel(modelFile!!.name)} (Tap Load)"
            else -> "No model · Tap Get / Settings"
        }
        txtModelQuick.setTextColor(
            when {
                loaded -> 0xFF0D9488.toInt()
                modelFile != null -> 0xFF4B56E8.toInt()
                else -> 0xFF33475B.toInt()
            }
        )
        btnQuickLoad.isEnabled = !busy
        when {
            loaded -> {
                btnQuickLoad.text = "Switch"
                btnQuickLoad.setBackgroundResource(R.drawable.bg_mage_chip)
                btnQuickLoad.setTextColor(0xFF4B56E8.toInt())
            }
            modelFile != null -> {
                btnQuickLoad.text = "Load"
                btnQuickLoad.setBackgroundResource(R.drawable.bg_mage_btn_primary)
                btnQuickLoad.setTextColor(0xFFFFFFFF.toInt())
            }
            else -> {
                btnQuickLoad.text = "Get"
                btnQuickLoad.setBackgroundResource(R.drawable.bg_mage_btn_primary)
                btnQuickLoad.setTextColor(0xFFFFFFFF.toInt())
            }
        }
    }

    private fun onQuickLoadClicked() {
        if (busy) return
        if (activeEngine == "npu") {
            val spec = activeNpuSpec()
            if (LocalDreamNpuEngine.isInstalled(this, spec)) warmupSelectedNpuServer()
            else {
                featureCardsExpanded[1] = true; expandedFeatureCard = 1
                showSettingsScreen(true)
            }
            return
        }
        when {
            modelFile == null -> showDownloadModelDialog()
            loadedModelName == null -> loadModel()
            else -> showQuickModelDialog()
        }
    }

    private fun showQuickModelDialog() {
        if (busy) return
        val localModels = ModelStore.library(this)
        if (localModels.isEmpty()) {
            showDownloadModelDialog()
            return
        }
        val names = localModels.map { f ->
            val tag = if (loadedModelName == f.name) " ✓ Loaded"
            else if (modelFile?.absolutePath == f.absolutePath) " (Selected)"
            else ""
            "${shortModelLabel(f.name)} (${ModelStore.gb(f.length())})$tag"
        }.toTypedArray()
        val selectedIdx = localModels.indexOfFirst { it.absolutePath == modelFile?.absolutePath }.coerceAtLeast(0)
        var chosenIdx = selectedIdx
        val stepsTxt = editSteps.text.toString().ifBlank { "20" }
        val cfgTxt = editCfg.text.toString().ifBlank { "7" }
        val sizeTxt = (spinSize.selectedItem as? Choice)?.label ?: "512"
        val computeTxt = (spinCompute.selectedItem as? Choice)?.label ?: "CPU"

        android.app.AlertDialog.Builder(this)
            .setTitle("Active Run Model ($stepsTxt steps · CFG $cfgTxt · ${sizeTxt}px · $computeTxt)")
            .setSingleChoiceItems(names, selectedIdx) { _, which -> chosenIdx = which }
            .setPositiveButton("Load Selected") { _, _ ->
                modelFile = localModels[chosenIdx]
                savePrefs()
                updateUi()
                loadModel()
            }
            .setNeutralButton("⚙ Settings") { _, _ -> showSettingsScreen(true) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showQuickLogDialog() {
        val text = if (logBuffer.isEmpty()) "No logs recorded yet in this session."
        else logBuffer.toString().lines().takeLast(120).joinToString("\n")
        val tv = TextView(this).apply {
            this.text = text
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(0xFF0E1B2B.toInt())
            setPadding(36, 24, 36, 24)
            setTextIsSelectable(true)
        }
        val sv = android.widget.ScrollView(this).apply {
            setBackgroundColor(0xFFEBF7FC.toInt())
            addView(tv)
        }
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle("Session & Error Log")
            .setView(sv)
            .setPositiveButton("Copy Log") { _, _ ->
                val cm = getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("Inpaint SD log", logBuffer.toString()))
                toast("Log copied")
            }
            .setNegativeButton("Close", null)
        if (!busy && modelFile != null && loadedBackend != "cpu") {
            builder.setNeutralButton("Switch to CPU & Load") { _, _ ->
                spinCompute.setSelection(0)
                savePrefs()
                loadModel()
            }
        }
        builder.show()
    }

    private fun refreshTurboUi() {
        btnTurbo.isEnabled = !busy
        chkTurbo.isEnabled = !busy
        syncingTurbo = true
        chkTurbo.isChecked = turboTier > 0
        syncingTurbo = false
        if (activeEngine == "npu") {
            val st = editNpuSteps.text.toString().ifBlank { "10" }
            btnTurbo.text = "⚡ NPU ${st}st"
            btnTurbo.setBackgroundResource(R.drawable.bg_mage_pill_active)
            btnTurbo.setTextColor(0xFFFFFFFF.toInt())
        } else {
            when (turboTier) {
                1 -> {
                    btnTurbo.text = "⚡ Ultra 5st"
                    btnTurbo.setBackgroundResource(R.drawable.bg_mage_pill_active)
                    btnTurbo.setTextColor(0xFFFFFFFF.toInt())
                }
                2 -> {
                    btnTurbo.text = "✨ Crisp 6st"
                    btnTurbo.setBackgroundResource(R.drawable.bg_mage_pill_active)
                    btnTurbo.setTextColor(0xFFFFFFFF.toInt())
                }
                else -> {
                    btnTurbo.text = "⚡ Turbo: OFF"
                    btnTurbo.setBackgroundResource(R.drawable.bg_mage_chip)
                    btnTurbo.setTextColor(0xFF4B56E8.toInt())
                }
            }
        }
        if (::btnCardTurboUltra.isInitialized) {
            val list = listOf(btnCardTurboOff to 0, btnCardTurboUltra to 1, btnCardTurboCrisp to 2)
            for ((b, t) in list) {
                val active = turboTier == t
                b.setBackgroundResource(if (active) R.drawable.bg_mage_pill_active else R.drawable.bg_mage_chip)
                b.setTextColor(if (active) 0xFFFFFFFF.toInt() else 0xFF0E1B2B.toInt())
            }
        }
    }

    private fun showTurboModeDialog() {
        if (activeEngine == "npu") {
            val items = arrayOf(
                "⚡ NPU Fast (10 steps · CFG 2.0 · Denoise 0.85)",
                "✨ NPU Quality (20 steps · CFG 5.0 · Denoise 0.85)"
            )
            android.app.AlertDialog.Builder(this)
                .setTitle("Honor NPU .zip Speed")
                .setItems(items) { _, which ->
                    if (which == 0) {
                        editNpuSteps.setText("10"); editNpuCfg.setText("2.0"); editNpuDenoise.setText("0.85")
                    } else {
                        editNpuSteps.setText("20"); editNpuCfg.setText("5.0"); editNpuDenoise.setText("0.85")
                    }
                    savePrefs(); updateUi()
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        val items = arrayOf(
            "⚡ Turbo Ultra (384px · 5 steps · CFG 1.0 · Fastest)",
            "✨ Turbo Crisp (512px · 6 steps · CFG 1.2 · Sharp)",
            "🎯 Quality Mode (Off — Restore normal settings)"
        )
        val curSel = when (turboTier) { 1 -> 0; 2 -> 1; else -> 2 }
        android.app.AlertDialog.Builder(this)
            .setTitle("Select Mask+Prompt Speed Mode")
            .setSingleChoiceItems(items, curSel) { dlg, which ->
                dlg.dismiss()
                val newTier = when (which) { 0 -> 1; 1 -> 2; else -> 0 }
                setTurboTier(newTier, fromUser = true)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setTurboTier(tier: Int, fromUser: Boolean) {
        val target = tier.coerceIn(0, 2)
        if (target > 0) {
            if (turboTier == 0) {
                prefs.edit()
                    .putString("preTurboSteps", editSteps.text.toString())
                    .putString("preTurboCfg", editCfg.text.toString())
                    .putInt("preTurboSampler", spinSampler.selectedItemPosition)
                    .putInt("preTurboScheduler", spinScheduler.selectedItemPosition)
                    .putInt("preTurboSize", spinSize.selectedItemPosition)
                    .putBoolean("preTurboFastVae", chkFastVae.isChecked)
                    .putBoolean("preTurboFlash", chkFlash.isChecked)
                    .putString("preTurboLoraPath", loraFile?.absolutePath ?: "")
                    .putString("preTurboLoraStrength", editLoraStrength.text.toString())
                    .apply()
            }
            turboTier = target
            turboEnabled = true
            val lcm = findLcmLoraFile()
            val px = if (target == 1) 384 else 512
            val sizeIdx = sizes.indexOfFirst { it.value == px }.coerceAtLeast(0)
            chkFlash.isChecked = true
            chkFastVae.isChecked = true
            spinArea.setSelection(0) // Only masked
            spinSize.setSelection(sizeIdx)
            if (detectedVulkanName.isNotEmpty() && spinCompute.selectedItemPosition == 0) {
                spinCompute.setSelection(1) // GPU Vulkan
            }

            if (lcm != null) {
                loraFile = lcm
                editLoraStrength.setText(if (target == 1) "1.0" else "0.95")
                spinSampler.setSelection(samplers.indexOfFirst { it.label == "LCM" }.coerceAtLeast(0))
                spinScheduler.setSelection(schedulers.indexOfFirst { it.label == "LCM" }.coerceAtLeast(0))
                if (target == 1) {
                    editSteps.setText("5")
                    editCfg.setText("1.0")
                } else {
                    editSteps.setText("6")
                    editCfg.setText("1.2")
                }
                savePrefs()
                updateUi()
                val label = if (target == 1) "⚡ Turbo Ultra: 384px · 5 steps · CFG 1.0 · Fast VAE"
                else "✨ Turbo Crisp: 512px · 6 steps · CFG 1.2 · Fast VAE"
                txtStatus.text = label
                appendLog(label)
                if (fromUser) toast(label)
            } else {
                spinSampler.setSelection(0) // Euler a
                spinScheduler.setSelection(2) // Karras
                editSteps.setText(if (target == 1) "7" else "9")
                editCfg.setText(if (target == 1) "5.0" else "5.5")
                savePrefs()
                updateUi()
                val label = if (target == 1) "⚡ Turbo Ultra: 384px · 7st (Download LCM LoRA for 5st)"
                else "✨ Turbo Crisp: 512px · 9st (Download LCM LoRA for 6st)"
                txtStatus.text = label
                appendLog(label)
                if (fromUser && !isFinishing && !isDestroyed) {
                    android.app.AlertDialog.Builder(this)
                        .setTitle(if (target == 1) "⚡ Turbo Ultra (384px)" else "✨ Turbo Crisp (512px)")
                        .setMessage("Turbo applied! For maximum 5-6 step speed, download LCM LoRA (128 MB) once.")
                        .setPositiveButton("Download LCM LoRA (128 MB)") { _, _ ->
                            confirmDownloadSpec(ModelDownloader.lcmLora)
                        }
                        .setNegativeButton("Continue Now", null)
                        .show()
                }
            }
        } else {
            turboTier = 0
            turboEnabled = false
            editSteps.setText(prefs.getString("preTurboSteps", "20"))
            editCfg.setText(prefs.getString("preTurboCfg", "7"))
            spinSampler.setSelection(prefs.getInt("preTurboSampler", 0).coerceIn(0, samplers.size - 1))
            spinScheduler.setSelection(prefs.getInt("preTurboScheduler", 2).coerceIn(0, schedulers.size - 1))
            spinSize.setSelection(prefs.getInt("preTurboSize", 1).coerceIn(0, sizes.size - 1))
            chkFastVae.isChecked = prefs.getBoolean("preTurboFastVae", true)
            chkFlash.isChecked = prefs.getBoolean("preTurboFlash", true)
            val oldLora = prefs.getString("preTurboLoraPath", "") ?: ""
            loraFile = if (oldLora.isNotEmpty() && !oldLora.contains("lcm", ignoreCase = true) && File(oldLora).exists()) File(oldLora) else null
            editLoraStrength.setText(prefs.getString("preTurboLoraStrength", "0.95"))
            savePrefs()
            updateUi()
            txtStatus.text = "Quality mode restored (Steps ${editSteps.text} · Size ${(spinSize.selectedItem as Choice).label})"
            appendLog("Turbo OFF: restored Quality settings.")
            if (fromUser) toast("Quality mode restored")
        }
    }

    // ---------------------------------------------------------------- Honor X9c NPU .zip Engine Handlers

    private fun onNpuModelClicked(specId: String) {
        if (busy) return
        val spec = LocalDreamNpuEngine.findSpec(specId) ?: return
        if (LocalDreamNpuEngine.isInstalled(this, spec)) {
            selectedNpuModelId = spec.id
            editNpuSteps.setText(spec.defaultSteps.toString())
            editNpuCfg.setText(spec.defaultCfg.toString())
            activeEngine = "npu"
            savePrefs()
            updateUi()
            toast("⚡ Selected & Activated: ${spec.title}")
            return
        }
        val useMirror = chkUseMirror.isChecked
        val part = LocalDreamNpuEngine.partBytes(this, spec)
        val resumeNote = if (part > 1024 * 1024) "\n• Resuming from ${ModelStore.gb(part)}" else ""
        android.app.AlertDialog.Builder(this)
            .setTitle("Download Honor NPU .zip Package")
            .setMessage(
                "Download & auto-extract ${spec.title}?\n\n" +
                "• ${spec.subtitle}\n" +
                "• Includes CLIP + UNet + VAE Encoder/Decoder in one .zip\n" +
                "• Detected SoC: ${LocalDreamNpuEngine.getSocModel()}" +
                resumeNote
            )
            .setPositiveButton("⬇ Download & Extract") { _, _ ->
                startNpuZipDownload(spec, useMirror)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startNpuZipDownload(spec: LocalDreamNpuEngine.NpuModelSpec, useMirror: Boolean) {
        if (busy) return
        val token = ++downloadToken
        downloadingNpu = true
        downloadingModel = true
        btnCancel.text = "Cancel"
        setBusy(true, "Downloading ${spec.title}…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        appendLog("Downloading NPU .zip: ${spec.zipName}")

        thread(name = "npu-zip-dl") {
            try {
                LocalDreamNpuEngine.downloadAndExtract(this, spec, useMirror) { stage, done, total ->
                    ui.post { updateDownloadProgressUi(token, stage, done, total) }
                }
                ui.post {
                    downloadToken++
                    downloadingNpu = false
                    downloadingModel = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    selectedNpuModelId = spec.id
                    editNpuSteps.setText(spec.defaultSteps.toString())
                    editNpuCfg.setText(spec.defaultCfg.toString())
                    activeEngine = "npu"
                    if (loadedModelName != null) {
                        SdNative.freeModel()
                        loadedModelName = null
                    }
                    savePrefs()
                    setBusy(false, "⚡ Ready: ${spec.title} (NPU Engine Active)")
                    appendLog("NPU .zip ready & active: ${spec.title}")
                    toast("⚡ ${spec.title} ready! NPU Engine Activated.")
                }
            } catch (t: Throwable) {
                ui.post {
                    downloadToken++
                    downloadingNpu = false
                    downloadingModel = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val msg = t.message ?: "NPU .zip download failed"
                    setBusy(false, msg)
                    appendLog("NPU .zip stopped: $msg")
                    if (t is InterruptedException) toast(msg)
                    else {
                        val hint = if (LocalDreamNpuEngine.zipFile(this, spec).exists()) {
                            "Downloaded .zip is already saved on device, so Retry will extract directly without re-downloading."
                        } else null
                        showDownloadErrorDialog("NPU .zip Failed", msg, hint) {
                            startNpuZipDownload(spec, useMirror)
                        }
                    }
                }
            }
        }
    }

    private fun warmupSelectedNpuServer() {
        if (busy) return
        val spec = activeNpuSpec()
        if (!LocalDreamNpuEngine.isInstalled(this, spec)) {
            toast("Download an NPU .zip model in Card 2 first")
            return
        }
        if (!LocalDreamNpuEngine.isBinaryBundled(this)) {
            toast("NPU binary (libstable_diffusion_core.so) not bundled in this APK build")
            return
        }
        if (loadedModelName != null) {
            SdNative.freeModel()
            loadedModelName = null
        }
        setBusy(true, "⚡ Loading ${spec.title} on NPU…")
        thread(name = "npu-warmup") {
            try {
                LocalDreamNpuEngine.ensureServer(this, spec) { st ->
                    ui.post { txtStatus.text = st; txtSettingsStatus.text = st }
                }
                ui.post {
                    setBusy(false, "⚡ NPU Server Warm & Ready (${spec.title})")
                    appendLog("NPU server warmed up: ${spec.title}")
                    toast("⚡ Honor NPU Server Ready!")
                }
            } catch (t: Throwable) {
                ui.post {
                    setBusy(false, "NPU startup failed: ${t.message}")
                    appendLog("NPU startup error: ${t.message}")
                    toast("NPU startup error: ${t.message}")
                }
            }
        }
    }

    private fun confirmDeleteNpuModel() {
        val spec = activeNpuSpec()
        if (!LocalDreamNpuEngine.isInstalled(this, spec)) return
        android.app.AlertDialog.Builder(this)
            .setTitle("Delete NPU .zip Model?")
            .setMessage("Delete ${spec.title} from app storage to free space?")
            .setPositiveButton("Delete") { _, _ ->
                LocalDreamNpuEngine.deleteModel(this, spec)
                toast("Deleted ${spec.title}")
                updateUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showNpuQuickPickerDialog() {
        if (busy) return
        val specs = LocalDreamNpuEngine.catalog()
        val installed = specs.filter { LocalDreamNpuEngine.isInstalled(this, it) }
        if (installed.isEmpty()) {
            featureCardsExpanded[1] = true; expandedFeatureCard = 1
            showSettingsScreen(true)
            toast("Select a .zip model in Card 2 to download")
            return
        }
        val names = installed.map {
            (if (it.id == selectedNpuModelId) "✓ " else "") + "${it.title} (${it.defaultSteps}st)"
        }.toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle("Select Active Honor NPU .zip")
            .setItems(names) { _, which ->
                val chosen = installed[which]
                selectedNpuModelId = chosen.id
                editNpuSteps.setText(chosen.defaultSteps.toString())
                editNpuCfg.setText(chosen.defaultCfg.toString())
                savePrefs()
                updateUi()
                toast("Selected ${chosen.title}")
            }
            .setNeutralButton("⚙ Card 2 Settings") { _, _ ->
                featureCardsExpanded[1] = true; expandedFeatureCard = 1
                showSettingsScreen(true)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun generateViaNpuInpaint() {
        if (!LocalDreamNpuEngine.isBinaryBundled(this)) {
            toast("QNN NPU binary not bundled in this build; switch to SD.cpp Pro")
            return
        }
        val spec = LocalDreamNpuEngine.firstInstalledSpec(this)?.let {
            if (LocalDreamNpuEngine.isInstalled(this, activeNpuSpec())) activeNpuSpec() else it
        } ?: run {
            featureCardsExpanded[1] = true; expandedFeatureCard = 1
            showSettingsScreen(true)
            toast("Download an NPU .zip model from Card 2 first (~959 MB)")
            return
        }
        val image = canvas.image ?: run {
            txtStatus.text = "Upload a Source Image first"
            toast("Tap Source Image to add a photo first")
            return
        }
        if (!canvas.hasMask()) {
            txtStatus.text = "Paint mask over area to change first"
            toast("Paint a mask on the image first, or switch to Direct Edit")
            return
        }
        val mask = canvas.mask ?: return
        canvas.showResult = false

        val maskCopy = mask.copy(Bitmap.Config.ALPHA_8, false)
        val expandedDress = DressStylePhysics.expandDressStylePhysics(
            applyBodySizeLogic(editPrompt.text.toString(), true),
            editNegative.text.toString()
        )
        val steps = (editNpuSteps.text.toString().toIntOrNull() ?: spec.defaultSteps).coerceIn(1, 50)
        val cfg = (editNpuCfg.text.toString().toFloatOrNull() ?: spec.defaultCfg).coerceIn(1.0f, 15.0f)
        val denoise = (editNpuDenoise.text.toString().toFloatOrNull() ?: 0.85f).coerceIn(0.05f, 0.98f)
        var seed = editSeed.text.toString().toLongOrNull() ?: -1L
        if (seed < 0) seed = Random.nextLong(0, Int.MAX_VALUE.toLong())
        val onlyMasked = chkNpuOnlyMasked.isChecked
        val blend = chkBlend.isChecked
        val colorMatch = findViewById<CheckBox>(R.id.chkColorMatch).isChecked
        val feather = 0.004f + 0.196f * (findViewById<SeekBar>(R.id.seekFeather).progress / 100f)

        lastSeed = seed
        batchSize = 1
        stopRequested = false
        btnCancel.text = "Cancel"
        savePrefs()
        autoSaved = false
        setBusy(true, "⚡ Starting ${spec.title}…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val started = System.currentTimeMillis()
        appendLog("NPU Inpaint: ${spec.zipName}, ${steps}st, CFG $cfg, denoise $denoise, onlyMasked=$onlyMasked, seed=$seed")

        thread(name = "npu-inpaint") {
            try {
                var out = LocalDreamNpuEngine.inpaint(
                    ctx = this,
                    spec = spec,
                    image = image,
                    mask = maskCopy,
                    prompt = expandedDress.prompt,
                    negativePrompt = expandedDress.negative,
                    steps = steps,
                    cfg = cfg,
                    strength = denoise,
                    seed = seed,
                    onlyMasked = onlyMasked,
                    blend = blend,
                    colorMatch = colorMatch,
                    feather = feather,
                ) { st -> ui.post { txtStatus.text = st; txtSettingsStatus.text = st } }

                if (chkAutoDetailer.isChecked && loadedModelName != null) {
                    val threads = editThreads.text.toString().toIntOrNull()?.coerceIn(1, 8) ?: 4
                    val (fixed, nFixed) = AutoDetailer.refineFacesAndHands(
                        this, out, expandedDress.prompt, expandedDress.negative, steps, cfg, seed,
                        (spinSampler.selectedItem as Choice).value, (spinScheduler.selectedItem as Choice).value,
                        -1, loraFile?.absolutePath, loraStrength(), threads, fixFaces = true, fixHands = true
                    ) { st -> ui.post { txtStatus.text = st } }
                    if (nFixed > 0 && fixed !== out) { out.recycle(); out = fixed }
                    else if (fixed !== out) fixed.recycle()
                }

                val secs = (System.currentTimeMillis() - started) / 1000.0
                ui.post {
                    clearResults()
                    results += out
                    resultSeeds += seed
                    recordRecentInpaint(out, seed, "NPU Inpaint", expandedDress.prompt)
                    autoSaveIfHidden(listOf(out))
                    showResultAt(0)
                    scrollToOutputPreview()
                    setBusy(false, "⚡ NPU Done in ${"%.1f".format(secs)}s")
                    appendLog("NPU Inpaint finished in ${"%.1f".format(secs)}s")
                }
            } catch (t: Throwable) {
                ui.post {
                    setBusy(false, "NPU failed: ${t.message}")
                    appendLog("NPU Inpaint error: ${t.message}")
                    toast("NPU failed: ${t.message}")
                }
            } finally {
                maskCopy.recycle()
                ui.post { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
        }
    }

    private fun createViaNpu() {
        if (!LocalDreamNpuEngine.isBinaryBundled(this)) {
            toast("QNN NPU binary not bundled in this build; switch to SD.cpp Pro")
            return
        }
        val spec = LocalDreamNpuEngine.firstInstalledSpec(this)?.let {
            if (LocalDreamNpuEngine.isInstalled(this, activeNpuSpec())) activeNpuSpec() else it
        } ?: run {
            featureCardsExpanded[1] = true; expandedFeatureCard = 1
            showSettingsScreen(true)
            toast("Download an NPU .zip model from Card 2 first (~959 MB)")
            return
        }
        val textMode = mode == 2
        val source = if (textMode) null else (stylizeSource ?: canvas.image ?: run {
            toast("Tap Source Image to add a photo first"); return
        })
        val style = spinStyle.selectedItem as Style
        val rawUserPrompt = editPrompt.text.toString().trim()
        if (rawUserPrompt.isEmpty() && (textMode || style.tags.isEmpty())) {
            toast(if (textMode) "Describe the image first" else "Pick a style or describe the result"); return
        }
        val userPrompt = applyBodySizeLogic(rawUserPrompt, !textMode && source != null)
        val combinedRawPrompt = listOf(style.tags, userPrompt).filter { it.isNotEmpty() }.joinToString(", ")
        val combinedRawNegative = listOf(editNegative.text.toString().trim(), style.negative)
            .filter { it.isNotEmpty() }.joinToString(", ")
        val expanded = DressStylePhysics.expandDressStylePhysics(combinedRawPrompt, combinedRawNegative)
        val steps = (editNpuSteps.text.toString().toIntOrNull() ?: spec.defaultSteps).coerceIn(1, 50)
        val cfg = (editNpuCfg.text.toString().toFloatOrNull() ?: spec.defaultCfg).coerceIn(1.0f, 15.0f)
        val denoise = (editNpuDenoise.text.toString().toFloatOrNull() ?: 0.7f).coerceIn(0.05f, 0.98f)
        var seed = editSeed.text.toString().toLongOrNull() ?: -1L
        if (seed < 0) seed = Random.nextLong(0, Int.MAX_VALUE.toLong())

        lastSeed = seed
        batchSize = 1
        stopRequested = false
        btnCancel.text = "Cancel"
        savePrefs()
        autoSaved = false
        setBusy(true, "⚡ Starting NPU ${if (textMode) "Text2Img" else "Direct Edit"}…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val started = System.currentTimeMillis()

        thread(name = "npu-create") {
            try {
                val bmp = LocalDreamNpuEngine.generateImage(
                    ctx = this,
                    spec = spec,
                    source = source,
                    prompt = expanded.prompt,
                    negativePrompt = expanded.negative,
                    steps = steps,
                    cfg = cfg,
                    strength = denoise,
                    seed = seed,
                ) { st -> ui.post { txtStatus.text = st; txtSettingsStatus.text = st } }
                val secs = (System.currentTimeMillis() - started) / 1000.0
                ui.post {
                    clearCreateResults()
                    createResults += bmp
                    createSeeds += seed
                    val mLabel = if (mode == 2) "NPU Text2Img" else "NPU Img2Img"
                    recordRecentInpaint(bmp, seed, mLabel, expanded.prompt)
                    autoSaveIfHidden(listOf(bmp))
                    showResultAt(0)
                    scrollToOutputPreview()
                    setBusy(false, "⚡ NPU Done in ${"%.1f".format(secs)}s")
                }
            } catch (t: Throwable) {
                ui.post {
                    setBusy(false, "NPU failed: ${t.message}")
                    appendLog("NPU create error: ${t.message}")
                    toast("NPU failed: ${t.message}")
                }
            } finally {
                ui.post { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
        }
    }

    private fun showDownloadModelDialog() {
        if (busy) return
        val specs = ModelDownloader.checkpoints
        val labels = specs.map { "${it.title}\n${it.subtitle}" }.toTypedArray()
        var chosen = 0
        android.app.AlertDialog.Builder(this)
            .setTitle("Download SD 1.5 Inpaint Model (Offline · No Filter)")
            .setSingleChoiceItems(labels, 0) { _, which -> chosen = which }
            .setPositiveButton("Next") { _, _ -> confirmDownloadSpec(specs[chosen]) }
            .setNeutralButton("Open Settings") { _, _ -> showSettingsScreen(true) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDownloadSpec(spec: ModelDownloader.Spec) {
        if (busy) return
        val useMirror = chkUseMirror.isChecked
        val dir = if (spec.id == "turnip_v840") File(filesDir, "tmp_dl") else ModelStore.dir(this, spec.folder)
        val part = File(dir, "${spec.fileName}.part")
        val resumeNote = if (part.exists() && part.length() > 1024 * 1024) {
            "\n• Resuming from ${ModelStore.gb(part.length())}"
        } else ""
        val sizeStr = if (spec.approxBytes >= 1_000_000_000L) ModelStore.gb(spec.approxBytes) else "${spec.approxBytes / (1024 * 1024)} MB"
        android.app.AlertDialog.Builder(this)
            .setTitle("Download Permission")
            .setMessage(
                "Allow downloading ${spec.title} (~$sizeStr) over your Internet connection?\n\n" +
                "• ${spec.subtitle}\n" +
                "• Runs 100% offline once downloaded" +
                resumeNote
            )
            .setPositiveButton("OK · Auto Download") { _, _ ->
                startSpecDownload(spec, useMirror)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDownloadDescribe() {
        if (busy) return
        val useMirror = chkUseMirror.isChecked
        android.app.AlertDialog.Builder(this)
            .setTitle("Download Permission")
            .setMessage(
                "Allow downloading Florence-2 Describe Model (4 ONNX files, ~262 MB total) over Internet?\n\n" +
                "• Automatically describes photos into your Prompt box offline"
            )
            .setPositiveButton("OK · Auto Download") { _, _ ->
                startDescribeBundleDownload(useMirror)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateDownloadProgressUi(token: Long, label: String, done: Long, total: Long) {
        if (token != downloadToken || !downloadingModel) return
        if (total == 100L && label.startsWith("Extracting")) {
            val pct100 = done.toInt().coerceIn(0, 100)
            progress.isIndeterminate = false
            progressSettings.isIndeterminate = false
            progress.max = 100; progress.progress = pct100
            progressSettings.max = 100; progressSettings.progress = pct100
            txtStatus.text = label
            txtSettingsStatus.text = label
            WorkService.update(this, label, pct100, 100)
            return
        }
        val pct = if (total > 0) ((done * 1000L) / total).toInt().coerceIn(0, 1000) else 0
        progress.isIndeterminate = total <= 0
        progressSettings.isIndeterminate = total <= 0
        if (total > 0) {
            progress.max = 1000; progress.progress = pct
            progressSettings.max = 1000; progressSettings.progress = pct
        }
        val sizeText = if (total >= 500L * 1024 * 1024)
            "${ModelStore.gb(done)} / ${ModelStore.gb(total)}"
        else
            "${done / (1024 * 1024)} MB / ${maxOf(1L, total / (1024 * 1024))} MB"
        val msg = if (done <= 0L) "Connecting: $label…" else "$label: $sizeText"
        txtStatus.text = msg
        txtSettingsStatus.text = msg
        WorkService.update(this, msg, pct, 1000)
    }

    private fun showDownloadErrorDialog(title: String, msg: String, retryHint: String? = null, onRetry: () -> Unit) {
        if (isFinishing || isDestroyed) return
        val hintText = retryHint ?: "Partial progress is saved (.part), so Retry will resume from where it stopped."
        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage("$msg\n\n$hintText")
            .setPositiveButton("Retry") { _, _ -> onRetry() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun startSpecDownload(spec: ModelDownloader.Spec, useMirror: Boolean) {
        if (busy) return
        val token = ++downloadToken
        downloadingModel = true
        btnCancel.text = "Cancel"
        setBusy(true, "Starting download: ${spec.title}…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        appendLog("Downloading ${spec.fileName}…")

        thread(name = "sd-download") {
            try {
                val targetDir = if (spec.id.startsWith("turnip_")) File(filesDir, "tmp_dl") else null
                val clearOther = spec.id == "lcm_lora" || spec.id == "motion_v3"
                val file = ModelDownloader.downloadSpec(this, spec, useMirror, targetDir, clearOther) { done, total ->
                    ui.post { updateDownloadProgressUi(token, spec.title, done, total) }
                }
                if (spec.id.startsWith("turnip_")) {
                    val info = GpuDriver.install(this, Uri.fromFile(file))
                    file.delete()
                    ui.post {
                        downloadToken++
                        downloadingModel = false
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        prefs.edit().putBoolean("driverEnabled", true).apply()
                        setBusy(false, "Installed driver: ${info.name}")
                        appendLog("Turnip driver installed: ${info.name}. Restart app and pick GPU (Vulkan).")
                        toast("Driver installed! Restart app to activate.")
                    }
                    return@thread
                }
                ui.post {
                    downloadToken++
                    downloadingModel = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    when (spec.folder) {
                        "models" -> {
                            modelFile = file
                            savePrefs()
                            setBusy(false, "Downloaded ${file.name} · Ready (Tap Load or Inpaint)")
                            appendLog("Download complete: ${file.name} (${ModelStore.gb(file.length())}). Tap Load or Inpaint to run.")
                            toast("Downloaded! Tap Load or Inpaint (or keep downloading).")
                        }
                        "loras" -> {
                            loraFile = file
                            turboTier = 2 // Turbo Crisp 512px · 6st
                            turboEnabled = true
                            val lcmIdx = samplers.indexOfFirst { it.label == "LCM" }
                            val lcmSched = schedulers.indexOfFirst { it.label == "LCM" }.coerceAtLeast(0)
                            if (lcmIdx >= 0) spinSampler.setSelection(lcmIdx)
                            spinScheduler.setSelection(lcmSched)
                            editSteps.setText("6")
                            editCfg.setText("1.2")
                            editLoraStrength.setText("0.95")
                            chkFastVae.isChecked = true
                            spinSize.setSelection(sizes.indexOfFirst { it.value == 512 }.coerceAtLeast(0))
                            savePrefs()
                            setBusy(false, "LCM LoRA ready · Turbo Crisp ON (6 steps · CFG 1.2)")
                            appendLog("LCM LoRA installed: ${file.name}. Turbo Crisp ON: LCM, 6 steps, CFG 1.2, 512px, Fast VAE.")
                            toast("LCM LoRA ready! 6-Step Turbo Crisp active.")
                        }
                        "motion" -> {
                            savePrefs()
                            setBusy(false, "Motion module ready: ${file.name}")
                            appendLog("Motion module installed: ${file.name}. Tap Load while on Video tab.")
                            toast("Motion module ready!")
                        }
                        else -> {
                            setBusy(false, "${spec.title} ready!")
                            appendLog("Downloaded ${spec.title}: ${file.name}")
                            toast("${spec.title} ready!")
                        }
                    }
                }
            } catch (t: Throwable) {
                ui.post {
                    downloadToken++
                    downloadingModel = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val msg = t.message ?: "Download failed"
                    setBusy(false, msg)
                    appendLog("Download stopped (${spec.fileName}): $msg")
                    if (t is InterruptedException) {
                        toast(msg)
                    } else {
                        showDownloadErrorDialog("Download Failed: ${spec.title}", msg) {
                            startSpecDownload(spec, useMirror)
                        }
                    }
                }
            }
        }
    }

    private fun startDescribeBundleDownload(useMirror: Boolean) {
        if (busy) return
        val token = ++downloadToken
        downloadingModel = true
        btnCancel.text = "Cancel"
        setBusy(true, "Starting Florence-2 download (4 files)…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        appendLog("Downloading Florence-2 Describe bundle (4 ONNX files)…")

        thread(name = "sd-download-describe") {
            try {
                ModelDownloader.downloadDescribeBundle(this, useMirror) { idx, count, title, done, total ->
                    ui.post { updateDownloadProgressUi(token, "($idx/$count) $title", done, total) }
                }
                ui.post {
                    downloadToken++
                    downloadingModel = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    setBusy(false, "Florence-2 Describe model ready")
                    appendLog("Describe model bundle downloaded and ready.")
                    toast("Describe model ready!")
                }
            } catch (t: Throwable) {
                ui.post {
                    downloadToken++
                    downloadingModel = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val msg = t.message ?: "Download failed"
                    setBusy(false, msg)
                    appendLog("Describe download stopped: $msg")
                    if (t is InterruptedException) {
                        toast(msg)
                    } else {
                        showDownloadErrorDialog("Describe Download Failed", msg) {
                            startDescribeBundleDownload(useMirror)
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- Smart AI Features (SAM, BiRefNet, ADetailer, Upscale, OpenPose)

    private fun toggleAutoTapMask() {
        if (!SmartMaskEngine.isSamInstalled(this)) {
            confirmDownloadSam()
            return
        }
        canvas.poseMode = false
        canvas.tapSegmentMode = !canvas.tapSegmentMode
        if (canvas.tapSegmentMode) {
            toast("🎯 Auto Tap ON: உடை/உடல் மேல் தட்டினால் தானாக Mask ஆகும் (Eraser mode = நீக்க)")
        }
        updateUi()
    }

    private fun runTapSegment(imgX: Float, imgY: Float, erase: Boolean) {
        val img = canvas.image ?: return
        if (busy) return
        val threads = editThreads.text.toString().toIntOrNull()?.coerceIn(1, 6) ?: 4
        setBusy(true, "🎯 Auto-Mask selecting region…")
        thread(name = "sam-tap") {
            try {
                val segMask = SmartMaskEngine.segmentAtPoints(
                    this, img, listOf(imgX to imgY), listOf(1L), threads
                ) { st -> ui.post { txtStatus.text = st } }
                ui.post {
                    canvas.applyMaskBitmap(segMask, combineAdd = !erase, combineSub = erase)
                    segMask.recycle()
                    setBusy(false, if (erase) "Region removed from mask" else "Region masked · Paint or Inpaint")
                }
            } catch (t: Throwable) {
                ui.post {
                    setBusy(false, "Auto-Mask error: ${t.message}")
                    appendLog("Auto-Mask error: ${t.message}")
                    toast("Auto-Mask failed: ${t.message}")
                }
            }
        }
    }

    private fun openHairStyleStudio() {
        val target = currentResult() ?: canvas.image ?: run {
            toast("Upload a portrait Source Image first")
            return
        }
        val engineLabel = if (activeEngine == "npu") "LocalDream NPU" else "SD.cpp Pro"
        val threads = editThreads.text.toString().toIntOrNull()?.coerceIn(1, 6) ?: 4
        val pKey = HairStyleStudioEngine.photoKey(target)

        HairStyleStudioUi.show(
            ctx = this,
            sourceImage = target,
            engineLabel = engineLabel,
            onDownloadParser = { ctrl ->
                ctrl.setBusyUi(true, "⬇ Downloading Hair & Face Parser (85 MB)…")
                val useMirror = chkUseMirror.isChecked
                thread(name = "dl-hair-parser") {
                    try {
                        ModelDownloader.downloadSpec(this, ModelDownloader.faceParser, useMirror) { d, t ->
                            val mbD = d / (1024 * 1024)
                            val mbT = (t.coerceAtLeast(1L)) / (1024 * 1024)
                            ui.post { ctrl.txtStatus.text = "⬇ Downloading Hair Parser: $mbD MB / $mbT MB…" }
                        }
                        ui.post {
                            ctrl.setBusyUi(false, "✓ Hair & Face Parser ready! Tap Apply Hairstyle.")
                            ctrl.refreshPresets()
                            refreshDownloadButtonBadges()
                        }
                    } catch (t: Throwable) {
                        ui.post {
                            ctrl.setBusyUi(false, "Download failed: ${t.message}")
                            toast("Hair Parser download failed: ${t.message}")
                        }
                    }
                }
            },
            onSendMask = { ctrl, preset ->
                if (!HairStyleStudioEngine.isInstalled(this)) {
                    ctrl.txtStatus.text = "Download the 85 MB Hair & Face Parser first."
                    return@show
                }
                ctrl.setBusyUi(true, "💇 Building ${preset.label} Hair Mask…")
                thread(name = "hair-mask") {
                    try {
                        val masks = HairStyleStudioEngine.parseHairAndFace(this, target, preset, threads) { st ->
                            ui.post { ctrl.txtStatus.text = st }
                        }
                        ui.post {
                            canvas.applyMaskBitmap(masks.editMask, combineAdd = false, combineSub = false)
                            masks.recycle()
                            canvas.showResult = false
                            editPrompt.setText(preset.prompt)
                            updateUi()
                            ctrl.setBusyUi(false, "✓ Hair mask applied to canvas!")
                            ctrl.dialog.dismiss()
                            toast("💇 Hair Mask applied! Tap Inpaint or adjust brush anytime.")
                        }
                    } catch (t: Throwable) {
                        ui.post {
                            ctrl.setBusyUi(false, "Hair mask error: ${t.message}")
                            toast("Hair mask error: ${t.message}")
                        }
                    }
                }
            },
            onApplyPreset = { ctrl, preset, strength, faceLock ->
                if (!HairStyleStudioEngine.isInstalled(this)) {
                    ctrl.txtStatus.text = "Download the 85 MB Hair & Face Parser first."
                    return@show
                }
                val npuReady = activeEngine == "npu" && LocalDreamNpuEngine.isBinaryBundled(this) &&
                    LocalDreamNpuEngine.firstInstalledSpec(this) != null
                if (activeEngine != "npu" && loadedModelName == null) {
                    ctrl.txtStatus.text = "Load an SD.cpp Inpaint model in Settings first (or switch to NPU)."
                    toast("Load an Inpaint model first")
                    return@show
                }
                if (activeEngine == "npu" && !npuReady) {
                    ctrl.txtStatus.text = "Download an NPU model in Settings Card 2 first."
                    toast("Download an NPU model first")
                    return@show
                }
                val seed = Random.nextLong(0, Int.MAX_VALUE.toLong())
                val started = System.currentTimeMillis()
                ctrl.setBusyUi(true, "💇 Parsing hair & face for ${preset.label}…")
                thread(name = "hair-tryon") {
                    var masks: HairStyleStudioEngine.HairMasks? = null
                    try {
                        masks = HairStyleStudioEngine.parseHairAndFace(this, target, preset, threads) { st ->
                            ui.post { ctrl.txtStatus.text = st }
                        }
                        if (masks.hairCoveragePercent < 0.2f) {
                            ui.post {
                                ctrl.txtStatus.text = "Little hair detected — expanding top region automatically…"
                            }
                        }
                        ui.post { ctrl.txtStatus.text = "✨ Generating ${preset.label} on $engineLabel…" }
                        val generated: Bitmap = if (activeEngine == "npu") {
                            val spec = LocalDreamNpuEngine.firstInstalledSpec(this)?.let {
                                if (LocalDreamNpuEngine.isInstalled(this, activeNpuSpec())) activeNpuSpec() else it
                            } ?: throw IllegalStateException("No NPU model installed")
                            val steps = (editNpuSteps.text.toString().toIntOrNull() ?: spec.defaultSteps).coerceIn(4, 40)
                            val cfg = (editNpuCfg.text.toString().toFloatOrNull() ?: spec.defaultCfg).coerceIn(1.0f, 12.0f)
                            LocalDreamNpuEngine.inpaint(
                                ctx = this,
                                spec = spec,
                                image = target,
                                mask = masks.editMask,
                                prompt = preset.prompt,
                                negativePrompt = HairStyleStudioEngine.NEGATIVE_PROMPT,
                                steps = steps,
                                cfg = cfg,
                                strength = strength,
                                seed = seed,
                                onlyMasked = true,
                                blend = true,
                                colorMatch = true,
                                feather = 0.045f,
                            ) { st -> ui.post { ctrl.txtStatus.text = st } }
                        } else {
                            val p = readInpaintParams()
                            val job = ImageOps.prepare(target, masks.editMask, true, p.size, 48, 0.045f)
                                ?: throw IllegalStateException("Hair mask is empty on this image")
                            val outRgb = SdNative.inpaint(
                                job.rgb, job.mask, job.width, job.height,
                                preset.prompt, HairStyleStudioEngine.NEGATIVE_PROMPT,
                                p.steps, p.cfg, strength, seed, p.sampler, p.scheduler,
                                p.clipSkip, p.tiling, 1, loraFile?.absolutePath, loraStrength()
                            )
                            val gen = ImageOps.fromRgb(outRgb, job.width, job.height)
                            val comp = ImageOps.composite(target, masks.editMask, job, gen, blend = true, colorMatch = true)
                            gen.recycle()
                            comp
                        }

                        val finalBmp = if (faceLock) {
                            val locked = HairStyleStudioEngine.compositeFaceLock(target, generated, masks.faceProtectMask)
                            if (locked !== generated) generated.recycle()
                            locked
                        } else {
                            generated
                        }

                        HairStyleStudioEngine.putCachedResult(pKey, preset.id, finalBmp)
                        lastSeed = seed
                        val secs = (System.currentTimeMillis() - started) / 1000.0
                        ui.post {
                            ctrl.refreshPresets()
                            ctrl.setBusyUi(false, "✓ ${preset.label} ready in ${"%.1f".format(secs)}s · Drag slider to compare")
                            appendLog("Hair Try-On (${preset.label}) done in ${"%.1f".format(secs)}s, faceLock=$faceLock, strength=$strength")
                        }
                        if (!finalBmp.isRecycled) finalBmp.recycle()
                    } catch (t: Throwable) {
                        ui.post {
                            ctrl.setBusyUi(false, "Hair Try-On error: ${t.message}")
                            appendLog("Hair Try-On error: ${t.message}")
                            toast("Hair Try-On failed: ${t.message}")
                        }
                    } finally {
                        masks?.recycle()
                    }
                }
            },
            onUseResult = { bmp, preset ->
                val copy = bmp.copy(Bitmap.Config.ARGB_8888, false)
                results += copy
                resultSeeds += lastSeed
                recordRecentInpaint(copy, lastSeed, "Hair: ${preset.shortLabel}", preset.prompt)
                showResultAt(results.lastIndex)
                scrollToOutputPreview()
                toast("✓ ${preset.label} applied to Preview!")
            },
            onSaveResult = { bmp ->
                saveResult(bmp)
            }
        )
    }

    private fun startRemoveBackground() {
        val target = currentResult() ?: canvas.image ?: run { toast("Open a photo first"); return }
        if (!SmartMaskEngine.isRmbgInstalled(this)) {
            confirmDownloadSpec(ModelDownloader.birefnetLite)
            return
        }
        val threads = editThreads.text.toString().toIntOrNull()?.coerceIn(1, 6) ?: 4
        setBusy(true, "✂ BiRefNet removing background…")
        thread(name = "rmbg-run") {
            try {
                val alpha = SmartMaskEngine.computeForegroundAlpha(this, target, threads) { st ->
                    ui.post { txtStatus.text = st }
                }
                ui.post {
                    setBusy(false, "Background mask ready")
                    val options = arrayOf(
                        "1) Remove Background (Transparent PNG Cutout)",
                        "2) Select Subject Mask (உடை / நபர் தேர்வு)",
                        "3) Select Background Mask (பின்னணி மட்டும் மாற்ற)"
                    )
                    android.app.AlertDialog.Builder(this)
                        .setTitle("✂ Background Remove (BiRefNet Lite)")
                        .setItems(options) { _, which ->
                            when (which) {
                                0 -> {
                                    val cutout = SmartMaskEngine.applyAlphaCutout(target, alpha)
                                    results += cutout
                                    resultSeeds += lastSeed
                                    recordRecentInpaint(cutout, lastSeed, "BG Remove", "")
                                    showResultAt(results.lastIndex)
                                    scrollToOutputPreview()
                                    toast("Background removed! Tap ⬇ Download PNG to save transparent image.")
                                }
                                1 -> {
                                    val m = SmartMaskEngine.alphaToMaskBitmap(alpha, target.width, target.height, invert = false)
                                    canvas.applyMaskBitmap(m, combineAdd = false, combineSub = false)
                                    m.recycle()
                                    canvas.showResult = false
                                    updateUi()
                                    toast("Subject masked!")
                                }
                                2 -> {
                                    val m = SmartMaskEngine.alphaToMaskBitmap(alpha, target.width, target.height, invert = true)
                                    canvas.applyMaskBitmap(m, combineAdd = false, combineSub = false)
                                    m.recycle()
                                    canvas.showResult = false
                                    updateUi()
                                    toast("Background masked! Prompt எழுதி Inpaint அழுத்தவும்.")
                                }
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            } catch (t: Throwable) {
                ui.post {
                    setBusy(false, "Remove BG error: ${t.message}")
                    appendLog("Remove BG error: ${t.message}")
                    toast("Remove BG failed: ${t.message}")
                }
            }
        }
    }

    private fun startLamaErase() {
        if (!LaMaEraserEngine.isInstalled(this)) {
            confirmDownloadSpec(ModelDownloader.lamaInpaint)
            return
        }
        val image = canvas.image ?: run {
            toast("Upload a Source Image first")
            return
        }
        if (!canvas.hasMask()) {
            toast("Paint over the object you want to erase first")
            return
        }
        val mask = canvas.mask ?: return
        canvas.showResult = false
        val maskCopy = mask.copy(Bitmap.Config.ALPHA_8, false)
        val threads = editThreads.text.toString().toIntOrNull()?.coerceIn(1, 6) ?: 4
        val blend = chkBlend.isChecked
        val colorMatch = findViewById<CheckBox>(R.id.chkColorMatch).isChecked
        val feather = 0.004f + 0.196f * (findViewById<SeekBar>(R.id.seekFeather).progress / 100f)

        autoSaved = false
        setBusy(true, "⚡ LaMa erasing object…")
        val started = System.currentTimeMillis()
        thread(name = "lama-erase") {
            try {
                val out = LaMaEraserEngine.erase(
                    this, image, maskCopy, threads, feather, blend, colorMatch
                ) { st -> ui.post { txtStatus.text = st } }
                val secs = (System.currentTimeMillis() - started) / 1000.0
                ui.post {
                    maskCopy.recycle()
                    results += out
                    resultSeeds += lastSeed
                    recordRecentInpaint(out, lastSeed, "LaMa Erase", "")
                    autoSaveIfHidden(listOf(out))
                    showResultAt(results.lastIndex)
                    scrollToOutputPreview()
                    setBusy(false, "⚡ LaMa Erase done in ${"%.1f".format(secs)}s")
                    toast("⚡ Erased in ${"%.1f".format(secs)}s!")
                }
            } catch (t: Throwable) {
                ui.post {
                    maskCopy.recycle()
                    setBusy(false, "LaMa Erase error: ${t.message}")
                    appendLog("LaMa Erase error: ${t.message}")
                    toast("LaMa Erase failed: ${t.message}")
                }
            }
        }
    }

    private fun togglePoseDragMode() {
        val img = canvas.image ?: run { toast("Open a photo first"); return }
        if (canvas.posePoints == null) {
            canvas.posePoints = PoseOverlay.presets().first().points.copyOf()
        }
        canvas.tapSegmentMode = false
        canvas.poseMode = !canvas.poseMode
        canvas.showResult = false
        if (canvas.poseMode) {
            if (!ModelDownloader.isDownloaded(this, ModelDownloader.openposeControlNet)) {
                toast("🕺 Pose Drag ON! Joint-களை நகர்த்தலாம் (துல்லியமான pose-க்கு Settings-இல் OpenPose 689 MB download செய்யவும்)")
            } else {
                toast("🕺 Pose Drag ON! கை/கால்/தலை புள்ளிகளை விரலால் இழுத்து Inpaint அழுத்தவும்.")
            }
        }
        updateUi()
    }

    private fun showPosePresetDialog() {
        if (canvas.image == null) { toast("Open a photo first"); return }
        val presets = PoseOverlay.presets()
        val labels = presets.map { it.label }.toTypedArray() + arrayOf("Hide / Clear Pose Skeleton")
        android.app.AlertDialog.Builder(this)
            .setTitle("🕺 Choose Pose Skeleton Preset")
            .setItems(labels) { _, which ->
                if (which == presets.size) {
                    canvas.posePoints = null
                    canvas.poseMode = false
                    toast("Pose skeleton hidden")
                } else {
                    canvas.posePoints = presets[which].points.copyOf()
                    canvas.poseMode = true
                    canvas.tapSegmentMode = false
                    canvas.showResult = false
                    toast("Selected ${presets[which].label} · Drag joints to fine-tune")
                }
                updateUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun ensureOpenPoseControlNetReady(): Boolean {
        val cnFile = ModelDownloader.targetFile(this, ModelDownloader.openposeControlNet)
        if (!ModelDownloader.isDownloaded(this, ModelDownloader.openposeControlNet)) return false
        if (SdNative.hasControlNet()) {
            openPoseLoaded = true
            return true
        }
        ui.post { txtStatus.text = "Loading OpenPose ControlNet…" }
        val ok = SdNative.loadControlNet(cnFile.absolutePath)
        openPoseLoaded = ok
        ui.post { appendLog(if (ok) "OpenPose ControlNet hot-loaded." else "OpenPose ControlNet failed to load.") }
        return ok
    }

    private fun renderPoseForRegion(imgW: Int, imgH: Int, region: android.graphics.Rect, outW: Int, outH: Int, pts: FloatArray): ByteArray {
        val mapped = FloatArray(pts.size)
        val rw = region.width().toFloat().coerceAtLeast(1f)
        val rh = region.height().toFloat().coerceAtLeast(1f)
        for (i in 0 until PoseOverlay.NUM_JOINTS) {
            mapped[i * 2] = ((pts[i * 2] * imgW - region.left) / rw).coerceIn(0f, 1f)
            mapped[i * 2 + 1] = ((pts[i * 2 + 1] * imgH - region.top) / rh).coerceIn(0f, 1f)
        }
        return PoseOverlay.renderOpenPoseRgb(outW, outH, mapped)
    }

    private fun runManualFaceHandFix() {
        val target = currentResult() ?: canvas.image ?: run { toast("No image available"); return }
        if (loadedModelName == null) { toast("Load a model first"); return }
        if (!AutoDetailer.isInstalled(this)) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Face & Hand Auto-Fix")
                .setMessage("Download full Face + Hand Detector (12 MB) for hand fixing, or fix Faces now using built-in detector?")
                .setPositiveButton("Download 12 MB") { _, _ -> confirmDownloadDetailer() }
                .setNeutralButton("Fix Faces Now") { _, _ -> executeManualDetailer(target, fixHands = false) }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        executeManualDetailer(target, fixHands = true)
    }

    private fun executeManualDetailer(target: Bitmap, fixHands: Boolean) {
        val expandedDetailerDress = DressStylePhysics.expandDressStylePhysics(
            editPrompt.text.toString().trim(),
            editNegative.text.toString().trim()
        )
        val prompt = expandedDetailerDress.prompt
        val neg = expandedDetailerDress.negative
        val steps = (editSteps.text.toString().toIntOrNull() ?: 20).coerceIn(6, 40)
        val cfg = editCfg.text.toString().toFloatOrNull() ?: 7f
        val seed = (editSeed.text.toString().toLongOrNull()?.takeIf { it >= 0 } ?: lastSeed).coerceAtLeast(1L)
        val sampler = (spinSampler.selectedItem as Choice).value
        val scheduler = (spinScheduler.selectedItem as Choice).value
        val clipSkip = editClipSkip.text.toString().toIntOrNull() ?: -1
        val threads = editThreads.text.toString().toIntOrNull()?.coerceIn(1, 8) ?: 4
        setBusy(true, "✨ ADetailer scanning faces & hands…")
        thread(name = "adetailer-fix") {
            try {
                if (loadedBackend != "cpu") markGpuInFlight(true)
                val (fixed, nFixed) = AutoDetailer.refineFacesAndHands(
                    this, target, prompt, neg, steps, cfg, seed, sampler, scheduler, clipSkip,
                    loraFile?.absolutePath, loraStrength(), threads, fixFaces = true, fixHands = fixHands
                ) { st -> ui.post { txtStatus.text = st } }
                markGpuInFlight(false)
                ui.post {
                    setBusy(false, if (nFixed > 0) "✨ Refined $nFixed face/hand area(s)" else "No small face/hand boxes found")
                    if (nFixed > 0) {
                        results += fixed
                        resultSeeds += seed
                        recordRecentInpaint(fixed, seed, "Face/Hand Fix", editPrompt.text.toString())
                        autoSaveIfHidden(listOf(fixed))
                        showResultAt(results.lastIndex)
                        scrollToOutputPreview()
                        toast("Fixed $nFixed face/hand region(s)!")
                    } else {
                        fixed.recycle()
                        toast("No faces or hands detected to refine.")
                    }
                }
            } catch (t: Throwable) {
                markGpuInFlight(false)
                ui.post {
                    setBusy(false, "Auto-Fix failed: ${t.message}")
                    appendLog("Auto-Fix error: ${t.message}")
                    toast("Auto-Fix failed: ${t.message}")
                }
            }
        }
    }

    private fun runManualUpscale() {
        val target = currentResult() ?: canvas.image ?: run { toast("No image available"); return }
        if (!ModelDownloader.isDownloaded(this, ModelDownloader.esrganX2)) {
            confirmDownloadSpec(ModelDownloader.esrganX2)
            return
        }
        val modelPath = ModelDownloader.targetFile(this, ModelDownloader.esrganX2).absolutePath
        val threads = editThreads.text.toString().toIntOrNull()?.coerceIn(1, 8) ?: 4
        val computeMode = (spinCompute.selectedItem as Choice).value
        val backend = if (computeMode == 0) "cpu" else "vulkan0"
        setBusy(true, "🔍 Upscaling 2x via RealESRGAN…")
        thread(name = "esrgan-up") {
            try {
                if (backend != "cpu") markGpuInFlight(true)
                val rgb = ImageOps.rgbBytes(target)
                val outDims = IntArray(2)
                val outRgb = SdNative.upscale(rgb, target.width, target.height, modelPath, threads, backend, 2, outDims)
                markGpuInFlight(false)
                val outW = outDims[0].coerceAtLeast(target.width * 2)
                val outH = outDims[1].coerceAtLeast(target.height * 2)
                val upBmp = ImageOps.fromRgb(outRgb, outW, outH)
                ui.post {
                    setBusy(false, "🔍 Upscaled to ${outW}×${outH}")
                    results += upBmp
                    resultSeeds += lastSeed
                    recordRecentInpaint(upBmp, lastSeed, "Upscale 2x", "")
                    autoSaveIfHidden(listOf(upBmp))
                    showResultAt(results.lastIndex)
                    scrollToOutputPreview()
                    toast("Upscaled 2x (${outW}×${outH})!")
                }
            } catch (t: Throwable) {
                markGpuInFlight(false)
                ui.post {
                    setBusy(false, "Upscale failed: ${t.message}")
                    appendLog("Upscale error: ${t.message}")
                    toast("Upscale failed: ${t.message}")
                }
            }
        }
    }

    private fun confirmDownloadSam() {
        if (busy) return
        val useMirror = chkUseMirror.isChecked
        android.app.AlertDialog.Builder(this)
            .setTitle("Download Auto Tap Mask (SlimSAM)")
            .setMessage("Download SlimSAM Quantized ONNX (2 files, ~13.2 MB total)?\n\n• 1-tap object/clothing/body auto-masking offline")
            .setPositiveButton("Download (13 MB)") { _, _ -> startBundleDownload("sam", useMirror) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDownloadDetailer() {
        if (busy) return
        val useMirror = chkUseMirror.isChecked
        android.app.AlertDialog.Builder(this)
            .setTitle("Download Face & Hand Detector")
            .setMessage("Download YuNet Face + YOLOv8n Hand ONNX (~12 MB total)?\n\n• Automatically finds & sharpens blurry faces and hands")
            .setPositiveButton("Download (12 MB)") { _, _ -> startBundleDownload("detailer", useMirror) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startBundleDownload(kind: String, useMirror: Boolean) {
        if (busy) return
        val token = ++downloadToken
        downloadingModel = true
        btnCancel.text = "Cancel"
        val label = if (kind == "sam") "SlimSAM Auto-Mask" else "Face & Hand Detector"
        setBusy(true, "Downloading $label…")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread(name = "dl-$kind") {
            try {
                if (kind == "sam") {
                    ModelDownloader.downloadSamBundle(this, useMirror) { idx, cnt, title, done, total ->
                        ui.post { updateDownloadProgressUi(token, "($idx/$cnt) $title", done, total) }
                    }
                } else {
                    ModelDownloader.downloadDetailerBundle(this, useMirror) { idx, cnt, title, done, total ->
                        ui.post { updateDownloadProgressUi(token, "($idx/$cnt) $title", done, total) }
                    }
                }
                ui.post {
                    downloadToken++
                    downloadingModel = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    setBusy(false, "$label ready!")
                    toast("$label ready!")
                }
            } catch (t: Throwable) {
                ui.post {
                    downloadToken++
                    downloadingModel = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val msg = t.message ?: "Download failed"
                    setBusy(false, msg)
                    if (t is InterruptedException) toast(msg) else toast("$label failed: $msg")
                }
            }
        }
    }

    companion object {
        private const val REQ_IMAGE = 1
        private const val REQ_MODEL = 2
        private const val REQ_STYLE_IMAGE = 3
        private const val REQ_LORA = 4
        private const val REQ_DRIVER = 5
        private const val REQ_DESCRIBE_FILES = 6
        private const val REQ_DESCRIBE_IMAGE = 7
        private const val REQ_MODEL_FOLDER = 8
        private const val REQ_MOTION = 9
        private const val REQ_RESTORE_EDITED = 10
        private const val REQ_RESTORE_ORIGINAL = 11
        private const val REQ_SAVE_CUSTOM_FOLDER = 12
        private const val REQ_MOBILE_UPLOAD_SINGLE = 13
        private const val REQ_MOBILE_IMPORT_FOLDER = 14
    }

    // ---------------------------------------------------------------- Girls Cloud, Save Popups, Settings Tabs & Mobile Model Upload

    private fun openGirlsCloudSourcePicker() {
        GirlsCloudBridge.showCloudSourcePicker(
            ctx = this,
            uiHandler = ui,
            onPhotoPicked = { bmp, label ->
                setUnifiedSourceBitmap(bmp, mode != 0)
                toast("Loaded from Girls Cloud ($label)")
            },
            onError = { err -> toast(err) }
        )
    }

    private fun openSaveGalleryPopup() {
        if (restoringBlocks()) return
        if (mode == 3) { saveVideoGif(); return }
        val bmp = currentResult() ?: run { toast("Generate an image first"); return }
        openSaveGalleryPopupForBitmap(bmp)
    }

    private fun openSaveGalleryPopupForBitmap(bmp: Bitmap) {
        pendingSaveGalleryBitmap = bmp
        val savedUri = prefs.getString("customGalleryTreeUri", null)
        GirlsCloudBridge.showSaveGalleryPopup(
            ctx = this,
            savedTreeUriStr = savedUri,
            onPickCustomFolder = {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }
                @Suppress("DEPRECATION")
                startActivityForResult(i, REQ_SAVE_CUSTOM_FOLDER)
            },
            onSaveToDefault = {
                val target = pendingSaveGalleryBitmap ?: bmp
                pendingSaveGalleryBitmap = null
                saveResult(target)
            },
            onSaveToCustomFolder = { treeUri ->
                val target = pendingSaveGalleryBitmap ?: bmp
                pendingSaveGalleryBitmap = null
                saveResultToCustomFolder(treeUri, target)
            }
        )
    }

    private fun saveResultToCustomFolder(treeUri: Uri, targetBitmap: Bitmap? = null) {
        val bmp = targetBitmap ?: currentResult() ?: return
        val copy = try { bmp.copy(Bitmap.Config.ARGB_8888, false) } catch (_: Throwable) { null } ?: return
        thread(name = "save-custom-tree") {
            try {
                val name = "inpaint_${System.currentTimeMillis()}.png"
                GirlsCloudBridge.writeBitmapToTree(this, treeUri, copy, name)
                ui.post {
                    autoSaved = true
                    updateUi()
                    toast("Saved $name to custom folder!")
                }
            } catch (t: Throwable) {
                ui.post { toast("Custom folder save failed: ${t.message}") }
            } finally {
                copy.recycle()
            }
        }
    }

    private fun openSaveCloudPopup() {
        if (restoringBlocks()) return
        val bmp = currentResult() ?: run { toast("Generate an image first"); return }
        openSaveCloudPopupForBitmap(bmp, lastGeneratedGalleryId)
    }

    private fun openSaveCloudPopupForBitmap(bmp: Bitmap, galleryId: String?) {
        GirlsCloudBridge.showSaveCloudPopup(
            ctx = this,
            uiHandler = ui,
            bitmap = bmp,
            onSaved = { folderLabel -> toast("Saved to $folderLabel!") },
            onError = { err -> toast(err) },
            onUploadedUrl = { url ->
                if (galleryId != null && ::galleryStore.isInitialized) {
                    thread(name = "gallery-cloud-badge") {
                        val updated = galleryStore.updateCloudinaryUrl(galleryId, url)
                        ui.post {
                            galleryItems = updated
                            renderAppGallery()
                        }
                    }
                }
            }
        )
    }

    private fun selectSettingsTab(idx: Int) {
        val tabs = listOf(tabSetModels, tabSetGen, tabSetEngine, tabSetLog)
        tabs.forEachIndexed { i, b ->
            val active = (i == idx)
            b.setBackgroundResource(if (active) R.drawable.bg_mage_pill_active else R.drawable.bg_mage_pill_inactive)
            b.setTextColor(if (active) Color.WHITE else Color.parseColor("#33475B"))
        }
        // Dream Diffusion Open Cards: keep all Settings sections visible simultaneously.
        sectionSetModels.visibility = View.VISIBLE
        cardSettingsOther.visibility = View.VISIBLE
        sectionSetGen.visibility = View.VISIBLE
        sectionSetEngine.visibility = View.VISIBLE
        sectionSetLog.visibility = View.VISIBLE
    }

    private fun startSingleMobileModelUploadPicker(slot: InpaintModelImportManager.Slot? = null) {
        if (slot != null) {
            pendingSlotTarget = slot
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_MOBILE_UPLOAD_SINGLE)
            return
        }
        val items = mutableListOf("Auto-Detect (.onnx / .bin / .ncnn / .safetensors / .pth)")
        val slots = InpaintModelImportManager.Slot.values().toList()
        slots.forEach { items += it.label }
        android.app.AlertDialog.Builder(this)
            .setTitle("Upload Model from Mobile")
            .setItems(items.toTypedArray()) { _, which ->
                pendingSlotTarget = if (which == 0) null else slots[which - 1]
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                @Suppress("DEPRECATION")
                startActivityForResult(i, REQ_MOBILE_UPLOAD_SINGLE)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startMobileModelFolderImport() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_MOBILE_IMPORT_FOLDER)
    }

    private fun handleMobileSingleFilePicked(uri: Uri) {
        val chosenSlot = pendingSlotTarget
        pendingSlotTarget = null
        val (rawName, size) = ModelStore.queryName(this, uri)
        val low = rawName.lowercase()
        txtMobileUploadStatus.visibility = View.VISIBLE
        txtMobileUploadStatus.text = "Importing $rawName…"

        if (chosenSlot == null) {
            when {
                low.endsWith(".safetensors") || low.endsWith(".ckpt") || low.endsWith(".gguf") -> {
                    when {
                        "openpose" in low || "control_" in low -> {
                            thread(name = "import-cn") {
                                try {
                                    val dest = ModelStore.import(this, uri, "controlnet", keepOthers = true) { _, _ -> }
                                    ui.post {
                                        txtMobileUploadStatus.text = "✓ Imported ControlNet: ${dest.name}"
                                        refreshDownloadButtonBadges(); refreshMobileUploadSlots(); updateUi()
                                    }
                                } catch (t: Throwable) {
                                    ui.post { txtMobileUploadStatus.text = "Import failed: ${t.message}" }
                                }
                            }
                            return
                        }
                        "lora" in low || "lcm" in low -> { importLora(uri); txtMobileUploadStatus.text = "✓ Imported LoRA: $rawName"; return }
                        "motion" in low || "_mm" in low -> { importMotion(uri); txtMobileUploadStatus.text = "✓ Imported Motion: $rawName"; return }
                        else -> { importModel(uri); txtMobileUploadStatus.text = "✓ Imported Base Model: $rawName"; return }
                    }
                }
                low.endsWith(".pth") -> {
                    thread(name = "import-pth") {
                        try {
                            val dest = ModelStore.import(this, uri, "upscaler", keepOthers = false) { _, _ -> }
                            ui.post {
                                txtMobileUploadStatus.text = "✓ Imported Upscaler: ${dest.name}"
                                refreshDownloadButtonBadges(); refreshMobileUploadSlots(); updateUi()
                            }
                        } catch (t: Throwable) {
                            ui.post { txtMobileUploadStatus.text = "Import failed: ${t.message}" }
                        }
                    }
                    return
                }
                low.endsWith(".bin") || low.endsWith(".ncnn.param") || low.endsWith(".ncnn.bin") || low.endsWith(".param") -> {
                    thread(name = "import-ncnn") {
                        try {
                            val dest = InpaintModelImportManager.importNcnnOrBin(this, uri)
                            ui.post {
                                txtMobileUploadStatus.text = "✓ Imported NCNN/Bin: ${dest.name} (${dest.length() / 1024} KB)"
                                refreshMobileUploadSlots()
                            }
                        } catch (t: Throwable) {
                            ui.post { txtMobileUploadStatus.text = "Import failed: ${t.message}" }
                        }
                    }
                    return
                }
            }
        }

        val slot = chosenSlot ?: InpaintModelImportManager.detectOnnxSlotByName(rawName, size)
        if (slot == null) {
            // Ask which slot to map this .onnx into
            val slots = InpaintModelImportManager.Slot.values().toList()
            android.app.AlertDialog.Builder(this)
                .setTitle("Assign '$rawName' to slot:")
                .setItems(slots.map { it.label }.toTypedArray()) { _, which ->
                    pendingSlotTarget = slots[which]
                    handleMobileSingleFilePicked(uri)
                }
                .setNegativeButton("Cancel") { _, _ -> txtMobileUploadStatus.text = "Cancelled" }
                .show()
            return
        }

        thread(name = "import-onnx-slot") {
            try {
                val dest = InpaintModelImportManager.importOnnxToSlot(this, uri, slot)
                val info = InpaintModelImportManager.inspectOnnxSummary(dest)
                ui.post {
                    txtMobileUploadStatus.text = "✓ ${slot.label} ready (${dest.length() / 1024} KB)${if (info.isNotBlank()) " · $info" else ""}"
                    refreshMobileUploadSlots()
                    refreshDownloadButtonBadges()
                    updateUi()
                }
            } catch (t: Throwable) {
                ui.post { txtMobileUploadStatus.text = "ONNX import failed: ${t.message}" }
            }
        }
    }

    private fun handleMobileFolderImportPicked(treeUri: Uri) {
        txtMobileUploadStatus.visibility = View.VISIBLE
        txtMobileUploadStatus.text = "Scanning folder & importing .onnx / .bin / .ncnn / .safetensors…"
        thread(name = "import-folder-auto") {
            val res = InpaintModelImportManager.autoImportFolder(this, treeUri)
            ui.post {
                txtMobileUploadStatus.text = if (res.totalImported > 0)
                    "✓ Imported ${res.totalImported} file(s)\n${res.summary()}"
                else
                    res.summary()
                refreshMobileUploadSlots()
                refreshDownloadButtonBadges()
                updateUi()
            }
        }
    }

    private fun refreshMobileUploadSlots() {
        if (!::containerMobileSlots.isInitialized) return
        containerMobileSlots.removeAllViews()
        val d = resources.displayMetrics.density

        fun addRow(title: String, sub: String, active: Boolean, primaryBtnLabel: String, onPrimary: () -> Unit, onDelete: (() -> Unit)?) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
                setBackgroundResource(if (active) R.drawable.bg_mage_chip_active else R.drawable.bg_mage_input)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (6 * d).toInt() }
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = (6 * d).toInt()
                }
            }
            textCol.addView(TextView(this).apply {
                text = title
                textSize = 12.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.parseColor(if (active) "#4B56E8" else "#0E1B2B"))
            })
            textCol.addView(TextView(this).apply {
                text = sub
                textSize = 11f
                setTextColor(Color.parseColor("#33475B"))
            })
            row.addView(textCol)

            row.addView(Button(this).apply {
                text = primaryBtnLabel
                isAllCaps = false
                textSize = 11f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.parseColor("#0891B2"))
                setBackgroundResource(R.drawable.bg_mage_btn_secondary)
                setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (32 * d).toInt())
                setOnClickListener { onPrimary() }
            })
            if (onDelete != null) {
                row.addView(Button(this).apply {
                    text = "🗑"
                    textSize = 12f
                    setTextColor(Color.parseColor("#DC2626"))
                    setBackgroundResource(R.drawable.bg_mage_chip)
                    layoutParams = LinearLayout.LayoutParams((34 * d).toInt(), (32 * d).toInt()).apply {
                        marginStart = (5 * d).toInt()
                    }
                    setOnClickListener { onDelete() }
                })
            }
            containerMobileSlots.addView(row)
        }

        val slots = InpaintModelImportManager.listSlotStatuses(this)
        for (st in slots) {
            val sub = if (st.exists) "✓ Ready · ${st.summary}" else st.slot.hint
            addRow(
                title = st.slot.label,
                sub = sub,
                active = st.exists,
                primaryBtnLabel = if (st.exists) "Replace" else "Upload",
                onPrimary = { startSingleMobileModelUploadPicker(st.slot) },
                onDelete = if (st.exists) {
                    {
                        InpaintModelImportManager.deleteSlot(this, st.slot)
                        txtMobileUploadStatus.visibility = View.VISIBLE
                        txtMobileUploadStatus.text = "Deleted ${st.slot.label}"
                        refreshMobileUploadSlots()
                        refreshDownloadButtonBadges()
                        updateUi()
                    }
                } else null
            )
        }

        val ncnnFiles = InpaintModelImportManager.listLocalNcnnFiles(this)
        if (ncnnFiles.isNotEmpty()) {
            containerMobileSlots.addView(TextView(this).apply {
                text = "Local .bin / .ncnn.param + .ncnn.bin (${ncnnFiles.size})"
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.parseColor("#4B56E8"))
                setPadding(0, (6 * d).toInt(), 0, (4 * d).toInt())
            })
            for (nf in ncnnFiles) {
                addRow(
                    title = nf.file.name,
                    sub = "${nf.category} · ${nf.bytes / 1024L} KB",
                    active = true,
                    primaryBtnLabel = "Replace",
                    onPrimary = { startSingleMobileModelUploadPicker(null) },
                    onDelete = {
                        nf.file.delete()
                        txtMobileUploadStatus.visibility = View.VISIBLE
                        txtMobileUploadStatus.text = "Deleted ${nf.file.name}"
                        refreshMobileUploadSlots()
                    }
                )
            }
        }
    }

}
