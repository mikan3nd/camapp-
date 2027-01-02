package jp.mikan3nd.yohaku

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.camera2.CaptureRequest
import android.graphics.ImageFormat
import android.util.Range
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MeteringPointFactory
import androidx.camera.core.Preview
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

private val ScreenInk = Color(0xFF10110F)
private val ScreenPanel = Color(0xFF1A1B18)
private val ScreenPaper = Color(0xFFF3F0E8)
private val ScreenMuted = Color(0xFFAAA69D)
private val ScreenBrass = Color(0xFFDDBB80)
private const val FLASH_MODE_TORCH = 3
private const val EXPERIMENTAL_PREFS_NAME = "yohaku_experimental_camera"
private const val PREF_FORCE_8K_TRIAL = "force_8k_trial"
private const val PREF_IGNORE_THERMAL_AUTO_STOP = "ignore_thermal_auto_stop"

private enum class CameraPage { CAMERA, SETTINGS, INFO, LICENSES, EDITOR, VLOG }

@Composable
fun YohakuCameraApp(provider: ProcessCameraProvider?) {
    var page by remember { mutableStateOf(CameraPage.CAMERA) }
    var returnPage by remember { mutableStateOf(CameraPage.SETTINGS) }
    var editorPhoto by remember { mutableStateOf<Uri?>(null) }
    var editorLook by remember { mutableStateOf(PhotoLookPreset.NATURAL) }
    var selectedLook by remember { mutableStateOf(PhotoLookPreset.NATURAL) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var timerSeconds by remember { mutableIntStateOf(0) }
    var gridVisible by remember { mutableStateOf(true) }

    when (page) {
        CameraPage.CAMERA -> CameraHome(
            provider = provider,
            flashMode = flashMode,
            onFlashModeChange = { flashMode = it },
            timerSeconds = timerSeconds,
            onTimerSecondsChange = { timerSeconds = it },
            gridVisible = gridVisible,
            onGridVisibleChange = { gridVisible = it },
            selectedLook = selectedLook,
            onLookSelected = { selectedLook = it },
            onOpenSettings = { page = CameraPage.SETTINGS },
            onOpenVlog = { if (page == CameraPage.CAMERA) page = CameraPage.VLOG },
            onOpenEditor = { photo, look -> editorPhoto = photo; editorLook = look; page = CameraPage.EDITOR }
        )
        CameraPage.SETTINGS -> CameraSettingsScreen(
            flashMode = flashMode,
            onFlashModeChange = { flashMode = it },
            timerSeconds = timerSeconds,
            onTimerSecondsChange = { timerSeconds = it },
            gridVisible = gridVisible,
            onGridVisibleChange = { gridVisible = it },
            onOpenVlog = { page = CameraPage.VLOG },
            onBack = { page = CameraPage.CAMERA },
            onOpenInfo = { page = CameraPage.INFO },
            onOpenLicenses = { returnPage = CameraPage.SETTINGS; page = CameraPage.LICENSES }
        )
        CameraPage.INFO -> AppInfoScreen(
            onBack = { page = CameraPage.SETTINGS },
            onOpenLicenses = { returnPage = CameraPage.INFO; page = CameraPage.LICENSES }
        )
        CameraPage.LICENSES -> OpenSourceLicensesScreen(onBack = { page = returnPage })
        CameraPage.EDITOR -> PhotoEditorScreen(
            initialPhoto = editorPhoto,
            initialLook = editorLook,
            onBack = { page = CameraPage.CAMERA }
        )
        CameraPage.VLOG -> VlogEditorScreen(onBack = { page = CameraPage.CAMERA })
    }
}

@Composable
private fun CameraHome(
    provider: ProcessCameraProvider?,
    flashMode: Int,
    onFlashModeChange: (Int) -> Unit,
    timerSeconds: Int,
    onTimerSecondsChange: (Int) -> Unit,
    gridVisible: Boolean,
    onGridVisibleChange: (Boolean) -> Unit,
    selectedLook: PhotoLookPreset,
    onLookSelected: (PhotoLookPreset) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVlog: () -> Unit,
    onOpenEditor: (Uri?, PhotoLookPreset) -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val liveLookReference = remember { AtomicReference(selectedLook) }
    val experimentalPreferences = remember(context) { context.getSharedPreferences(EXPERIMENTAL_PREFS_NAME, Context.MODE_PRIVATE) }
    SideEffect { liveLookReference.set(selectedLook) }
    var hasCameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var secondaryCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var secondaryVideoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var videoRecording by remember { mutableStateOf<Recording?>(null) }
    var secondaryVideoRecording by remember { mutableStateOf<Recording?>(null) }
    var facing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var videoMode by remember { mutableStateOf(false) }
    var dualCameraMode by remember { mutableStateOf(false) }
    var manualMode by remember { mutableStateOf(false) }
    var isoValue by remember { mutableIntStateOf(200) }
    var exposureTimeNs by remember { mutableStateOf(10_000_000L) }
    var manualFocusEnabled by remember { mutableStateOf(false) }
    var focusDistance by remember { mutableFloatStateOf(0f) }
    var rawJpegEnabled by remember { mutableStateOf(false) }
    var rawJpegSupported by remember { mutableStateOf(false) }
    var selectedPhysicalLensId by remember { mutableStateOf<String?>(null) }
    var selectedFps by remember { mutableIntStateOf(30) }
    var stabilizationEnabled by remember { mutableStateOf(false) }
    var hardwareCapabilities by remember { mutableStateOf(CameraHardwareCapabilities()) }
    var logMode by remember { mutableStateOf(false) }
    var setlogClipCount by remember { mutableIntStateOf(0) }
    var recordingActive by remember { mutableStateOf(false) }
    var dualFilesRemaining by remember { mutableIntStateOf(0) }
    var audioGrantedForRecording by remember { mutableStateOf(false) }
    var startRecordingRequested by remember { mutableStateOf(false) }
    var levelVisible by remember { mutableStateOf(true) }
    var exposureRange by remember { mutableStateOf(-2f..2f) }
    var hasExposureCompensation by remember { mutableStateOf(false) }
    var exposureStepEv by remember { mutableFloatStateOf(1f) }
    var exposureValue by remember { mutableFloatStateOf(0f) }
    var zoomValue by remember { mutableFloatStateOf(1f) }
    var tiltDegrees by remember { mutableFloatStateOf(0f) }
    var focusMarker by remember { mutableStateOf<Offset?>(null) }
    var latestPhoto by remember { mutableStateOf<Uri?>(null) }
    var latestVideo by remember { mutableStateOf<Uri?>(null) }
    var latestSecondaryVideo by remember { mutableStateOf<Uri?>(null) }
    var captureRequested by remember { mutableStateOf(false) }
    var captureBusy by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var toolsOpen by remember { mutableStateOf(false) }
    var eightKCandidate by remember { mutableStateOf<Camera2EightKCandidate?>(null) }
    var forceEightKTrial by remember(experimentalPreferences) { mutableStateOf(experimentalPreferences.getBoolean(PREF_FORCE_8K_TRIAL, false)) }
    var ignoreThermalAutoStop by remember(experimentalPreferences) { mutableStateOf(experimentalPreferences.getBoolean(PREF_IGNORE_THERMAL_AUTO_STOP, false)) }
    var eightKBetaEnabled by remember { mutableStateOf(false) }
    var eightKTransitioning by remember { mutableStateOf(false) }
    var eightKPreviewReady by remember { mutableStateOf(false) }
    var eightKStatusWarning by remember { mutableStateOf<String?>(null) }
    var eightKController by remember { mutableStateOf<Camera2EightKRecorder?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPermission = granted
        if (!granted) Toast.makeText(context, "撮影にはカメラ権限が必要です", Toast.LENGTH_LONG).show()
    }
    val storagePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) captureRequested = true
        else {
            captureBusy = false
            Toast.makeText(context, "画像保存の権限が許可されませんでした", Toast.LENGTH_LONG).show()
        }
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        audioGrantedForRecording = granted
        if (!granted) Toast.makeText(context, "マイク権限がないため音声なしで録画します", Toast.LENGTH_LONG).show()
        startRecordingRequested = true
    }
    val legacyVideoStoragePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                audioGrantedForRecording = true
                startRecordingRequested = true
            } else audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else Toast.makeText(context, "8K動画を保存するにはストレージ権限が必要です", Toast.LENGTH_LONG).show()
    }
    val eightKModeActive = eightKBetaEnabled && videoMode && !logMode && !dualCameraMode && facing == CameraSelector.LENS_FACING_BACK
    val eightKTrialAvailable = (eightKCandidate?.qualifiesForTrial == true) || forceEightKTrial
    val disableEightKMode: () -> Unit = {
        if (!eightKBetaEnabled) Unit else {
            eightKTransitioning = true
            val activeController = eightKController
            if (activeController == null) {
                eightKPreviewReady = false
                eightKBetaEnabled = false
                eightKTransitioning = false
            } else {
                activeController.close {
                    if (eightKController === activeController) eightKController = null
                    eightKPreviewReady = false
                    eightKStatusWarning = null
                    eightKBetaEnabled = false
                    eightKTransitioning = false
                }
            }
        }
    }
    val enableEightKMode: () -> Unit = {
        val candidate = eightKCandidate
        if (candidate == null || !eightKTrialAvailable) {
            Toast.makeText(context, "約40MP級以上の背面カメラが見つかりません。強制表示を有効にして再試行してください。", Toast.LENGTH_LONG).show()
        } else if (provider == null || !hasCameraPermission) {
            Toast.makeText(context, "カメラを準備できません", Toast.LENGTH_LONG).show()
        } else {
            eightKTransitioning = true
            runCatching { provider.unbindAll() }
            scope.launch {
                delay(350)
                facing = CameraSelector.LENS_FACING_BACK
                selectedPhysicalLensId = null
                manualMode = false
                manualFocusEnabled = false
                rawJpegEnabled = false
                dualCameraMode = false
                logMode = false
                videoMode = true
                eightKStatusWarning = null
                cameraError = null
                eightKBetaEnabled = true
                eightKTransitioning = false
            }
        }
    }
    val toggleEightKMode: () -> Unit = { if (eightKBetaEnabled) disableEightKMode() else enableEightKMode() }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    LaunchedEffect(context) {
        setlogClipCount = withContext(Dispatchers.IO) { SetlogClipRepository.list(context).size }
        eightKCandidate = withContext(Dispatchers.IO) { findCamera2EightKCandidate(context) }
    }

    val secondaryPreviewView = remember(context) {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.PERFORMANCE }
    }
    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
    }
    val eightKTextureView = remember(context) { TextureView(context) }
    var displayRotation by remember(previewView) { mutableIntStateOf(previewView.display?.rotation ?: Surface.ROTATION_0) }
    DisposableEffect(context, previewView) {
        val displays = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == previewView.display?.displayId) {
                    displayRotation = previewView.display?.rotation ?: displayRotation
                }
            }
        }
        displays.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { displays.unregisterDisplayListener(listener) }
    }
    LaunchedEffect(configuration.orientation, displayRotation, imageCapture, videoCapture, secondaryVideoCapture) {
        imageCapture?.targetRotation = displayRotation
        videoCapture?.targetRotation = displayRotation
        secondaryVideoCapture?.targetRotation = displayRotation
    }

    DisposableEffect(
        provider, previewView, secondaryPreviewView, lifecycleOwner, facing, hasCameraPermission,
        videoMode, dualCameraMode, selectedPhysicalLensId, rawJpegEnabled, selectedFps, stabilizationEnabled, eightKModeActive,
    ) {
        if (eightKModeActive) {
            runCatching { provider?.unbindAll() }
            camera = null
            secondaryCamera = null
            imageCapture = null
            videoCapture = null
            secondaryVideoCapture = null
            hardwareCapabilities = CameraHardwareCapabilities()
            rawJpegSupported = false
            onDispose { runCatching { provider?.unbindAll() } }
        } else if (provider == null || !hasCameraPermission) {
            camera = null
            secondaryCamera = null
            imageCapture = null
            videoCapture = null
            secondaryVideoCapture = null
            onDispose { }
        } else {
            var liveEffect: CameraLookEffectHandle? = null
            try {
                provider.unbindAll()
                secondaryCamera = null
                imageCapture = null
                videoCapture = null
                secondaryVideoCapture = null
                if (dualCameraMode) {
                    val oppositeFacing = if (facing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                    val combo = provider.availableConcurrentCameraInfos.firstOrNull { list ->
                        list.any { it.lensFacing == facing } && list.any { it.lensFacing == oppositeFacing }
                    } ?: throw IllegalStateException("この端末は前後カメラ同時利用に対応していません")
                    val primaryInfo = combo.first { it.lensFacing == facing }
                    val secondaryInfo = combo.first { it.lensFacing != facing }
                    val primaryPreview = Preview.Builder().also { builder ->
                        selectedPhysicalLensId?.let { Camera2Interop.Extender(builder).setPhysicalCameraId(it) }
                    }.build().also { it.surfaceProvider = previewView.surfaceProvider; it.targetRotation = displayRotation }
                    val secondaryPreview = Preview.Builder().build().also { it.surfaceProvider = secondaryPreviewView.surfaceProvider; it.targetRotation = displayRotation }
                    val primaryRecorder = createVideoCapture(selectedFps, stabilizationEnabled, selectedPhysicalLensId).also { it.targetRotation = displayRotation }
                    // Different concurrent sensors may expose different FPS modes; let CameraX/AE choose safely here.
                    val secondaryRecorder = createVideoCapture(selectedFps, stabilizationEnabled, null, fpsRange = null).also { it.targetRotation = displayRotation }
                    val primaryConfig = ConcurrentCamera.SingleCameraConfig(
                        primaryInfo.getCameraSelector(),
                        UseCaseGroup.Builder().addUseCase(primaryPreview).addUseCase(primaryRecorder).build(),
                        lifecycleOwner,
                    )
                    val secondaryConfig = ConcurrentCamera.SingleCameraConfig(
                        secondaryInfo.getCameraSelector(),
                        UseCaseGroup.Builder().addUseCase(secondaryPreview).addUseCase(secondaryRecorder).build(),
                        lifecycleOwner,
                    )
                    val concurrent = provider.bindToLifecycle(listOf(primaryConfig, secondaryConfig))
                    camera = concurrent.cameras.getOrNull(0)
                    secondaryCamera = concurrent.cameras.getOrNull(1)
                    videoCapture = primaryRecorder
                    secondaryVideoCapture = secondaryRecorder
                    hardwareCapabilities = readCameraHardwareCapabilities(context, provider, primaryInfo)
                    rawJpegSupported = false
                    rawJpegEnabled = false
                    cameraError = null
                } else {
                    val selector = cameraSelectorForFacing(facing)
                    val previewBuilder = Preview.Builder()
                    selectedPhysicalLensId?.let { id -> Camera2Interop.Extender(previewBuilder).setPhysicalCameraId(id) }
                    val preview = previewBuilder.build().also { it.surfaceProvider = previewView.surfaceProvider; it.targetRotation = displayRotation }
                    val selectedInfo = provider.getCameraInfo(selector)
                    rawJpegSupported = selectedPhysicalLensId == null && runCatching {
                        ImageCapture.getImageCaptureCapabilities(selectedInfo).supportedOutputFormats.contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
                    }.getOrDefault(false)
                    val useRawJpeg = rawJpegEnabled && rawJpegSupported
                    val stillBuilder = ImageCapture.Builder()
                        .setCaptureMode(if (useRawJpeg) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setFlashMode(if (flashMode == FLASH_MODE_TORCH) ImageCapture.FLASH_MODE_OFF else flashMode)
                    selectedPhysicalLensId?.let { id -> Camera2Interop.Extender(stillBuilder).setPhysicalCameraId(id) }
                    if (useRawJpeg) stillBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
                    val stillCapture = stillBuilder.build().also { it.targetRotation = displayRotation }
                    val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD)).build()
                    val videoRecorder = createVideoCapture(
                        selectedFps, stabilizationEnabled, selectedPhysicalLensId, recorder,
                        fpsRange = supportedFpsRange(context, provider, facing, selectedFps, selectedPhysicalLensId),
                    ).also { it.targetRotation = displayRotation }
                    liveEffect = createCameraLookEffect(
                        preset = { liveLookReference.get() },
                        targets = CameraEffect.PREVIEW or (if (videoMode) CameraEffect.VIDEO_CAPTURE else 0),
                        onError = { cameraError = "ライブ効果を適用できませんでした: ${it.message ?: "CameraX error"}" },
                    )
                    val group = UseCaseGroup.Builder()
                        .addUseCase(preview)
                        .addUseCase(if (videoMode) videoRecorder else stillCapture)
                        .addEffect(liveEffect!!.cameraEffect)
                        .build()
                    camera = provider.bindToLifecycle(lifecycleOwner, selector, group)
                    imageCapture = if (videoMode) null else stillCapture
                    videoCapture = if (videoMode) videoRecorder else null
                    hardwareCapabilities = readCameraHardwareCapabilities(context, provider, camera!!.cameraInfo, selectedPhysicalLensId)
                    if (rawJpegEnabled && !rawJpegSupported) {
                        rawJpegEnabled = false
                        cameraError = "このレンズはRAW+DNGに非対応のためJPEGへ戻しました。"
                    } else cameraError = null
                    camera?.cameraControl?.enableTorch(flashMode == FLASH_MODE_TORCH)
                    val exposureState = camera?.cameraInfo?.exposureState
                    val compensation = exposureState?.exposureCompensationRange
                    val stepEv = exposureState?.exposureCompensationStep?.toFloat() ?: 1f
                    if (compensation != null && compensation.upper > compensation.lower && stepEv > 0f && stepEv.isFinite()) {
                        exposureStepEv = stepEv
                        exposureRange = (compensation.lower * stepEv)..(compensation.upper * stepEv)
                        exposureValue = 0f
                        hasExposureCompensation = true
                    } else {
                        exposureStepEv = 1f
                        exposureRange = -2f..2f
                        exposureValue = 0f
                        hasExposureCompensation = false
                    }
                    zoomValue = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1f
                }
            } catch (error: Exception) {
                runCatching { liveEffect?.close() }
                camera = null
                secondaryCamera = null
                imageCapture = null
                videoCapture = null
                secondaryVideoCapture = null
                cameraError = error.message?.let { "カメラを構成できませんでした: $it" } ?: "このカメラ構成は利用できません。写真モードへ戻してください。"
            }
            onDispose {
                videoRecording?.close()
                secondaryVideoRecording?.close()
                videoRecording = null
                secondaryVideoRecording = null
                recordingActive = false
                runCatching { provider.unbindAll() }
                runCatching { liveEffect?.close() }
                camera = null
                secondaryCamera = null
                imageCapture = null
                videoCapture = null
                secondaryVideoCapture = null
            }
        }
    }

    DisposableEffect(eightKModeActive, eightKCandidate, eightKTextureView) {
        if (!eightKModeActive || eightKCandidate == null) {
            onDispose { }
        } else {
            val controller = Camera2EightKRecorder(
                context = context,
                candidate = eightKCandidate!!,
                onPreviewReady = { eightKPreviewReady = it },
                onRecordingChanged = { recordingActive = it },
                onRiskWarning = { eightKStatusWarning = it },
                onVideoSaved = { uri ->
                    latestVideo = uri
                    latestPhoto = null
                    Toast.makeText(context, "8K動画をMovies/YohakuCameraに保存しました", Toast.LENGTH_LONG).show()
                },
                onError = { message ->
                    cameraError = message
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                },
                onAutomaticStop = { message -> Toast.makeText(context, message, Toast.LENGTH_LONG).show() },
            )
            eightKController = controller
            controller.attach(eightKTextureView)
            onDispose {
                if (eightKController === controller) eightKController = null
                controller.close()
                eightKPreviewReady = false
                recordingActive = false
                eightKStatusWarning = null
            }
        }
    }

    DisposableEffect(lifecycleOwner, eightKModeActive, eightKController) {
        if (!eightKModeActive) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) disableEightKMode()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var registered = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.values.size >= 2) {
                    val raw = Math.toDegrees(kotlin.math.atan2(event.values[0].toDouble(), event.values[1].toDouble())).toFloat()
                    tiltDegrees = when {
                        raw > 90f -> raw - 180f
                        raw < -90f -> raw + 180f
                        else -> raw
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        fun startSensor() {
            if (!registered && sensor != null) registered = manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        }
        fun stopSensor() {
            if (registered) manager.unregisterListener(listener)
            registered = false
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) startSensor()
            if (event == Lifecycle.Event.ON_PAUSE) stopSensor()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) startSensor()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopSensor()
        }
    }

    LaunchedEffect(camera, manualMode, isoValue, exposureTimeNs, manualFocusEnabled, focusDistance, dualCameraMode) {
        val current = camera ?: return@LaunchedEffect
        val isoRange = hardwareCapabilities.isoRange
        val timeRange = hardwareCapabilities.exposureTimeRangeNs
        applyManualCameraControls(
            current,
            manualMode && !dualCameraMode && hardwareCapabilities.manualExposure && isoRange != null && timeRange != null,
            isoRange?.let { isoValue.coerceIn(it.lower, it.upper) } ?: isoValue,
            timeRange?.let { exposureTimeNs.coerceIn(it.lower, it.upper) } ?: exposureTimeNs,
            focusDistance.coerceIn(0f, hardwareCapabilities.minimumFocusDistance),
            manualFocusEnabled && !dualCameraMode && hardwareCapabilities.manualFocus,
        )
    }

    LaunchedEffect(camera, flashMode, imageCapture) {
        camera?.cameraControl?.enableTorch(!dualCameraMode && flashMode == FLASH_MODE_TORCH)
        imageCapture?.setFlashMode(if (flashMode == FLASH_MODE_TORCH) ImageCapture.FLASH_MODE_OFF else flashMode)
    }

    LaunchedEffect(camera) {
        val current = camera ?: return@LaunchedEffect
        current.cameraInfo.zoomState.observe(lifecycleOwner) { state ->
            state?.let { zoomValue = it.zoomRatio }
        }
    }

    LaunchedEffect(captureRequested, imageCapture) {
        if (!captureRequested) return@LaunchedEffect
        val capture = imageCapture
        if (capture == null) {
            captureRequested = false
            captureBusy = false
            Toast.makeText(context, "カメラを準備できませんでした", Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }
        try {
            for (remaining in timerSeconds downTo 1) {
                countdown = remaining
                delay(1_000)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            countdown = 0
            throw cancelled
        }
        countdown = 0
        captureRequested = false
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Yohaku_$timestamp.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/YohakuCamera")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        ).build()
        var pendingRawUri: Uri? = null
        var pendingJpegUri: Uri? = null
        try {
            if (rawJpegEnabled && rawJpegSupported) {
                val rawValues = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "Yohaku_${timestamp}_RAW.dng")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/x-adobe-dng")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/YohakuCamera")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val rawUri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, rawValues)
                pendingRawUri = rawUri
                val jpegValues = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "Yohaku_$timestamp.jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/YohakuCamera")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val jpegUri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, jpegValues)
                pendingJpegUri = jpegUri
                if (rawUri == null || jpegUri == null) throw IllegalStateException("MediaStoreの保存先を作成できません")
                val rawOptions = ImageCapture.OutputFileOptions.Builder(context.contentResolver, rawUri, ContentValues()).build()
                val jpegOptions = ImageCapture.OutputFileOptions.Builder(context.contentResolver, jpegUri, ContentValues()).build()
                val completedFormats = mutableSetOf<Int>()
                capture.takePicture(rawOptions, jpegOptions, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        completedFormats += output.imageFormat
                        if (completedFormats.contains(ImageFormat.RAW_SENSOR) && completedFormats.contains(ImageFormat.JPEG)) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                                runCatching { context.contentResolver.update(rawUri, ready, null, null) }
                                runCatching { context.contentResolver.update(jpegUri, ready, null, null) }
                            }
                            latestPhoto = jpegUri
                            latestVideo = null
                            captureBusy = false
                            Toast.makeText(context, "RAW(DNG)とJPEGを保存しました", Toast.LENGTH_SHORT).show()
                        }
                    }
                    override fun onError(exception: ImageCaptureException) {
                        listOf(rawUri, jpegUri).forEach { runCatching { context.contentResolver.delete(it, null, null) } }
                        captureBusy = false
                        Toast.makeText(context, "RAW+JPEG撮影に失敗しました: ${exception.message ?: "CameraX error"}", Toast.LENGTH_LONG).show()
                    }
                })
                return@LaunchedEffect
            }
            capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val uri = output.savedUri
                    if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val visible = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                        runCatching { context.contentResolver.update(uri, visible, null, null) }
                    }
                    latestPhoto = uri
                    latestVideo = null
                    captureBusy = false
                    if (uri != null) Toast.makeText(context, "写真を保存しました", Toast.LENGTH_SHORT).show()
                }
                override fun onError(exception: ImageCaptureException) {
                    captureBusy = false
                    Toast.makeText(context, "撮影できませんでした: ${exception.message ?: "CameraX error"}", Toast.LENGTH_LONG).show()
                }
            })
        } catch (error: Exception) {
            listOfNotNull(pendingRawUri, pendingJpegUri).forEach { runCatching { context.contentResolver.delete(it, null, null) } }
            captureBusy = false
            Toast.makeText(context, "撮影を開始できませんでした", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(startRecordingRequested, videoCapture, audioGrantedForRecording) {
        if (!startRecordingRequested) return@LaunchedEffect
        startRecordingRequested = false
        if (eightKModeActive) {
            val controller = eightKController
            if (controller == null || !eightKPreviewReady) {
                Toast.makeText(context, "8K用Camera2プレビューを準備できません", Toast.LENGTH_LONG).show()
            } else controller.startRecording(audioGrantedForRecording, ignoreThermalAutoStop)
            return@LaunchedEffect
        }
        val capture = videoCapture
        if (dualCameraMode) {
            val secondCapture = secondaryVideoCapture
            if (capture == null || secondCapture == null) {
                Toast.makeText(context, "Dual録画を準備できません。前後カメラ同時対応を確認してください。", Toast.LENGTH_LONG).show()
                return@LaunchedEffect
            }
            val hasAudio = audioGrantedForRecording && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            dualFilesRemaining = 2
            recordingActive = true
            try {
                videoRecording = beginVideoRecording(context, capture, hasAudio, "_primary", onStarted = {}) { uri, error ->
                    if (uri != null) latestVideo = uri
                    if (error != null) Toast.makeText(context, "主カメラ録画に失敗しました: $error", Toast.LENGTH_LONG).show()
                    videoRecording = null
                    dualFilesRemaining = (dualFilesRemaining - 1).coerceAtLeast(0)
                    if (dualFilesRemaining == 0) recordingActive = false
                }
                secondaryVideoRecording = beginVideoRecording(context, secondCapture, false, "_secondary", onStarted = {}) { uri, error ->
                    if (uri != null) latestSecondaryVideo = uri
                    if (error != null) Toast.makeText(context, "副カメラ録画に失敗しました: $error", Toast.LENGTH_LONG).show()
                    secondaryVideoRecording = null
                    dualFilesRemaining = (dualFilesRemaining - 1).coerceAtLeast(0)
                    if (dualFilesRemaining == 0) recordingActive = false
                }
            } catch (error: Exception) {
                videoRecording?.stop()
                secondaryVideoRecording?.stop()
                dualFilesRemaining = 0
                recordingActive = false
                Toast.makeText(context, "Dual録画を開始できませんでした: ${error.message ?: "CameraX error"}", Toast.LENGTH_LONG).show()
            }
            return@LaunchedEffect
        }
        if (capture == null) {
            Toast.makeText(context, "動画カメラを準備できませんでした", Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        if (logMode) {
            val capturedAtMillis = System.currentTimeMillis()
            val privateClip = runCatching { SetlogClipRepository.newClipFile(context, capturedAtMillis) }.getOrElse { error ->
                recordingActive = false
                Toast.makeText(context, "2秒VLOGの保存先を準備できません: ${error.message ?: "保存領域エラー"}", Toast.LENGTH_LONG).show()
                return@LaunchedEffect
            }
            try {
                var pending = capture.output.prepareRecording(
                    context,
                    FileOutputOptions.Builder(privateClip).build(),
                )
                val canRecordAudio = audioGrantedForRecording &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (canRecordAudio) pending = pending.withAudioEnabled()
                videoRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> recordingActive = true
                        is VideoRecordEvent.Finalize -> {
                            recordingActive = false
                            videoRecording = null
                            if (!event.hasError() && privateClip.isFile && privateClip.length() > 0L) {
                                scope.launch {
                                    val saved = runCatching {
                                        withContext(Dispatchers.IO) {
                                            SetlogClipRepository.save(context, privateClip, capturedAtMillis)
                                            SetlogClipRepository.list(context).size
                                        }
                                    }
                                    if (saved.isSuccess) {
                                        setlogClipCount = saved.getOrThrow()
                                        latestVideo = null
                                        latestPhoto = null
                                        Toast.makeText(context, "2秒VLOGをアプリ内に保存しました（${setlogClipCount}本）", Toast.LENGTH_SHORT).show()
                                    } else {
                                        privateClip.delete()
                                        Toast.makeText(context, "2秒VLOGを記録できませんでした: ${saved.exceptionOrNull()?.message ?: "保存エラー"}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            } else {
                                privateClip.delete()
                                Toast.makeText(context, "2秒VLOGを保存できませんでした: ${event.cause?.message ?: event.error}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            } catch (error: Exception) {
                privateClip.delete()
                recordingActive = false
                videoRecording = null
                Toast.makeText(context, "2秒VLOGを開始できませんでした: ${error.message ?: "録画エラー"}", Toast.LENGTH_LONG).show()
            }
            return@LaunchedEffect
        }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "Yohaku_$timestamp.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/YohakuCamera")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val options = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .build()
        try {
            var pending = capture.output.prepareRecording(context, options)
            val canRecordAudio = audioGrantedForRecording &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (canRecordAudio) pending = pending.withAudioEnabled()
            videoRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> recordingActive = true
                    is VideoRecordEvent.Finalize -> {
                        recordingActive = false
                        videoRecording = null
                        val uri = event.outputResults.outputUri
                        if (!event.hasError() && uri != Uri.EMPTY) {
                            latestVideo = uri
                            latestPhoto = null
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                runCatching { context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) }
                            }
                            Toast.makeText(context, "動画を保存しました", Toast.LENGTH_SHORT).show()
                        } else {
                            if (uri != Uri.EMPTY) runCatching { context.contentResolver.delete(uri, null, null) }
                            Toast.makeText(context, "動画を保存できませんでした: ${event.cause?.message ?: event.error}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        } catch (error: Exception) {
            recordingActive = false
            videoRecording = null
            Toast.makeText(context, "録画を開始できませんでした: ${error.message ?: "カメラエラー"}", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(recordingActive, logMode) {
        if (recordingActive && logMode) {
            delay(2_000)
            videoRecording?.stop()
            secondaryVideoRecording?.stop()
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(Color.Black)
            .padding(WindowInsets.statusBars.asPaddingValues())
            .padding(WindowInsets.navigationBars.asPaddingValues())
    ) {
        val landscape = maxWidth > maxHeight
        val selectedCaptureMode = when {
            logMode -> CameraCaptureMode.LOG
            videoMode -> CameraCaptureMode.VIDEO
            else -> CameraCaptureMode.PHOTO
        }
        val onSelectCaptureMode: (CameraCaptureMode) -> Unit = { mode ->
            if (!recordingActive && !eightKModeActive && !eightKTransitioning) {
                if (mode == CameraCaptureMode.PHOTO && dualCameraMode) dualCameraMode = false
                when (mode) {
                    CameraCaptureMode.PHOTO -> { videoMode = false; logMode = false }
                    CameraCaptureMode.VIDEO -> { videoMode = true; logMode = false }
                    CameraCaptureMode.LOG -> { videoMode = true; logMode = true }
                }
            }
        }
        val shutterEnabled = when {
            recordingActive -> true
            eightKTransitioning -> false
            eightKModeActive -> eightKPreviewReady && !eightKTransitioning
            else -> camera != null && (videoMode || !captureBusy)
        }
        val onShutter: () -> Unit = {
            if (videoMode) {
                if (recordingActive) {
                    if (eightKModeActive) eightKController?.stopRecording()
                    else {
                        videoRecording?.stop()
                        secondaryVideoRecording?.stop()
                    }
                } else if (eightKModeActive) {
                    if (!eightKPreviewReady) Toast.makeText(context, "8K用Camera2プレビューを準備しています", Toast.LENGTH_SHORT).show()
                    else if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        legacyVideoStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        audioGrantedForRecording = true
                        startRecordingRequested = true
                    } else audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else if (camera == null) {
                    Toast.makeText(context, "動画カメラを準備できませんでした", Toast.LENGTH_SHORT).show()
                } else if (videoCapture == null) {
                    Toast.makeText(context, "動画カメラを準備できませんでした", Toast.LENGTH_SHORT).show()
                } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    audioGrantedForRecording = true
                    startRecordingRequested = true
                } else {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            } else if (camera != null && !captureBusy) {
                captureBusy = true
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else captureRequested = true
            }
        }

        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (hasCameraPermission && provider != null && (camera != null || eightKModeActive)) {
                if (eightKModeActive) AndroidView(factory = { eightKTextureView }, modifier = Modifier.fillMaxSize())
                else AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                if (dualCameraMode && secondaryCamera != null) {
                    AndroidView(
                        factory = { secondaryPreviewView },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).size(width = 92.dp, height = 126.dp)
                            .clip(RoundedCornerShape(13.dp)).background(ScreenInk),
                    )
                }
                Canvas(
                    Modifier.fillMaxSize()
                        .pointerInput(camera, previewView) {
                            detectTapGestures { point ->
                                focusMarker = point
                                val metering = previewView.meteringPointFactory.createPoint(point.x, point.y)
                                val action = FocusMeteringAction.Builder(metering).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                                runCatching { camera?.cameraControl?.startFocusAndMetering(action) }
                                scope.launch { delay(1_100); focusMarker = null }
                            }
                        }
                        .pointerInput(camera) {
                            detectTransformGestures { _, _, zoom, _ ->
                                val current = camera ?: return@detectTransformGestures
                                val state = current.cameraInfo.zoomState.value
                                if (state != null) {
                                    val next = (zoomValue * zoom).coerceIn(state.minZoomRatio, state.maxZoomRatio)
                                    zoomValue = next
                                    current.cameraControl.setZoomRatio(next)
                                }
                            }
                        }
                ) {
                    if (gridVisible) {
                        val line = Color.White.copy(alpha = 0.35f)
                        drawLine(line, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1.dp.toPx())
                        drawLine(line, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), 1.dp.toPx())
                        drawLine(line, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1.dp.toPx())
                        drawLine(line, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), 1.dp.toPx())
                    }
                    if (levelVisible) rotate(tiltDegrees, pivot = Offset(size.width / 2f, size.height / 2f)) {
                        val centerY = size.height * 0.16f
                        drawLine(
                            color = if (kotlin.math.abs(tiltDegrees) < 1.2f) Color(0xFFB8D7A2) else ScreenBrass.copy(alpha = 0.9f),
                            start = Offset(size.width * 0.38f, centerY), end = Offset(size.width * 0.62f, centerY),
                            strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round
                        )
                    }
                    focusMarker?.let { point ->
                        drawCircle(ScreenBrass, radius = 25.dp.toPx(), center = point, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                        drawLine(ScreenBrass, Offset(point.x - 32.dp.toPx(), point.y), Offset(point.x - 18.dp.toPx(), point.y), 1.dp.toPx())
                        drawLine(ScreenBrass, Offset(point.x + 18.dp.toPx(), point.y), Offset(point.x + 32.dp.toPx(), point.y), 1.dp.toPx())
                        drawLine(ScreenBrass, Offset(point.x, point.y - 32.dp.toPx()), Offset(point.x, point.y - 18.dp.toPx()), 1.dp.toPx())
                        drawLine(ScreenBrass, Offset(point.x, point.y + 18.dp.toPx()), Offset(point.x, point.y + 32.dp.toPx()), 1.dp.toPx())
                    }
                }
                Text(
                    if (eightKModeActive) "8K β · Camera2 · HEVC 24fps" else "LIVE · ${selectedLook.label()}",
                    Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 68.dp)
                        .clip(CircleShape).background(Color.Black.copy(alpha = 0.42f)).padding(horizontal = 10.dp, vertical = 6.dp),
                    color = Color.White, fontSize = 10.sp
                )
                if (countdown > 0) Text("$countdown", color = Color.White, fontSize = 76.sp, fontWeight = FontWeight.Light)
                if (eightKModeActive && !eightKPreviewReady && cameraError == null) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = ScreenBrass)
                        Text("8K用Camera2を準備しています", color = Color.White, fontSize = 12.sp)
                    }
                }
                eightKStatusWarning?.let { warning ->
                    Text(
                        warning,
                        Modifier.align(Alignment.TopCenter).padding(top = 45.dp, start = 12.dp, end = 12.dp)
                            .clip(RoundedCornerShape(12.dp)).background(Color(0xEAC03B32)).padding(horizontal = 12.dp, vertical = 9.dp),
                        color = Color.White, fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Center,
                    )
                }
                cameraError?.let {
                    Text(it, Modifier.align(Alignment.TopCenter).padding(top = 112.dp, start = 16.dp, end = 16.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.52f)).padding(horizontal = 10.dp, vertical = 7.dp),
                        color = Color.White, fontSize = 10.sp, textAlign = TextAlign.Center)
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (provider == null && hasCameraPermission) {
                        CircularProgressIndicator(color = ScreenBrass)
                        Text("カメラを準備しています", color = ScreenMuted, fontSize = 13.sp)
                    } else if (!hasCameraPermission) {
                        Text("カメラへのアクセスが必要です", color = ScreenPaper, fontSize = 15.sp)
                        Button(onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("カメラを許可") }
                    } else Text(cameraError ?: "カメラを利用できません", color = ScreenMuted)
                }
            }
        }

        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
            CameraStatusBar(
                manualMode = manualMode && hardwareCapabilities.manualExposure && !dualCameraMode,
                isoValue = isoValue,
                exposureTimeNs = exposureTimeNs,
                exposureValue = exposureValue,
                selectedLook = selectedLook,
                recording = recordingActive,
                onTools = { toolsOpen = true },
            )
        }

        if (landscape) {
            Box(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                CameraThumbnail(
                    context, latestPhoto, latestVideo,
                    onClick = { if (logMode) onOpenVlog() else if (latestPhoto != null) openPhoto(context, latestPhoto) else if (latestVideo != null) openVideo(context, latestVideo) else openGallery(context) },
                    placeholderLabel = if (logMode) "2秒\n$setlogClipCount" else null,
                )
            }
            Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(112.dp).padding(8.dp)
                    .clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = 0.48f)).padding(vertical = 10.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CameraModeSelector(selectedCaptureMode, landscape = true, enabled = !recordingActive && !eightKModeActive && !eightKTransitioning, onSelect = onSelectCaptureMode)
                Spacer(Modifier.height(10.dp))
                CameraShutterButton(videoMode, recordingActive, shutterEnabled, onShutter)
                Spacer(Modifier.height(10.dp))
                CameraFlipButton(!recordingActive && !eightKModeActive && !eightKTransitioning, onClick = {
                    facing = if (facing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                    selectedPhysicalLensId = null
                    manualMode = false
                    manualFocusEnabled = false
                })
            }
        } else {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Color.Black.copy(alpha = 0.46f)).padding(top = 6.dp, bottom = 6.dp)
            ) {
                CameraModeSelector(selectedCaptureMode, landscape = false, enabled = !recordingActive && !eightKModeActive && !eightKTransitioning, onSelect = onSelectCaptureMode)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp).height(82.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CameraThumbnail(
                        context, latestPhoto, latestVideo,
                        onClick = { if (logMode) onOpenVlog() else if (latestPhoto != null) openPhoto(context, latestPhoto) else if (latestVideo != null) openVideo(context, latestVideo) else openGallery(context) },
                        placeholderLabel = if (logMode) "2秒\n$setlogClipCount" else null,
                    )
                    Spacer(Modifier.weight(1f))
                    CameraShutterButton(videoMode, recordingActive, shutterEnabled, onShutter)
                    Spacer(Modifier.weight(1f))
                    CameraFlipButton(!recordingActive && !eightKModeActive && !eightKTransitioning, onClick = {
                        facing = if (facing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                        selectedPhysicalLensId = null
                        manualMode = false
                        manualFocusEnabled = false
                    })
                }
            }
        }

        if (toolsOpen) {
            val toolsState = CameraToolsState(
                camera = camera, hardware = hardwareCapabilities, manualMode = manualMode, isoValue = isoValue,
                exposureTimeNs = exposureTimeNs, manualFocusEnabled = manualFocusEnabled, focusDistance = focusDistance,
                exposureRange = exposureRange, exposureStepEv = exposureStepEv, exposureValue = exposureValue,
                zoomValue = zoomValue, flashMode = flashMode, timerSeconds = timerSeconds, gridVisible = gridVisible,
                levelVisible = levelVisible, rawJpegEnabled = rawJpegEnabled, rawJpegSupported = rawJpegSupported,
                selectedFps = selectedFps, stabilizationEnabled = stabilizationEnabled, dualCameraMode = dualCameraMode,
                selectedPhysicalLensId = selectedPhysicalLensId, selectedLook = selectedLook, recordingActive = recordingActive || eightKTransitioning,
                latestPhoto = latestPhoto,
                eightKTrialAvailable = eightKTrialAvailable,
                eightKModeEnabled = eightKBetaEnabled,
                forceEightKTrial = forceEightKTrial,
                ignoreHighTemperatureAutoStop = ignoreThermalAutoStop,
                eightKCandidateLabel = eightKCandidate?.label,
            )
            val toolsActions = CameraToolsActions(
                onManualModeChange = { manualMode = it }, onIsoChange = { isoValue = it },
                onExposureTimeChange = { exposureTimeNs = it }, onManualFocusToggle = { manualFocusEnabled = !manualFocusEnabled },
                onFocusDistanceChange = { focusDistance = it },
                onExposureChange = { value -> exposureValue = value; if (!manualMode) camera?.cameraControl?.setExposureCompensationIndex((value / exposureStepEv).roundToInt()) },
                onZoomChange = { value -> zoomValue = value; camera?.cameraControl?.setZoomRatio(value) },
                onFlashChange = { onFlashModeChange(it) }, onTimerChange = { onTimerSecondsChange(it) },
                onGridToggle = { onGridVisibleChange(!gridVisible) }, onLevelToggle = { levelVisible = !levelVisible },
                onRawToggle = { rawJpegEnabled = !rawJpegEnabled }, onFpsChange = { selectedFps = it },
                onStabilizationToggle = { stabilizationEnabled = !stabilizationEnabled },
                onDualToggle = {
                    if (!dualCameraMode) { videoMode = true; logMode = false; selectedPhysicalLensId = null }
                    dualCameraMode = !dualCameraMode
                },
                onPhysicalLensChange = { selectedPhysicalLensId = it }, onLookChange = { onLookSelected(it) },
                onOpenVlog = { toolsOpen = false; onOpenVlog() },
                onOpenEditor = { toolsOpen = false; onOpenEditor(latestPhoto, selectedLook) },
                onOpenSettings = { toolsOpen = false; onOpenSettings() },
                onEightKToggle = toggleEightKMode,
                onForceEightKTrialChange = {
                    forceEightKTrial = it
                    experimentalPreferences.edit().putBoolean(PREF_FORCE_8K_TRIAL, it).apply()
                },
                onIgnoreHighTemperatureAutoStopChange = {
                    ignoreThermalAutoStop = it
                    experimentalPreferences.edit().putBoolean(PREF_IGNORE_THERMAL_AUTO_STOP, it).apply()
                },
            )
            CameraToolsSheet(toolsState, toolsActions) { toolsOpen = false }
        }
    }
}

private fun createVideoCapture(
    fps: Int,
    stabilization: Boolean,
    physicalCameraId: String?,
    recorder: Recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD)).build(),
    fpsRange: Range<Int>? = Range(fps, fps),
): VideoCapture<Recorder> {
    val builder = VideoCapture.Builder(recorder)
    fpsRange?.let { range -> runCatching { Camera2Interop.Extender(builder).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range) } }
    runCatching { Camera2Interop.Extender(builder).setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, if (stabilization) CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON else CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF) }
    physicalCameraId?.let { id -> Camera2Interop.Extender(builder).setPhysicalCameraId(id) }
    return builder.build()
}

private fun formatExposureTime(nanoseconds: Long): String {
    val seconds = nanoseconds / 1_000_000_000.0
    return if (seconds >= 1.0) "%.1fs".format(Locale.US, seconds) else "1/${(1.0 / seconds).roundToInt().coerceAtLeast(1)}s"
}

private fun beginVideoRecording(
    context: Context,
    capture: VideoCapture<Recorder>,
    enableAudio: Boolean,
    suffix: String,
    onStarted: () -> Unit,
    onFinished: (Uri?, String?) -> Unit,
): Recording {
    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "Yohaku_${timestamp}${suffix}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/YohakuCamera")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
    }
    val options = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        .setContentValues(values).build()
    var pending = capture.output.prepareRecording(context, options)
    if (enableAudio && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
        pending = pending.withAudioEnabled()
    }
    return pending.start(ContextCompat.getMainExecutor(context)) { event ->
        when (event) {
            is VideoRecordEvent.Start -> onStarted()
            is VideoRecordEvent.Finalize -> {
                val uri = event.outputResults.outputUri
                if (!event.hasError() && uri != Uri.EMPTY) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching {
                        context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                    }
                    onFinished(uri, null)
                } else {
                    if (uri != Uri.EMPTY) runCatching { context.contentResolver.delete(uri, null, null) }
                    onFinished(null, event.cause?.message ?: "録画確定エラー ${event.error}")
                }
            }
        }
    }
}

private fun nextFlashMode(mode: Int): Int = when (mode) {
    ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
    ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
    ImageCapture.FLASH_MODE_OFF -> FLASH_MODE_TORCH
    else -> ImageCapture.FLASH_MODE_AUTO
}

private fun flashLabel(mode: Int): String = when (mode) {
    ImageCapture.FLASH_MODE_AUTO -> "自動"
    ImageCapture.FLASH_MODE_ON -> "常時"
    ImageCapture.FLASH_MODE_OFF -> "切"
    else -> "ライト"
}

private fun nextTimer(seconds: Int): Int = when (seconds) { 0 -> 3; 3 -> 10; else -> 0 }

private fun PhotoLookPreset.label(): String = when (this) {
    PhotoLookPreset.NATURAL -> "ナチュラル"
    PhotoLookPreset.FILM_35MM -> "写ルンです風"
    PhotoLookPreset.CCD_Y2K -> "平成CCD"
    PhotoLookPreset.SOFT_KOREAN -> "淡色カフェ"
    PhotoLookPreset.CINEMATIC -> "シネマ"
    PhotoLookPreset.DREAMY -> "夢かわ"
    PhotoLookPreset.VHS -> "VHS"
    PhotoLookPreset.RANGEFINDER -> "レンジファインダー"
}

@Composable
private fun CameraToolbarButton(icon: String, title: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.height(50.dp).clip(RoundedCornerShape(11.dp)).clickable(onClick = onClick),
        color = Color(0xFF171815), shape = RoundedCornerShape(11.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(icon, color = ScreenBrass, fontSize = 17.sp, lineHeight = 19.sp)
            Text(if (value.isBlank()) title else "$title $value", color = ScreenPaper, fontSize = 8.sp, maxLines = 1)
        }
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clip(RoundedCornerShape(18.dp)).clickable(enabled = enabled, onClick = onClick),
        color = if (selected && enabled) ScreenBrass else ScreenPanel, shape = RoundedCornerShape(18.dp)
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            color = if (!enabled) ScreenMuted else if (selected) ScreenInk else ScreenPaper,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun ToolChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick),
        color = ScreenPanel,
        shape = RoundedCornerShape(20.dp)
    ) {
        Text(label, modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp), color = ScreenPaper, fontSize = 9.sp, letterSpacing = 0.5.sp, textAlign = TextAlign.Center)
    }
}

private fun openPhoto(context: Context, uri: Uri?) {
    if (uri == null) return openGallery(context)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "image/jpeg")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "写真を開く")) }
        .onFailure { Toast.makeText(context, "写真ビューアが見つかりません", Toast.LENGTH_SHORT).show() }
}

private fun openGallery(context: Context) {
    val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
    runCatching { context.startActivity(Intent.createChooser(intent, "ギャラリーを開く")) }
        .onFailure { Toast.makeText(context, "ギャラリーアプリが見つかりません", Toast.LENGTH_SHORT).show() }
}

private fun openVideo(context: Context, uri: Uri?) {
    if (uri == null) return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "video/mp4")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "動画を開く")) }
        .onFailure { Toast.makeText(context, "動画プレーヤーが見つかりません", Toast.LENGTH_SHORT).show() }
}

@Composable
private fun CameraSettingsScreen(
    flashMode: Int,
    onFlashModeChange: (Int) -> Unit,
    timerSeconds: Int,
    onTimerSecondsChange: (Int) -> Unit,
    gridVisible: Boolean,
    onGridVisibleChange: (Boolean) -> Unit,
    onOpenVlog: () -> Unit,
    onBack: () -> Unit,
    onOpenInfo: () -> Unit,
    onOpenLicenses: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(ScreenInk)
            .padding(WindowInsets.statusBars.asPaddingValues()).padding(WindowInsets.navigationBars.asPaddingValues())
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        ScreenHeader("カメラ設定", "レンジファインダー", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsSectionTitle("撮影")
            SettingsCard {
                SettingsEntry("セルフタイマー", "撮影前のカウントダウン時間") {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf(0, 3, 10).forEach { seconds ->
                            ModeChip(if (seconds == 0) "オフ" else "${seconds}秒", timerSeconds == seconds) { onTimerSecondsChange(seconds) }
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                SettingsEntry("フラッシュ", "写真のフラッシュ／連続ライト") {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf(ImageCapture.FLASH_MODE_AUTO, ImageCapture.FLASH_MODE_ON, ImageCapture.FLASH_MODE_OFF, FLASH_MODE_TORCH).forEach { mode ->
                            ModeChip(flashLabel(mode), flashMode == mode) { onFlashModeChange(mode) }
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                SettingsEntry("構図グリッド", "プレビューに三分割線を表示", trailing = if (gridVisible) "オン" else "オフ", onClick = { onGridVisibleChange(!gridVisible) })
            }
            SettingsCard {
                SettingsEntry("VLOG編集", "動画クリップの並べ替え・編集", trailing = "開く", onClick = onOpenVlog)
            }
            SettingsSectionTitle("アプリ")
            SettingsCard {
                SettingsEntry("アプリ情報・プライバシー", "利用機能とデータの扱いを確認", trailing = "›", onClick = onOpenInfo)
                HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                SettingsEntry("オープンソースライセンス", "NOTICEとライセンス全文を表示", trailing = "›", onClick = onOpenLicenses)
            }
            Text("設定はこの端末上でカメラ操作に使用されます。フラッシュの動作は端末・レンズにより異なる場合があります。", color = ScreenMuted, fontSize = 12.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun AppInfoScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(ScreenInk)
            .padding(WindowInsets.statusBars.asPaddingValues()).padding(WindowInsets.navigationBars.asPaddingValues())
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        ScreenHeader("アプリ情報", "余白 · レンジファインダー", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsCard {
                Text("余白", color = ScreenPaper, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Text("撮る前の時間も、写真の一部に。", color = ScreenBrass, fontSize = 13.sp)
                Text("撮影と、撮影後の写真編集を楽しむためのカメラアプリです。", color = ScreenMuted, fontSize = 13.sp, lineHeight = 19.sp)
            }
            SettingsSectionTitle("プライバシー概要")
            SettingsCard {
                Text("カメラ", color = ScreenPaper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("写真・動画の撮影とライブプレビューに使用します。", color = ScreenMuted, fontSize = 12.sp, lineHeight = 18.sp)
                HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                Text("マイク", color = ScreenPaper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("動画に音声を含める場合に、Androidの許可を確認します。許可されない場合は音声なしで録画します。", color = ScreenMuted, fontSize = 12.sp, lineHeight = 18.sp)
                HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                Text("写真・動画", color = ScreenPaper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("撮影したファイルは端末のメディア領域へ保存します。写真のフルルックは現像で適用し、ライブプレビュー／動画はCanvasによる軽い色味・粒子・CCD日付オーバーレイです。", color = ScreenMuted, fontSize = 12.sp, lineHeight = 18.sp)
            }
            SettingsCard {
                SettingsEntry("オープンソースライセンス", "利用ライブラリ・NOTICE・Apache License 2.0全文", trailing = "›", onClick = onOpenLicenses)
            }
            Text("バージョン ${BuildConfig.VERSION_NAME}  (${BuildConfig.VERSION_CODE})", color = ScreenMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ScreenHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = ScreenPaper, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = ScreenMuted, fontSize = 10.sp, letterSpacing = 0.8.sp)
        }
        ToolChip("戻る", onClick = onBack)
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(title, Modifier.padding(start = 3.dp, top = 4.dp), color = ScreenBrass, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = ScreenPanel, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun SettingsEntry(
    title: String,
    summary: String,
    trailing: String? = null,
    onClick: (() -> Unit)? = null,
    control: (@Composable () -> Unit)? = null
) {
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = ScreenPaper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            trailing?.let { Text(it, color = ScreenBrass, fontSize = 13.sp) }
        }
        Text(summary, color = ScreenMuted, fontSize = 11.sp, lineHeight = 16.sp)
        control?.invoke()
    }
}

private data class LicenseEntry(val name: String, val version: String, val attribution: String, val url: String)

@Composable
private fun OpenSourceLicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val apacheText = remember { context.resources.openRawResource(R.raw.apache_2_0).bufferedReader().use { it.readText() } }
    val noticeText = remember { context.resources.openRawResource(R.raw.third_party_notices).bufferedReader().use { it.readText() } }
    var selected by remember { mutableStateOf<LicenseEntry?>(null) }
    var showNotice by remember { mutableStateOf(false) }
    val entries = remember {
        listOf(
            LicenseEntry("AndroidX CameraX (camera-core / camera-camera2 / camera-lifecycle / camera-view / camera-video / camera-effects)", "1.5.2", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/androidx/releases/camera"),
            LicenseEntry("AndroidX Activity Compose", "1.10.0", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/androidx/releases/activity"),
            LicenseEntry("AndroidX Compose UI / Foundation / Material 3", "Compose BOM 2024.12.01", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/compose"),
            LicenseEntry("AndroidX Lifecycle Runtime KTX", "2.8.7", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/androidx/releases/lifecycle"),
            LicenseEntry("AndroidX Lifecycle Runtime Compose", "2.8.7", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/androidx/releases/lifecycle"),
            LicenseEntry("AndroidX ExifInterface", "1.4.2", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/androidx/releases/exifinterface"),
            LicenseEntry("AndroidX Media3 runtime (common / container / database / datasource / decoder / effect / exoplayer / extractor / inspector / muxer / transformer)", "1.9.0", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/androidx/releases/media3"),
            LicenseEntry("Kotlin standard library / Kotlin Gradle plugins", "2.0.21", "Copyright (c) JetBrains s.r.o. and Kotlin Programming Language contributors", "https://kotlinlang.org/license.html")
        )
    }
    Column(
        Modifier.fillMaxSize().background(ScreenInk).padding(WindowInsets.statusBars.asPaddingValues()).padding(WindowInsets.navigationBars.asPaddingValues()).padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (selected != null) "Apache License 2.0" else if (showNotice) "NOTICE" else "オープンソースライセンス", color = ScreenPaper, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            ToolChip("戻る", onClick = { if (selected != null) selected = null else if (showNotice) showNotice = false else onBack() })
        }
        Spacer(Modifier.height(12.dp))
        if (selected == null && !showNotice) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("第三者ソフトウェアの著作権表示とライセンスを記載しています。各項目を開くと、適用されるApache License 2.0の全文を確認できます。", color = ScreenMuted, fontSize = 13.sp, lineHeight = 19.sp)
                Surface(color = ScreenPanel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable { showNotice = true }) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("NOTICEファイル", color = ScreenPaper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("アプリおよび第三者ソフトウェアの著作権・帰属情報", color = ScreenMuted, fontSize = 11.sp)
                    }
                }
                entries.forEach { entry ->
                    Surface(color = ScreenPanel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable { selected = entry }) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(entry.name, color = ScreenPaper, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("${entry.version}  ·  Apache License 2.0", color = ScreenBrass, fontSize = 12.sp)
                            Text(entry.attribution, color = ScreenMuted, fontSize = 11.sp)
                            Text(entry.url, color = ScreenMuted, fontSize = 10.sp)
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                Text("撮影音について", color = ScreenPaper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("シャッター音を無効化・抑止する機能はありません。端末OSおよび地域仕様の撮影音制御を迂回しません。", color = ScreenMuted, fontSize = 12.sp, lineHeight = 18.sp)
            }
        } else if (showNotice) {
            Text(noticeText, Modifier.weight(1f).verticalScroll(rememberScrollState()), color = ScreenPaper, fontSize = 12.sp, lineHeight = 18.sp)
        } else {
            Text("${selected!!.name}\n${selected!!.version}\n${selected!!.attribution}", color = ScreenBrass, fontSize = 12.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(10.dp))
            Text(apacheText, Modifier.weight(1f).verticalScroll(rememberScrollState()), color = ScreenPaper, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}
