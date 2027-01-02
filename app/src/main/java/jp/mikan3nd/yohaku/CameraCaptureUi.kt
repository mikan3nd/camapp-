package jp.mikan3nd.yohaku

import android.content.Context
import android.net.Uri
import android.util.Range
import android.widget.ImageView
import androidx.camera.core.Camera
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

internal enum class CameraCaptureMode { PHOTO, VIDEO, LOG }

internal data class CameraToolsState(
    val camera: Camera?,
    val hardware: CameraHardwareCapabilities,
    val manualMode: Boolean,
    val isoValue: Int,
    val exposureTimeNs: Long,
    val manualFocusEnabled: Boolean,
    val focusDistance: Float,
    val exposureRange: ClosedFloatingPointRange<Float>,
    val exposureStepEv: Float,
    val exposureValue: Float,
    val zoomValue: Float,
    val flashMode: Int,
    val timerSeconds: Int,
    val gridVisible: Boolean,
    val levelVisible: Boolean,
    val rawJpegEnabled: Boolean,
    val rawJpegSupported: Boolean,
    val selectedFps: Int,
    val stabilizationEnabled: Boolean,
    val dualCameraMode: Boolean,
    val selectedPhysicalLensId: String?,
    val selectedLook: PhotoLookPreset,
    val recordingActive: Boolean,
    val latestPhoto: Uri?,
    val eightKTrialAvailable: Boolean,
    val eightKModeEnabled: Boolean,
    val forceEightKTrial: Boolean,
    val ignoreHighTemperatureAutoStop: Boolean,
    val eightKCandidateLabel: String?,
)

internal data class CameraToolsActions(
    val onManualModeChange: (Boolean) -> Unit,
    val onIsoChange: (Int) -> Unit,
    val onExposureTimeChange: (Long) -> Unit,
    val onManualFocusToggle: () -> Unit,
    val onFocusDistanceChange: (Float) -> Unit,
    val onExposureChange: (Float) -> Unit,
    val onZoomChange: (Float) -> Unit,
    val onFlashChange: (Int) -> Unit,
    val onTimerChange: (Int) -> Unit,
    val onGridToggle: () -> Unit,
    val onLevelToggle: () -> Unit,
    val onRawToggle: () -> Unit,
    val onFpsChange: (Int) -> Unit,
    val onStabilizationToggle: () -> Unit,
    val onDualToggle: () -> Unit,
    val onPhysicalLensChange: (String?) -> Unit,
    val onLookChange: (PhotoLookPreset) -> Unit,
    val onOpenVlog: () -> Unit,
    val onOpenEditor: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onEightKToggle: () -> Unit,
    val onForceEightKTrialChange: (Boolean) -> Unit,
    val onIgnoreHighTemperatureAutoStopChange: (Boolean) -> Unit,
)

@Composable
internal fun CameraStatusBar(
    manualMode: Boolean,
    isoValue: Int,
    exposureTimeNs: Long,
    exposureValue: Float,
    selectedLook: PhotoLookPreset,
    recording: Boolean,
    onTools: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
            .clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = 0.48f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(if (recording) "● REC" else "余白", color = if (recording) Color(0xFFFF5B55) else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        StatusValue("SS", if (manualMode) formatExposureTime(exposureTimeNs) else "AUTO")
        StatusValue("ISO", if (manualMode) isoValue.toString() else "AUTO")
        StatusValue("EV", "${if (exposureValue >= 0f) "+" else ""}${"%.1f".format(Locale.US, exposureValue)}")
        Spacer(Modifier.weight(1f))
        Text(selectedLook.cameraUiLabel(), color = Color.White.copy(alpha = 0.82f), fontSize = 9.sp, maxLines = 1)
        Surface(
            Modifier.clip(CircleShape).clickable(onClick = onTools),
            color = Color.White.copy(alpha = 0.14f), shape = CircleShape,
        ) {
            Text("☷  ツール", Modifier.padding(horizontal = 12.dp, vertical = 7.dp), color = Color.White, fontSize = 11.sp)
        }
    }
}

@Composable
private fun StatusValue(label: String, value: String) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 7.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White.copy(alpha = 0.60f), fontSize = 8.sp)
        Text(value, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
internal fun CameraModeSelector(
    selected: CameraCaptureMode,
    landscape: Boolean,
    enabled: Boolean,
    onSelect: (CameraCaptureMode) -> Unit,
) {
    val modes = listOf(CameraCaptureMode.VIDEO to "ビデオ", CameraCaptureMode.PHOTO to "写真", CameraCaptureMode.LOG to "2秒VLOG")
    if (landscape) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            modes.forEach { (mode, label) -> ModePill(label, selected == mode, enabled, vertical = true) { onSelect(mode) } }
        }
    } else {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            modes.forEach { (mode, label) -> ModePill(label, selected == mode, enabled) { onSelect(mode) } }
        }
    }
}

@Composable
private fun ModePill(label: String, selected: Boolean, enabled: Boolean, vertical: Boolean = false, onClick: () -> Unit) {
    val displayedLabel = label
    val pillShape = if (vertical) RoundedCornerShape(14.dp) else RoundedCornerShape(18.dp)
    Surface(
        Modifier.then(if (vertical) Modifier.fillMaxWidth().height(30.dp) else Modifier.padding(horizontal = 3.dp))
            .clip(pillShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
                stateDescription = if (selected) "選択中" else "未選択"
            }
            .clickable(enabled = enabled, onClick = onClick),
        color = if (selected) Color.White.copy(alpha = 0.22f) else Color.Transparent,
        shape = pillShape,
    ) {
        Text(
            displayedLabel,
            Modifier.padding(horizontal = if (vertical) 5.dp else 12.dp, vertical = if (vertical) 0.dp else 8.dp),
            color = if (!enabled) Color.White.copy(alpha = 0.4f) else Color.White,
            fontSize = if (vertical) 9.sp else 11.sp,
            lineHeight = if (vertical) 12.sp else 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
internal fun CameraThumbnail(
    context: Context,
    latestPhoto: Uri?,
    latestVideo: Uri?,
    onClick: () -> Unit,
    placeholderLabel: String? = null,
) {
    Box(
        Modifier.size(50.dp).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.18f))
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = when {
                    latestPhoto != null -> "最新の写真を開く"
                    latestVideo != null -> "最新の動画を開く"
                    placeholderLabel != null -> "2秒VLOG編集を開く"
                    else -> "ギャラリーを開く"
                }
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (latestPhoto != null) {
            AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                update = { it.setImageURI(latestPhoto) },
                modifier = Modifier.size(50.dp).clip(CircleShape),
            )
        } else {
            Text(placeholderLabel ?: if (latestVideo != null) "▶" else "▧", color = Color.White, fontSize = if (placeholderLabel != null) 9.sp else 19.sp, textAlign = TextAlign.Center, lineHeight = 11.sp)
        }
    }
}

@Composable
internal fun CameraShutterButton(videoMode: Boolean, recording: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val buttonSize = 72.dp
    Surface(
        Modifier.size(buttonSize).semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = if (videoMode) "動画録画" else "写真を撮影"
            stateDescription = if (recording) "録画中。タップして停止" else if (videoMode) "タップして録画開始" else "タップして写真撮影"
        }.clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.18f),
        border = BorderStroke(4.dp, Color.White),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(if (videoMode && recording) 21.dp else if (videoMode) 20.dp else 58.dp)
                    .clip(if (videoMode && recording) RoundedCornerShape(7.dp) else CircleShape)
                    .background(if (videoMode) Color(0xFFE43D36) else Color.White)
            )
        }
    }
}

@Composable
internal fun CameraFlipButton(enabled: Boolean, onClick: () -> Unit, size: androidx.compose.ui.unit.Dp = 44.dp) {
    Surface(
        Modifier.size(size).semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = "前面カメラと背面カメラを切り替える"
        }.clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        color = Color.Black.copy(alpha = 0.42f), shape = CircleShape,
    ) {
        Box(contentAlignment = Alignment.Center) { Text("↻", color = Color.White, fontSize = 23.sp) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CameraToolsSheet(state: CameraToolsState, actions: CameraToolsActions, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val showEightKWarning = remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF191A18),
        contentColor = Color(0xFFF5F2EA),
        dragHandle = { Surface(Modifier.padding(top = 8.dp).size(width = 36.dp, height = 4.dp), color = Color.White.copy(alpha = 0.35f), shape = CircleShape) {} },
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("撮影ツール", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text("詳細設定はここにまとめています", color = Color.White.copy(alpha = 0.60f), fontSize = 10.sp)
                }
                ToolPill("閉じる", onClick = onDismiss)
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            ToolSection("露出・フォーカス") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolPill("Auto", !state.manualMode) { actions.onManualModeChange(false) }
                    ToolPill("Manual", state.manualMode, state.hardware.manualExposure && !state.recordingActive && !state.dualCameraMode) { actions.onManualModeChange(true) }
                    Text(if (state.dualCameraMode) "Dual中は手動操作停止" else if (state.hardware.manualExposure) "ISO / SS" else "Camera2手動露出非対応", color = MutedText, fontSize = 9.sp)
                }
                val isoRange = state.hardware.isoRange ?: Range(50, 3200)
                SliderRow("ISO", state.isoValue.toFloat().coerceIn(isoRange.lower.toFloat(), isoRange.upper.toFloat()), isoRange.lower.toFloat()..isoRange.upper.toFloat(), state.camera != null && state.manualMode && state.hardware.manualExposure && !state.recordingActive && !state.dualCameraMode, state.isoValue.toString()) { actions.onIsoChange(it.roundToInt()) }
                val shutterRange = state.hardware.exposureTimeRangeNs ?: Range(100_000L, 1_000_000_000L)
                val safeShutterUpper = shutterRange.upper.coerceAtLeast(shutterRange.lower + 1L)
                val shutterFraction = ((ln(state.exposureTimeNs.coerceIn(shutterRange.lower, safeShutterUpper).toDouble()) - ln(shutterRange.lower.toDouble())) / (ln(safeShutterUpper.toDouble()) - ln(shutterRange.lower.toDouble())).coerceAtLeast(0.0001)).toFloat().coerceIn(0f, 1f)
                SliderRow("SS", shutterFraction, 0f..1f, state.camera != null && state.manualMode && state.hardware.manualExposure && !state.recordingActive && !state.dualCameraMode, formatExposureTime(state.exposureTimeNs)) { fraction ->
                    actions.onExposureTimeChange(exp(ln(shutterRange.lower.toDouble()) + fraction * (ln(safeShutterUpper.toDouble()) - ln(shutterRange.lower.toDouble()))).toLong())
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolPill(if (state.manualFocusEnabled) "MF" else "AF", state.manualFocusEnabled, state.manualMode && state.hardware.manualFocus && !state.recordingActive && !state.dualCameraMode, actions.onManualFocusToggle)
                    Slider(
                        value = state.focusDistance.coerceIn(0f, state.hardware.minimumFocusDistance.coerceAtLeast(0.01f)),
                        onValueChange = actions.onFocusDistanceChange, valueRange = 0f..state.hardware.minimumFocusDistance.coerceAtLeast(0.01f),
                        enabled = state.camera != null && state.manualMode && state.manualFocusEnabled && state.hardware.manualFocus && !state.recordingActive && !state.dualCameraMode,
                        modifier = Modifier.weight(1f),
                    )
                    Text(if (state.hardware.manualFocus) "${"%.1f".format(Locale.US, state.focusDistance)}D" else "MF非対応", color = MutedText, fontSize = 9.sp)
                }
            }

            ToolSection("明るさ・ズーム") {
                SliderRow("EV", state.exposureValue.coerceIn(state.exposureRange.start, state.exposureRange.endInclusive), state.exposureRange, state.camera != null && !state.manualMode && !state.recordingActive && !state.dualCameraMode, "${if (state.exposureValue >= 0f) "+" else ""}${"%.1f".format(Locale.US, state.exposureValue)}") { actions.onExposureChange(it) }
                val zoom = state.camera?.cameraInfo?.zoomState?.value
                val minZoom = zoom?.minZoomRatio ?: 1f
                val maxZoom = (zoom?.maxZoomRatio ?: minZoom).coerceAtLeast(minZoom + 0.01f)
                SliderRow("ZOOM", state.zoomValue.coerceIn(minZoom, maxZoom), minZoom..maxZoom, zoom != null && maxZoom > minZoom + 0.01f, "${"%.1f".format(Locale.US, state.zoomValue)}×") { actions.onZoomChange(it) }
            }

            ToolSection("撮影補助") {
                ToolChipRow("フラッシュ", listOf(0 to "自動", 1 to "常時", 2 to "切", 3 to "ライト"), state.flashMode, !state.recordingActive, actions.onFlashChange)
                ToolChipRow("セルフタイマー", listOf(0 to "オフ", 3 to "3秒", 10 to "10秒"), state.timerSeconds, !state.recordingActive, actions.onTimerChange)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    ToolPill(if (state.gridVisible) "グリッド ON" else "グリッド OFF", state.gridVisible, onClick = actions.onGridToggle)
                    ToolPill(if (state.levelVisible) "水平器 ON" else "水平器 OFF", state.levelVisible, onClick = actions.onLevelToggle)
                }
            }

            ToolSection("レンズ・動画") {
                ToolChipRow("物理レンズ", listOf(null to "自動") + state.hardware.physicalLenses.map { it.id to it.label }, state.selectedPhysicalLensId, !state.recordingActive && !state.dualCameraMode && !state.eightKModeEnabled, actions.onPhysicalLensChange)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ToolPill(if (state.rawJpegEnabled) "RAW + JPEG" else "JPEG", state.rawJpegEnabled, !state.recordingActive && !state.dualCameraMode && !state.eightKModeEnabled && state.rawJpegSupported, actions.onRawToggle)
                    Text(if (state.rawJpegSupported) "対応カメラのみ" else "RAW非対応", color = MutedText, fontSize = 9.sp)
                }
                ToolChipRow("fps目安", listOf(24, 30, 60).map { it to "$it" }, state.selectedFps, !state.recordingActive && !state.dualCameraMode && !state.eightKModeEnabled && state.hardware.videoFps.isNotEmpty(), actions.onFpsChange, state.hardware.videoFps)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    ToolPill(if (state.stabilizationEnabled) "手ブレ補正 ON" else "手ブレ補正 OFF", state.stabilizationEnabled, !state.recordingActive && !state.dualCameraMode && !state.eightKModeEnabled && state.hardware.videoStabilization, actions.onStabilizationToggle)
                    ToolPill(if (state.hardware.concurrentFrontBack) "前後Dual" else "Dual非対応", state.dualCameraMode, !state.recordingActive && !state.eightKModeEnabled && state.hardware.concurrentFrontBack, actions.onDualToggle)
                }
                if (state.dualCameraMode) Text("前後カメラを別々のMP4で保存します（合成はしません）。録画・fps・画質は端末依存です。", color = MutedText, fontSize = 9.sp)
                Text("fps・Dual・RAWの利用可否は端末とレンズに依存します。", color = MutedText, fontSize = 9.sp)
            }

            ToolSection("8K動画β・実験的設定") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    ToolPill(
                        if (state.eightKModeEnabled) "8K β ON" else "8K βを試す",
                        selected = state.eightKModeEnabled,
                        enabled = !state.recordingActive && (state.eightKModeEnabled || state.eightKTrialAvailable),
                    ) {
                        if (state.eightKModeEnabled) actions.onEightKToggle() else showEightKWarning.value = true
                    }
                    Text(state.eightKCandidateLabel ?: "背面カメラ情報を取得できません", color = MutedText, fontSize = 9.sp)
                }
                Text(
                    if (state.eightKTrialAvailable) "40MP級以上のセンサー／出力または強制表示により試行できます。8K録画を保証する判定ではありません。"
                    else "8Kボタンは約40MP以上を検出するか、下の強制表示をONにすると試行可能になります。",
                    color = MutedText, fontSize = 9.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("40MP判定を無視して8K試行を表示", color = Color.White, fontSize = 10.sp)
                        Text("実験的オプション。開始時に実カメラ出力を試します。", color = MutedText, fontSize = 9.sp)
                    }
                    Switch(
                        checked = state.forceEightKTrial,
                        onCheckedChange = actions.onForceEightKTrialChange,
                        enabled = !state.recordingActive && !state.eightKModeEnabled,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("高温時の警告・自動停止を無視する（自己責任）", color = Color.White, fontSize = 10.sp)
                        Text("ONでも危険温度の警告は表示します。Androidの熱制御は無効化しません。", color = MutedText, fontSize = 9.sp)
                    }
                    Switch(
                        checked = state.ignoreHighTemperatureAutoStop,
                        onCheckedChange = actions.onIgnoreHighTemperatureAutoStopChange,
                        enabled = !state.recordingActive,
                    )
                }
            }

            ToolSection("ルック") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PhotoLookPreset.entries.forEach { look ->
                        ToolPill(look.cameraUiLabel(), state.selectedLook == look, onClick = { actions.onLookChange(look) })
                    }
                }
            }

            ToolSection("その他") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolPill("VLOG編集", enabled = !state.recordingActive && !state.eightKModeEnabled, onClick = actions.onOpenVlog)
                    ToolPill("写真を現像", enabled = !state.recordingActive && !state.eightKModeEnabled, onClick = actions.onOpenEditor)
                    ToolPill("詳細設定", enabled = !state.recordingActive && !state.eightKModeEnabled, onClick = actions.onOpenSettings)
                }
            }
        }
    }
    if (showEightKWarning.value) {
        AlertDialog(
            onDismissRequest = { showEightKWarning.value = false },
            title = { Text("8K動画βを試しますか？") },
            text = {
                Text(
                    "8Kの録画可否は端末・カメラ出力・エンコーダーに依存し、48MP級センサーでも開始失敗や録画中断、アプリ停止、端末の発熱・負荷増大が起こり得ます。\n\n" +
                        "電池温度42.0℃以上またはTHERMAL_STATUS_SEVEREで警告し、46.0℃以上またはTHERMAL_STATUS_CRITICAL以上では通常、ファイルを保存して自動停止します。実機で状態を確認し、異常な発熱時は使用を中止してください。"
                )
            },
            confirmButton = {
                TextButton(onClick = { showEightKWarning.value = false; actions.onEightKToggle() }) { Text("理解して試す") }
            },
            dismissButton = {
                TextButton(onClick = { showEightKWarning.value = false }) { Text("キャンセル") }
            },
        )
    }
}

@Composable
private fun ToolSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, color = BrassText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean, valueLabel: String, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, color = MutedText, fontSize = 10.sp, modifier = Modifier.width(42.dp))
        Slider(value = value, onValueChange = onChange, valueRange = range, enabled = enabled, modifier = Modifier.weight(1f))
        Text(valueLabel, color = Color.White, fontSize = 10.sp, modifier = Modifier.width(54.dp), textAlign = TextAlign.End, maxLines = 1)
    }
}

@Composable
private fun <T> ToolChipRow(title: String, values: List<Pair<T, String>>, selected: T, enabled: Boolean, onSelected: (T) -> Unit, allowed: List<T>? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = MutedText, fontSize = 10.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            values.forEach { (value, label) -> ToolPill(label, selected == value, enabled && (allowed == null || value in allowed)) { onSelected(value) } }
        }
    }
}

@Composable
private fun ToolPill(label: String, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        Modifier.clip(RoundedCornerShape(18.dp)).clickable(enabled = enabled, onClick = onClick),
        color = if (selected && enabled) BrassText.copy(alpha = 0.95f) else Color.White.copy(alpha = 0.09f),
        shape = RoundedCornerShape(18.dp),
    ) {
        Text(
            label, Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            color = if (!enabled) Color.White.copy(alpha = 0.35f) else if (selected) Color(0xFF151512) else Color.White,
            fontSize = 10.sp, maxLines = 1,
        )
    }
}

private fun formatExposureTime(nanoseconds: Long): String {
    val seconds = nanoseconds / 1_000_000_000.0
    return if (seconds >= 1.0) "%.1fs".format(Locale.US, seconds) else "1/${(1.0 / seconds).roundToInt().coerceAtLeast(1)}s"
}

private val BrassText = Color(0xFFDDBB80)
private val MutedText = Color(0xFFAAA69D)

private fun PhotoLookPreset.cameraUiLabel(): String = when (this) {
    PhotoLookPreset.NATURAL -> "ナチュラル"
    PhotoLookPreset.FILM_35MM -> "写ルンです風"
    PhotoLookPreset.CCD_Y2K -> "平成CCD"
    PhotoLookPreset.SOFT_KOREAN -> "淡色カフェ"
    PhotoLookPreset.CINEMATIC -> "シネマ"
    PhotoLookPreset.DREAMY -> "夢かわ"
    PhotoLookPreset.VHS -> "VHS"
    PhotoLookPreset.RANGEFINDER -> "レンジファインダー"
}
