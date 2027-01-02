package jp.mikan3nd.yohaku

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaRecorder
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

internal data class Camera2EightKCandidate(
    val logicalCameraId: String,
    val physicalCameraId: String?,
    val sensorMegapixels: Double,
    val maxOutputMegapixels: Double,
    val advertises8KMediaRecorder: Boolean,
) {
    val detectionMegapixels: Double get() = max(sensorMegapixels, maxOutputMegapixels)
    val qualifiesForTrial: Boolean get() = detectionMegapixels >= 40.0
    val label: String get() = "${"%.1f".format(Locale.US, detectionMegapixels)}MP 背面カメラ候補"
}

/** Reports the largest rear camera or physical rear sensor. 40MP is only a trial-UI heuristic. */
internal fun findCamera2EightKCandidate(context: Context): Camera2EightKCandidate? = runCatching {
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    val candidates = mutableListOf<Camera2EightKCandidate>()
    manager.cameraIdList.forEach { logicalId ->
        val logical = manager.getCameraCharacteristics(logicalId)
        if (logical.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) return@forEach
        fun addCandidate(characteristics: CameraCharacteristics, physicalId: String?) {
            val sensor = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            val sensorMp = sensor?.let { it.width.toDouble() * it.height / 1_000_000.0 } ?: 0.0
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val jpegMp = runCatching {
                map?.getOutputSizes(ImageFormat.JPEG)?.maxOfOrNull { it.width.toDouble() * it.height / 1_000_000.0 } ?: 0.0
            }.getOrDefault(0.0)
            val recorderSizes = runCatching { map?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty() }.getOrDefault(emptyList())
            val recorderMp = recorderSizes.maxOfOrNull { it.width.toDouble() * it.height / 1_000_000.0 } ?: 0.0
            val advertises8K = recorderSizes.any { it.width == EIGHT_K_WIDTH && it.height == EIGHT_K_HEIGHT }
            candidates += Camera2EightKCandidate(
                logicalCameraId = logicalId,
                physicalCameraId = physicalId,
                sensorMegapixels = sensorMp,
                maxOutputMegapixels = max(jpegMp, recorderMp),
                advertises8KMediaRecorder = advertises8K,
            )
        }
        addCandidate(logical, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            logical.physicalCameraIds.forEach { physicalId ->
                runCatching {
                    val physical = manager.getCameraCharacteristics(physicalId)
                    if (physical.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                        addCandidate(physical, physicalId)
                    }
                }
            }
        }
    }
    candidates.maxWithOrNull(compareBy<Camera2EightKCandidate> { it.detectionMegapixels }.thenBy { it.physicalCameraId != null })
}.getOrNull()

private const val EIGHT_K_WIDTH = 7680
private const val EIGHT_K_HEIGHT = 4320
private const val EIGHT_K_FPS = 24
private const val EIGHT_K_BITRATE = 80_000_000
private const val BATTERY_WARNING_C = 42.0f
private const val BATTERY_STOP_C = 46.0f

/** Camera2 is used only while this opt-in recorder is active; normal camera paths remain CameraX. */
internal class Camera2EightKRecorder(
    private val context: Context,
    private val candidate: Camera2EightKCandidate,
    private val onPreviewReady: (Boolean) -> Unit,
    private val onRecordingChanged: (Boolean) -> Unit,
    private val onRiskWarning: (String?) -> Unit,
    private val onVideoSaved: (Uri) -> Unit,
    private val onError: (String) -> Unit,
    private val onAutomaticStop: (String) -> Unit,
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val mainHandler = Handler(context.mainLooper)
    private var handlerThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewTexture: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var textureView: TextureView? = null
    private var recorder: MediaRecorder? = null
    private var outputUri: Uri? = null
    private var outputDescriptor: ParcelFileDescriptor? = null
    private var legacyOutputFile: File? = null
    @Volatile private var isRecording = false
    private var isStarting = false
    private var isClosing = false
    private var openAttempts = 0
    private var pendingCloseCompletion: (() -> Unit)? = null
    private var closeFallback: Runnable? = null
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private var batteryReceiver: BroadcastReceiver? = null
    @Volatile private var thermalStatus = 0
    @Volatile private var batteryTemperatureC: Float? = null
    @Volatile private var ignoreCriticalAutoStop = false
    private val criticalStopRequested = AtomicBoolean(false)

    private val cameraExecutor = Executor { command -> cameraHandler?.post(command) }

    fun attach(view: TextureView) {
        textureView = view
        ensureCameraThread()
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                openCamera()
            }
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                cameraHandler?.post {
                    stopRecordingInternal(null, reopenPreview = false) {
                        closeCameraSession()
                        cameraDevice?.close()
                        cameraDevice = null
                        previewTexture = null
                        previewSurface?.release()
                        previewSurface = null
                        emitPreviewReady(false)
                    }
                }
                return true
            }
        }
        if (view.isAvailable) openCamera()
    }

    fun startRecording(enableAudio: Boolean, ignoreAutoStop: Boolean) {
        cameraHandler?.post {
            if (isClosing || isRecording || isStarting) return@post
            if (cameraDevice == null || previewSurface == null) {
                reportError("Camera2のプレビューを準備できません")
                return@post
            }
            isStarting = true
            startRecordingInternal(enableAudio, ignoreAutoStop)
        } ?: reportError("Camera2の録画スレッドを準備できません")
    }

    fun stopRecording() {
        cameraHandler?.post { stopRecordingInternal(null) }
    }

    private fun stopRecording(autoStopReason: String) {
        cameraHandler?.post { stopRecordingInternal(autoStopReason) }
    }

    /** Releases Camera2 first; callers can rebind CameraX only after this completion callback. */
    fun close(onClosed: () -> Unit = {}) {
        val handler = cameraHandler
        if (handler == null) {
            mainExecutor.execute(onClosed)
            return
        }
        handler.post {
            if (isClosing) {
                pendingCloseCompletion = onClosed
                return@post
            }
            isClosing = true
            pendingCloseCompletion = onClosed
            stopRecordingInternal(null, reopenPreview = false) {
                closeCameraSession()
                val device = cameraDevice
                cameraDevice = null
                previewTexture = null
                previewSurface?.release()
                previewSurface = null
                if (device == null) {
                    finishClose()
                } else {
                    device.close()
                    val fallback = Runnable { finishClose() }
                    closeFallback = fallback
                    mainHandler.postDelayed(fallback, 1_500)
                }
            }
        }
    }

    private fun ensureCameraThread() {
        if (cameraHandler != null) return
        val thread = HandlerThread("Yohaku-Camera2-8K").apply { start() }
        handlerThread = thread
        cameraHandler = Handler(thread.looper)
    }

    private fun openCamera() {
        val handler = cameraHandler ?: return
        val view = textureView ?: return
        if (!view.isAvailable || isClosing || cameraDevice != null || openAttempts >= 4) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            reportError("Camera2を開くにはカメラ権限が必要です")
            return
        }
        openAttempts++
        try {
            cameraManager.openCamera(candidate.logicalCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (isClosing) {
                        camera.close()
                        return
                    }
                    cameraDevice = camera
                    openAttempts = 0
                    startPreviewSession()
                }
                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                    emitPreviewReady(false)
                    reportError("8K用Camera2接続が切断されました。8K βをオフにしてCameraXへ戻してください")
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                    emitPreviewReady(false)
                    if (isClosing) finishClose() else reportError("8K用Camera2を開けませんでした（code=$error）。端末が録画出力に対応しない可能性があります")
                }
                override fun onClosed(camera: CameraDevice) {
                    if (isClosing) finishClose()
                }
            }, handler)
        } catch (error: CameraAccessException) {
            if (error.reason == CameraAccessException.CAMERA_IN_USE || error.reason == CameraAccessException.MAX_CAMERAS_IN_USE) {
                if (openAttempts < 4) handler.postDelayed({ openCamera() }, 350)
                else reportError("CameraXからCamera2へ切り替えられませんでした。8K βをオフにして再試行してください")
            } else reportError("8K用Camera2を開けませんでした: ${error.message ?: "CameraAccessException"}")
        } catch (error: Exception) {
            reportError("8K用Camera2を開けませんでした: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun outputMap(): android.hardware.camera2.params.StreamConfigurationMap? {
        val id = candidate.physicalCameraId ?: candidate.logicalCameraId
        return runCatching { cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) }.getOrNull()
    }

    private fun makePreviewSurface(): Surface? {
        val view = textureView ?: return null
        val texture = view.surfaceTexture ?: return null
        val map = outputMap()
        val sizes = runCatching { map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty() }.getOrDefault(emptyList())
        val previewSize = sizes.filter { it.width <= 1920 && it.height <= 1080 }
            .maxByOrNull { it.width.toLong() * it.height }
            ?: sizes.minByOrNull { it.width.toLong() * it.height }
            ?: Size(1280, 720)
        texture.setDefaultBufferSize(previewSize.width, previewSize.height)
        previewTexture = texture
        return Surface(texture).also { previewSurface = it }
    }

    private fun startPreviewSession() {
        val device = cameraDevice ?: return
        val preview = previewSurface ?: makePreviewSurface() ?: run {
            reportError("8Kプレビュー面を作成できません")
            return
        }
        closeCameraSession()
        createSession(listOf(preview), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (isClosing) {
                    session.close()
                    return
                }
                captureSession = session
                try {
                    val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(preview)
                        set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    }.build()
                    session.setRepeatingRequest(request, null, cameraHandler)
                    emitPreviewReady(true)
                } catch (error: Exception) {
                    emitPreviewReady(false)
                    reportError("8Kプレビューを開始できません: ${error.message ?: "Camera2 error"}")
                }
            }
            override fun onConfigureFailed(session: CameraCaptureSession) {
                session.close()
                emitPreviewReady(false)
                reportError("8Kプレビュー構成に失敗しました")
            }
        })
    }

    private fun startRecordingInternal(enableAudio: Boolean, ignoreAutoStop: Boolean) {
        var pendingUri: Uri? = null
        var descriptor: ParcelFileDescriptor? = null
        var mediaRecorder: MediaRecorder? = null
        try {
            val output = createPendingOutput()
            pendingUri = output.first
            descriptor = output.second
            val characteristics = cameraManager.getCameraCharacteristics(candidate.logicalCameraId)
            val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            val rotation = textureView?.display?.rotation ?: Surface.ROTATION_0
            val degrees = when (rotation) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
            val orientationHint = (sensorOrientation - degrees + 360) % 360
            val recorder = MediaRecorder()
            mediaRecorder = recorder
            if (enableAudio && ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            }
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            if (enableAudio && ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioEncodingBitRate(128_000)
                recorder.setAudioSamplingRate(48_000)
            }
            recorder.setVideoEncoder(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) MediaRecorder.VideoEncoder.HEVC else MediaRecorder.VideoEncoder.H264)
            recorder.setVideoSize(EIGHT_K_WIDTH, EIGHT_K_HEIGHT)
            recorder.setVideoFrameRate(EIGHT_K_FPS)
            recorder.setVideoEncodingBitRate(EIGHT_K_BITRATE)
            recorder.setOrientationHint(orientationHint)
            recorder.setOutputFile(descriptor.fileDescriptor)
            recorder.prepare()
            val recorderSurface = recorder.surface
            val preview = previewSurface ?: throw IllegalStateException("プレビューSurfaceがありません")
            this.outputUri = pendingUri
            this.outputDescriptor = descriptor
            this.legacyOutputFile = output.third
            this.recorder = recorder
            this.ignoreCriticalAutoStop = ignoreAutoStop
            criticalStopRequested.set(false)
            closeCameraSession()
            val device = cameraDevice ?: throw IllegalStateException("Camera2が切断されました")
            createSession(listOf(preview, recorderSurface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (isClosing || !isStarting) {
                        session.close()
                        if (this@Camera2EightKRecorder.recorder != null) failPendingRecording("画面を離れたため録画を開始しませんでした")
                        return
                    }
                    captureSession = session
                    try {
                        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                            addTarget(preview)
                            addTarget(recorderSurface)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                            chooseFpsRange()?.let { set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
                            set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                        }.build()
                        session.setRepeatingRequest(request, null, cameraHandler)
                        recorder.start()
                        isStarting = false
                        isRecording = true
                        emitRecordingChanged(true)
                        startThermalMonitoring(ignoreAutoStop)
                    } catch (error: Exception) {
                        failPendingRecording("8K録画を開始できませんでした: ${error.message ?: error.javaClass.simpleName}")
                        if (!isClosing) startPreviewSession()
                    }
                }
                override fun onConfigureFailed(session: CameraCaptureSession) {
                    session.close()
                    if (this@Camera2EightKRecorder.recorder != null) failPendingRecording("この端末のCamera2は8K録画セッションに対応していません。ファイルは保存されませんでした")
                    if (!isClosing) startPreviewSession()
                }
            })
        } catch (error: Exception) {
            isStarting = false
            runCatching { mediaRecorder?.release() }
            runCatching { descriptor?.close() }
            pendingUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            outputUri = null
            outputDescriptor = null
            legacyOutputFile?.delete()
            legacyOutputFile = null
            recorder = null
            reportError("8K録画の準備に失敗しました。8K出力またはエンコーダー非対応の可能性があります: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    /** Returns a pending MediaStore item and its writable descriptor; legacy Android needs WRITE_EXTERNAL_STORAGE. */
    private fun createPendingOutput(): Triple<Uri, ParcelFileDescriptor, File?> {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "Yohaku_8K_$timestamp.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/YohakuCamera")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        var legacyFile: File? = null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                throw SecurityException("Android 9以下では動画保存のストレージ権限が必要です")
            }
            val directory = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "YohakuCamera")
            if (!directory.exists() && !directory.mkdirs()) throw IllegalStateException("Movies/YohakuCameraを作成できません")
            legacyFile = File(directory, fileName)
            values.put(MediaStore.Video.Media.DATA, legacyFile.absolutePath)
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("MediaStoreの動画保存先を作成できません")
        val descriptor = try {
            context.contentResolver.openFileDescriptor(uri, "rw") ?: throw IllegalStateException("MediaStoreのファイルを開けません")
        } catch (error: Exception) {
            context.contentResolver.delete(uri, null, null)
            legacyFile?.delete()
            throw error
        }
        return Triple(uri, descriptor, legacyFile)
    }

    private fun chooseFpsRange(): Range<Int>? = runCatching {
        val c = cameraManager.getCameraCharacteristics(candidate.logicalCameraId)
        val ranges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
        ranges.filter { it.lower <= EIGHT_K_FPS && it.upper >= EIGHT_K_FPS }
            .minByOrNull { it.upper - it.lower }
    }.getOrNull()

    private fun createSession(surfaces: List<Surface>, callback: CameraCaptureSession.StateCallback) {
        val device = cameraDevice ?: throw IllegalStateException("Camera2 deviceがありません")
        val handler = cameraHandler ?: throw IllegalStateException("Camera2 handlerがありません")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val outputs = surfaces.map { surface ->
                OutputConfiguration(surface).apply {
                    candidate.physicalCameraId?.let { setPhysicalCameraId(it) }
                }
            }
            device.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, cameraExecutor, callback))
        } else {
            device.createCaptureSession(surfaces, callback, handler)
        }
    }

    private fun stopRecordingInternal(autoStopReason: String?, reopenPreview: Boolean = true, afterStop: () -> Unit = {}) {
        if (!isRecording && recorder == null) {
            isStarting = false
            afterStop()
            return
        }
        unregisterThermalMonitoring()
        val session = captureSession
        runCatching { session?.stopRepeating() }
        val activeRecorder = recorder
        val uri = outputUri
        var saved = false
        try {
            activeRecorder?.stop()
            val size = outputDescriptor?.statSize ?: -1L
            if (size >= 0L && size < 1024L) throw IllegalStateException("録画データが不完全です")
            if (uri != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                } else {
                    runCatching { context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.SIZE, size) }, null, null) }
                }
                saved = true
            }
        } catch (error: Exception) {
            uri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            legacyOutputFile?.delete()
            reportError("8K録画を正常保存できませんでした: ${error.message ?: "MediaRecorder error"}")
        } finally {
            runCatching { activeRecorder?.reset() }
            runCatching { activeRecorder?.release() }
            runCatching { outputDescriptor?.close() }
            recorder = null
            outputDescriptor = null
            outputUri = null
            legacyOutputFile = null
            isRecording = false
            isStarting = false
            emitRecordingChanged(false)
            emitRiskWarning(null)
            captureSession?.close()
            captureSession = null
        }
        if (saved && uri != null) mainExecutor.execute { onVideoSaved(uri) }
        if (autoStopReason != null) mainExecutor.execute {
            onAutomaticStop(if (saved) "$autoStopReason 録画データを保存しました。" else "$autoStopReason 録画ファイルを保存できませんでした。")
        }
        if (reopenPreview && !isClosing && cameraDevice != null) startPreviewSession()
        afterStop()
    }

    private fun failPendingRecording(message: String) {
        unregisterThermalMonitoring()
        outputUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
        legacyOutputFile?.delete()
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        runCatching { outputDescriptor?.close() }
        recorder = null
        outputUri = null
        outputDescriptor = null
        legacyOutputFile = null
        isRecording = false
        isStarting = false
        emitRecordingChanged(false)
        emitRiskWarning(null)
        reportError(message)
    }

    private fun startThermalMonitoring(ignoreAutoStop: Boolean) {
        unregisterThermalMonitoring()
        ignoreCriticalAutoStop = ignoreAutoStop
        thermalStatus = 0
        batteryTemperatureC = null
        criticalStopRequested.set(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val listener = PowerManager.OnThermalStatusChangedListener { status ->
                thermalStatus = status
                refreshThermalWarning()
            }
            thermalListener = listener
            runCatching { powerManager.addThermalStatusListener(mainExecutor, listener) }
            thermalStatus = runCatching { powerManager.currentThermalStatus }.getOrDefault(0)
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        updateBatteryTemperature(context.registerReceiver(null, filter))
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                updateBatteryTemperature(intent)
                refreshThermalWarning()
            }
        }
        batteryReceiver = receiver
        runCatching { ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }
        refreshThermalWarning()
    }

    private fun updateBatteryTemperature(intent: Intent?) {
        if (intent == null || !intent.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) {
            batteryTemperatureC = null
            return
        }
        val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        batteryTemperatureC = if (tenths in 1..2_000) tenths / 10.0f else null
    }

    private fun refreshThermalWarning() {
        val temperature = batteryTemperatureC
        val severe = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        val criticalStatus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalStatus >= PowerManager.THERMAL_STATUS_CRITICAL
        val batteryWarning = temperature != null && temperature >= BATTERY_WARNING_C
        val batteryCritical = temperature != null && temperature >= BATTERY_STOP_C
        val critical = criticalStatus || batteryCritical
        val warning = when {
            critical && ignoreCriticalAutoStop -> "危険な高温です${temperature?.let { "（電池 ${"%.1f".format(Locale.US, it)}℃）" } ?: ""}。自己責任設定により自動停止は無効ですが、警告は継続します。直ちに停止してください。"
            critical -> "危険な高温です${temperature?.let { "（電池 ${"%.1f".format(Locale.US, it)}℃）" } ?: ""}。録画を安全に停止しています。"
            batteryWarning || severe -> "高温注意${temperature?.let { "（電池 ${"%.1f".format(Locale.US, it)}℃）" } ?: ""}。端末負荷・録画失敗・アプリ停止の可能性があります。"
            else -> null
        }
        emitRiskWarning(warning)
        if (isRecording && critical && !ignoreCriticalAutoStop && criticalStopRequested.compareAndSet(false, true)) {
            val reason = if (batteryCritical) "バッテリー温度が46.0℃以上になったため" else "Androidの温度状態がCRITICAL以上になったため"
            stopRecording(reason)
        }
    }

    private fun unregisterThermalMonitoring() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            thermalListener?.let { listener ->
                val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                runCatching { powerManager.removeThermalStatusListener(listener) }
            }
        }
        thermalListener = null
        batteryReceiver?.let { receiver -> runCatching { context.unregisterReceiver(receiver) } }
        batteryReceiver = null
        thermalStatus = 0
        batteryTemperatureC = null
    }

    private fun closeCameraSession() {
        runCatching { captureSession?.stopRepeating() }
        runCatching { captureSession?.abortCaptures() }
        runCatching { captureSession?.close() }
        captureSession = null
    }

    private fun reportError(message: String) {
        mainExecutor.execute { onError(message) }
    }

    private fun emitPreviewReady(ready: Boolean) {
        mainExecutor.execute { onPreviewReady(ready) }
    }

    private fun emitRecordingChanged(recording: Boolean) {
        mainExecutor.execute { onRecordingChanged(recording) }
    }

    private fun emitRiskWarning(message: String?) {
        mainExecutor.execute { onRiskWarning(message) }
    }

    private fun finishClose() {
        val completion = pendingCloseCompletion ?: return
        pendingCloseCompletion = null
        closeFallback?.let { mainHandler.removeCallbacks(it) }
        closeFallback = null
        emitPreviewReady(false)
        handlerThread?.quitSafely()
        handlerThread = null
        cameraHandler = null
        mainExecutor.execute(completion)
    }
}
