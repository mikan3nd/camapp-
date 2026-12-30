package jp.mikan3nd.yohaku

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider

/** A Camera2 capability snapshot. Missing capabilities deliberately remain unavailable. */
internal data class CameraHardwareCapabilities(
    val manualExposure: Boolean = false,
    val isoRange: Range<Int>? = null,
    val exposureTimeRangeNs: Range<Long>? = null,
    val manualFocus: Boolean = false,
    val minimumFocusDistance: Float = 0f,
    val videoFps: List<Int> = emptyList(),
    val videoStabilization: Boolean = false,
    val rawJpeg: Boolean = false,
    val physicalLenses: List<PhysicalLensOption> = emptyList(),
    val concurrentFrontBack: Boolean = false,
)

internal data class PhysicalLensOption(val id: String, val label: String)

/** Reads logical-camera or selected physical-sensor metadata without rebinding a session. */
internal fun readCameraHardwareCapabilities(
    context: Context,
    provider: ProcessCameraProvider,
    cameraInfo: CameraInfo,
    physicalCameraId: String? = null,
): CameraHardwareCapabilities = runCatching {
    val cameraId = Camera2CameraInfo.from(cameraInfo).cameraId
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    val logicalCharacteristics = manager.getCameraCharacteristics(cameraId)
    val activeCharacteristics = if (physicalCameraId != null && android.os.Build.VERSION.SDK_INT >= 28) {
        manager.getCameraCharacteristics(physicalCameraId)
    } else {
        logicalCharacteristics
    }
    fun <T> get(key: CameraCharacteristics.Key<T>): T? = activeCharacteristics.get(key)

    val capabilities = get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
    val manual = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
    val iso = if (manual) get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) else null
    val exposure = if (manual) get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) else null
    val focusDistance = get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
    val afModes = get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
    val fpsRanges = get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
    val stabilizationModes = get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: intArrayOf()
    val physicalIds = if (android.os.Build.VERSION.SDK_INT >= 28) logicalCharacteristics.physicalCameraIds else emptySet()
    val lenses = physicalIds.mapNotNull { id ->
        runCatching {
            val physical = manager.getCameraCharacteristics(id)
            val focalLength = physical.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
            val label = focalLength?.let { "${"%.1f".format(java.util.Locale.US, it)}mm" } ?: "物理レンズ ${id.takeLast(2)}"
            PhysicalLensOption(id, label)
        }.getOrNull()
    }.sortedBy { it.label }
    val concurrent = provider.availableConcurrentCameraInfos.any { combination ->
        combination.size >= 2 && combination.any { Camera2CameraInfo.from(it).cameraId == cameraId } &&
            combination.any {
                it.lensFacing == if (cameraInfo.lensFacing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            }
    }
    CameraHardwareCapabilities(
        manualExposure = manual && iso != null && exposure != null,
        isoRange = iso,
        exposureTimeRangeNs = exposure,
        manualFocus = focusDistance > 0f && afModes.contains(CaptureRequest.CONTROL_AF_MODE_OFF),
        minimumFocusDistance = focusDistance,
        videoFps = listOf(24, 30, 60).filter { requested -> fpsRanges.any { it.lower <= requested && it.upper >= requested } },
        videoStabilization = stabilizationModes.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON),
        rawJpeg = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW),
        physicalLenses = lenses,
        concurrentFrontBack = concurrent,
    )
}.getOrDefault(CameraHardwareCapabilities())

/** Builds the default facing selector. Physical sensor routing is set on CameraX outputs separately. */
internal fun cameraSelectorForFacing(facing: Int): CameraSelector = CameraSelector.Builder()
    .requireLensFacing(facing)
    .build()

/** Applies manual sensor controls to the active CameraX repeating stream, without session rebind. */
internal fun applyManualCameraControls(
    camera: Camera,
    enabled: Boolean,
    iso: Int,
    exposureTimeNs: Long,
    focusDistance: Float,
    manualFocus: Boolean,
) {
    runCatching {
        val builder = CaptureRequestOptions.Builder()
        if (enabled) {
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            builder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureTimeNs)
            if (manualFocus) {
                builder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                builder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focusDistance)
            }
        } else {
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(builder.build())
    }
}

internal fun supportedFpsRange(
    context: Context,
    provider: ProcessCameraProvider,
    facing: Int,
    fps: Int,
    physicalCameraId: String? = null,
): Range<Int>? = runCatching {
    val info = provider.getCameraInfo(cameraSelectorForFacing(facing))
    val characteristics = if (physicalCameraId != null && android.os.Build.VERSION.SDK_INT >= 28) {
        (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).getCameraCharacteristics(physicalCameraId)
    } else {
        val cameraId = Camera2CameraInfo.from(info).cameraId
        (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).getCameraCharacteristics(cameraId)
    }
    val ranges = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
    ranges.filter { it.lower <= fps && it.upper >= fps }.minByOrNull { it.upper - it.lower }
}.getOrNull()
