package jp.mikan3nd.yohaku

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.Surface
import android.view.View
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MeteringPointFactory
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBars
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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private val ScreenInk = Color(0xFF10110F)
private val ScreenPanel = Color(0xFF1A1B18)
private val ScreenPaper = Color(0xFFF3F0E8)
private val ScreenMuted = Color(0xFFAAA69D)
private val ScreenBrass = Color(0xFFDDBB80)

@Composable
fun YohakuCameraApp(provider: ProcessCameraProvider?) {
    var showingLicenses by remember { mutableStateOf(false) }
    if (showingLicenses) {
        OpenSourceLicensesScreen(onBack = { showingLicenses = false })
    } else {
        CameraHome(
            provider = provider,
            onOpenLicenses = { showingLicenses = true }
        )
    }
}

@Composable
private fun CameraHome(provider: ProcessCameraProvider?, onOpenLicenses: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var hasCameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var facing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var gridVisible by remember { mutableStateOf(true) }
    var timerSeconds by remember { mutableIntStateOf(0) }
    var exposureRange by remember { mutableStateOf(-2f..2f) }
    var hasExposureCompensation by remember { mutableStateOf(false) }
    var exposureValue by remember { mutableFloatStateOf(0f) }
    var zoomValue by remember { mutableFloatStateOf(1f) }
    var tiltDegrees by remember { mutableFloatStateOf(0f) }
    var focusMarker by remember { mutableStateOf<Offset?>(null) }
    var latestPhoto by remember { mutableStateOf<Uri?>(null) }
    var captureRequested by remember { mutableStateOf(false) }
    var captureBusy by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    var cameraError by remember { mutableStateOf<String?>(null) }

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

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
    }

    DisposableEffect(provider, previewView, lifecycleOwner, facing, flashMode, hasCameraPermission) {
        if (provider == null || !hasCameraPermission) {
            camera = null
            imageCapture = null
            onDispose { }
        } else {
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val stillCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setFlashMode(flashMode)
                .build()
            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.Builder().requireLensFacing(facing).build(),
                    preview,
                    stillCapture
                )
                imageCapture = stillCapture
                cameraError = null
                val compensation = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                if (compensation != null && compensation.upper > compensation.lower) {
                    exposureRange = compensation.lower.toFloat()..compensation.upper.toFloat()
                    exposureValue = 0f
                    hasExposureCompensation = true
                } else {
                    exposureRange = -2f..2f
                    exposureValue = 0f
                    hasExposureCompensation = false
                }
                zoomValue = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1f
            } catch (_: Exception) {
                camera = null
                imageCapture = null
                cameraError = "このカメラ構成は利用できません。別のレンズをお試しください。"
            }
            onDispose {
                runCatching { provider.unbind(preview, stillCapture) }
                camera = null
                imageCapture = null
            }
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

    LaunchedEffect(camera) {
        val current = camera ?: return@LaunchedEffect
        current.cameraInfo.zoomState.observe(lifecycleOwner) { state ->
            state?.let { zoomValue = it.zoomRatio }
        }
    }

    LaunchedEffect(captureRequested, imageCapture, timerSeconds) {
        if (!captureRequested) return@LaunchedEffect
        captureRequested = false
        val capture = imageCapture
        if (capture == null) {
            captureBusy = false
            Toast.makeText(context, "カメラを準備できませんでした", Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }
        for (remaining in timerSeconds downTo 1) {
            countdown = remaining
            delay(1_000)
        }
        countdown = 0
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
        try {
            capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val uri = output.savedUri
                    if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val visible = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                        runCatching { context.contentResolver.update(uri, visible, null, null) }
                    }
                    latestPhoto = uri
                    captureBusy = false
                    if (uri != null) Toast.makeText(context, "写真を保存しました", Toast.LENGTH_SHORT).show()
                }
                override fun onError(exception: ImageCaptureException) {
                    captureBusy = false
                    Toast.makeText(context, "撮影できませんでした: ${exception.message ?: "CameraX error"}", Toast.LENGTH_LONG).show()
                }
            })
        } catch (error: Exception) {
            captureBusy = false
            Toast.makeText(context, "撮影を開始できませんでした", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(ScreenInk)
            .padding(WindowInsets.statusBars.asPaddingValues())
            .padding(WindowInsets.navigationBars.asPaddingValues())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("余白", color = ScreenPaper, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Text("NO APP FILTERS  ·  MVP 1.0", color = ScreenMuted, fontSize = 9.sp, letterSpacing = 1.5.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolChip(label = when (flashMode) {
                    ImageCapture.FLASH_MODE_AUTO -> "FLASH A"
                    ImageCapture.FLASH_MODE_ON -> "FLASH ON"
                    else -> "FLASH OFF"
                }, onClick = {
                    flashMode = when (flashMode) {
                        ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                        ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                        else -> ImageCapture.FLASH_MODE_AUTO
                    }
                })
                ToolChip("設定 / OSS", onClick = onOpenLicenses)
            }
        }

        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ScreenPanel),
            contentAlignment = Alignment.Center
        ) {
            if (hasCameraPermission && provider != null && camera != null) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                Canvas(
                    Modifier.fillMaxSize()
                        .pointerInput(camera, previewView) {
                            detectTapGestures { point ->
                                focusMarker = point
                                val metering = previewView.meteringPointFactory.createPoint(point.x, point.y)
                                val action = FocusMeteringAction.Builder(metering)
                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                    .build()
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
                    rotate(tiltDegrees, pivot = Offset(size.width / 2f, size.height / 2f)) {
                        val centerY = size.height * 0.16f
                        drawLine(
                            color = if (kotlin.math.abs(tiltDegrees) < 1.2f) Color(0xFFB8D7A2) else ScreenBrass.copy(alpha = 0.9f),
                            start = Offset(size.width * 0.38f, centerY),
                            end = Offset(size.width * 0.62f, centerY),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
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
                Row(
                    Modifier.align(Alignment.TopStart).padding(12.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("●", color = Color(0xFFB8D7A2), fontSize = 9.sp)
                    Text("  NO APP FILTER", color = Color.White, fontSize = 10.sp, letterSpacing = 1.2.sp)
                }
                if (countdown > 0) {
                    Text("$countdown", color = Color.White, fontSize = 76.sp, fontWeight = FontWeight.Light)
                }
                cameraError?.let {
                    Text(it, Modifier.align(Alignment.BottomCenter).padding(16.dp), color = Color.White, textAlign = TextAlign.Center)
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (provider == null && hasCameraPermission) {
                        CircularProgressIndicator(color = ScreenBrass)
                        Text("カメラを準備しています", color = ScreenMuted, fontSize = 13.sp)
                    } else if (!hasCameraPermission) {
                        Text("カメラへのアクセスが必要です", color = ScreenPaper, fontSize = 15.sp)
                        Button(onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("カメラを許可")
                        }
                    } else {
                        Text(cameraError ?: "カメラを利用できません", color = ScreenMuted)
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("EV", color = ScreenMuted, fontSize = 10.sp, modifier = Modifier.size(width = 36.dp, height = 20.dp))
                Slider(
                    value = exposureValue.coerceIn(exposureRange.start, exposureRange.endInclusive),
                    onValueChange = { value ->
                        exposureValue = value
                        camera?.cameraControl?.setExposureCompensationIndex(value.roundToInt())
                    },
                    valueRange = exposureRange,
                    enabled = camera != null && hasExposureCompensation,
                    modifier = Modifier.weight(1f).height(32.dp)
                )
                Text("${if (exposureValue >= 0) "+" else ""}${"%.1f".format(Locale.US, exposureValue)}", color = ScreenPaper, fontSize = 11.sp, modifier = Modifier.size(width = 42.dp, height = 20.dp), textAlign = TextAlign.End)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("ZOOM", color = ScreenMuted, fontSize = 9.sp, modifier = Modifier.size(width = 36.dp, height = 20.dp))
                val zoomState = camera?.cameraInfo?.zoomState?.value
                val minZoom = zoomState?.minZoomRatio ?: 1f
                val deviceMaxZoom = zoomState?.maxZoomRatio ?: minZoom
                val hasZoom = zoomState != null && deviceMaxZoom > minZoom
                val maxZoom = if (hasZoom) deviceMaxZoom else minZoom + 0.01f
                Slider(
                    value = zoomValue.coerceIn(minZoom, maxZoom),
                    onValueChange = { value -> zoomValue = value; camera?.cameraControl?.setZoomRatio(value) },
                    valueRange = minZoom..maxZoom,
                    enabled = camera != null && hasZoom,
                    modifier = Modifier.weight(1f).height(32.dp)
                )
                Text("${"%.1f".format(Locale.US, zoomValue)}×", color = ScreenPaper, fontSize = 11.sp, modifier = Modifier.size(width = 42.dp, height = 20.dp), textAlign = TextAlign.End)
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 1.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                if (latestPhoto != null) {
                    AndroidView(
                        factory = { android.widget.ImageView(it).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP } },
                        update = { it.setImageURI(latestPhoto) },
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable { openPhoto(context, latestPhoto) }
                    )
                } else {
                    ToolChip("GALLERY", onClick = { openGallery(context) })
                }
            }
            ToolChip(if (timerSeconds == 0) "TIMER OFF" else "TIMER ${timerSeconds}s", onClick = {
                timerSeconds = when (timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 }
            })
            Surface(
                modifier = Modifier.size(76.dp).clickable(enabled = camera != null && !captureBusy) {
                    if (camera == null || captureBusy) return@clickable
                    captureBusy = true
                    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    ) {
                        storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else {
                        captureRequested = true
                    }
                },
                shape = CircleShape,
                color = ScreenBrass,
                border = androidx.compose.foundation.BorderStroke(4.dp, Color.White.copy(alpha = 0.82f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (captureBusy) CircularProgressIndicator(Modifier.size(27.dp), color = ScreenInk, strokeWidth = 2.dp)
                    else Box(Modifier.size(14.dp).clip(CircleShape).background(ScreenInk))
                }
            }
            ToolChip(if (gridVisible) "GRID ON" else "GRID OFF", onClick = { gridVisible = !gridVisible })
            ToolChip(if (facing == CameraSelector.LENS_FACING_BACK) "FRONT" else "REAR", onClick = {
                facing = if (facing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            })
        }
    }
}

@Composable
private fun ToolChip(label: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick),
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
            LicenseEntry("AndroidX CameraX (camera-core / camera-camera2 / camera-lifecycle / camera-view)", "1.4.1", "Copyright (c) The Android Open Source Project", "https://developer.android.com/media/camera/camerax"),
            LicenseEntry("AndroidX Activity Compose", "1.10.0", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/androidx/releases/activity"),
            LicenseEntry("AndroidX Compose UI / Foundation / Material 3", "Compose BOM 2024.12.01", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/compose"),
            LicenseEntry("AndroidX Lifecycle Runtime KTX", "2.8.7", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/androidx/releases/lifecycle"),
            LicenseEntry("AndroidX Lifecycle Runtime Compose", "2.8.7", "Copyright (c) The Android Open Source Project", "https://developer.android.com/jetpack/androidx/releases/lifecycle"),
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
