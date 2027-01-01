package jp.mikan3nd.yohaku

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToLong

private val VlogInk = Color(0xFF10110F)
private val VlogPanel = Color(0xFF1A1B18)
private val VlogPaper = Color(0xFFF3F0E8)
private val VlogMuted = Color(0xFFAAA69D)
private val VlogBrass = Color(0xFFDDBB80)

private data class VlogClip(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val audioSignature: String? = null,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = durationMs,
    val capturedAtMillis: Long = System.currentTimeMillis(),
    val caption: String = "",
    val privateLogId: String? = null,
)

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
fun VlogEditorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var clips by remember { mutableStateOf(emptyList<VlogClip>()) }
    var selectedDayMillis by remember { mutableStateOf(startOfLocalDay(System.currentTimeMillis())) }
    var title by remember { mutableStateOf("今日の記録") }
    var dateLine by remember { mutableStateOf(java.text.SimpleDateFormat("yyyy.MM.dd", Locale.getDefault()).format(java.util.Date())) }
    var busy by remember { mutableStateOf(false) }
    var cancelRequested by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("撮影した2秒VLOGを読み込んでいます…") }
    var activeTransformer by remember { mutableStateOf<Transformer?>(null) }

    LaunchedEffect(context, selectedDayMillis) {
        val saved = withContext(Dispatchers.IO) {
            SetlogClipRepository.list(context).filter { sameLocalDay(it.capturedAtMillis, selectedDayMillis) }
        }
        val loaded = withContext(Dispatchers.IO) {
            saved.mapNotNull { entry ->
                readClipInfo(context, Uri.fromFile(entry.file), entry.capturedAtMillis, entry.message, entry.id)
            }
        }
        clips = loaded
        dateLine = java.text.SimpleDateFormat("yyyy.MM.dd", Locale.getDefault()).format(Date(selectedDayMillis))
        status = if (loaded.isEmpty()) "2秒VLOGを撮影すると、ここに時刻順で追加されます" else "${loaded.size}本の2秒VLOGを時刻順に読み込みました。書き出しから外すこともできます"
    }

    LaunchedEffect(clips) {
        kotlinx.coroutines.delay(300)
        val messages = clips.mapNotNull { clip -> clip.privateLogId?.let { it to clip.caption } }.toMap()
        if (messages.isNotEmpty()) withContext(Dispatchers.IO) { SetlogClipRepository.updateMessages(context, messages) }
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { picked ->
        if (picked.isNotEmpty()) {
            val newUris = picked.filter { uri -> clips.none { it.uri == uri } }
            if (newUris.isEmpty()) {
                status = "選択済みの動画です"
            } else {
                busy = true
                scope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        newUris.mapNotNull { uri -> readClipInfo(context, uri) }
                    }
                    clips = (clips + loaded).sortedBy { it.capturedAtMillis }
                    status = if (loaded.isEmpty()) "選択した動画を読み込めませんでした" else "${loaded.size}本の動画を追加しました。順番と範囲を調整できます"
                    busy = false
                }
            }
        }
    }

    fun beginExport() {
        if (busy) return
        if (clips.isEmpty()) {
            status = "先に動画を追加してください"
            return
        }
        if (clips.any { it.trimEndMs <= it.trimStartMs }) {
            status = "各動画の終了位置は開始位置より後にしてください"
            return
        }
        val audioSignatures = clips.map { it.audioSignature }.distinct()
        if (audioSignatures.size > 1 || audioSignatures.contains("unknown")) {
            status = "音声形式（チャンネル数／サンプルレート）が異なる動画はまとめられない場合があります。音声形式を揃えてください"
            return
        }
        busy = true
        cancelRequested = false
        exportProgress = 0
        scope.launch {
            var outputUri: Uri? = null
            var tempFile: File? = null
            try {
                val outputSizeEstimate = withContext(Dispatchers.IO) { estimateOutputSize(context, clips) }
                val freeBytes = StatFs(context.cacheDir.absolutePath).availableBytes
                if (freeBytes < outputSizeEstimate + 48L * 1024 * 1024) {
                    error("空き容量が不足しています。動画の長さを減らすか、空き容量を確保してください")
                }
                tempFile = File(context.cacheDir, "vlog-${System.currentTimeMillis()}.mp4")
                withContext(Dispatchers.IO) {
                    SetlogClipRepository.updateMessages(context, clips.mapNotNull { clip -> clip.privateLogId?.let { it to clip.caption } }.toMap())
                }
                val composition = withContext(Dispatchers.IO) {
                    createComposition(clips, title, dateLine)
                }
                status = "動画を書き出しています…"
                val transformer = Transformer.Builder(context).build()
                activeTransformer = transformer
                awaitExport(transformer, composition, tempFile) { value -> exportProgress = value }
                if (cancelRequested) throw CancellationException("Export cancelled")
                status = "ギャラリーへ保存しています…"
                outputUri = withContext(Dispatchers.IO) { copyToMediaStore(context, tempFile, title) }
                status = "VLOGを書き出しました"
            } catch (cancelled: CancellationException) {
                status = "書き出しをキャンセルしました"
                throw cancelled
            } catch (error: Exception) {
                status = if (cancelRequested) "書き出しをキャンセルしました" else "書き出しに失敗しました: ${error.message ?: "動画形式または空き容量を確認してください"}"
                outputUri?.let { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
            } finally {
                activeTransformer = null
                tempFile?.delete()
                busy = false
            }
        }
    }

    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) beginExport() else status = "動画の保存にはストレージ権限が必要です"
    }

    Column(
        Modifier.fillMaxSize()
            .background(VlogInk)
            .padding(WindowInsets.statusBars.asPaddingValues())
            .padding(WindowInsets.navigationBars.asPaddingValues())
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("VLOG / setlog", color = VlogPaper, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                Text("2秒をためて、時刻順に1日のVLOGへ", color = VlogMuted, fontSize = 12.sp)
            }
            TextButton(
                enabled = !busy || activeTransformer != null,
                onClick = {
                    if (busy) activeTransformer?.let { cancelRequested = true; it.cancel() } else onBack()
                }
            ) {
                Text(if (busy && activeTransformer != null) "キャンセル" else if (busy) "処理中" else "戻る", color = VlogBrass)
            }
        }
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("タイトルと日付のプレビュー", color = VlogMuted, fontSize = 12.sp)
            VlogOverlayPreview(title = title, dateLine = dateLine)
            Text("出力は9:16の中央クロップです。横長動画は左右が切れる場合があります。音声付き素材の形式が異なる場合やHDR/SDRが混在する場合、書き出しに失敗することがあります。", color = VlogMuted, fontSize = 11.sp, lineHeight = 16.sp)
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(48) },
                label = { Text("VLOGタイトル") },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = dateLine,
                onValueChange = { dateLine = it.take(32) },
                label = { Text("日時表示") },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { selectedDayMillis = shiftLocalDay(selectedDayMillis, -1) }, enabled = !busy) {
                    Text("‹ 前の日", color = VlogBrass)
                }
                Text(java.text.SimpleDateFormat("yyyy年M月d日", Locale.getDefault()).format(Date(selectedDayMillis)), color = VlogPaper, fontWeight = FontWeight.Medium)
                TextButton(
                    onClick = { selectedDayMillis = shiftLocalDay(selectedDayMillis, 1) },
                    enabled = !busy && !sameLocalDay(selectedDayMillis, System.currentTimeMillis()),
                ) { Text("次の日 ›", color = VlogBrass) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("この日のクリップ (${clips.size})", color = VlogPaper, fontWeight = FontWeight.Medium)
                TextButton(onClick = { clips = clips.sortedBy { it.capturedAtMillis } }, enabled = !busy && clips.size > 1) {
                    Text("時刻順", color = VlogBrass)
                }
            }
            if (clips.isEmpty()) {
                Surface(color = VlogPanel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("撮影画面の「2秒VLOG」モードで、残したい瞬間に撮影してください。素材はこのアプリ内だけに保存され、ギャラリーには表示されません。", color = VlogMuted, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(16.dp))
                }
            }
            clips.forEachIndexed { index, clip ->
                ClipEditorCard(
                    clip = clip,
                    index = index,
                    editable = !busy,
                    onMove = { delta ->
                        val target = index + delta
                        if (target in clips.indices) clips = clips.toMutableList().also { list ->
                            val moving = list.removeAt(index)
                            list.add(target, moving)
                        }
                    },
                    onRemove = { clips = clips.filterIndexed { i, _ -> i != index } },
                    onCaptionChange = { value -> clips = clips.toMutableList().also { it[index] = clip.copy(caption = value.take(80)) } },
                    onTrimStart = { value ->
                        val end = clip.trimEndMs
                        clips = clips.toMutableList().also { it[index] = clip.copy(trimStartMs = value.coerceAtMost(end - 250)) }
                    },
                    onTrimEnd = { value ->
                        clips = clips.toMutableList().also { it[index] = clip.copy(trimEndMs = value.coerceAtLeast(clip.trimStartMs + 250)) }
                    }
                )
            }
            Button(
                onClick = { videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = VlogPanel, contentColor = VlogBrass),
                modifier = Modifier.fillMaxWidth()
            ) { Text("動画を追加（複数選択）") }
            Text(status, color = VlogMuted, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.height(10.dp))
        if (busy) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(progress = { exportProgress / 100f }, color = VlogBrass)
                Text(if (exportProgress > 0) "書き出し中 $exportProgress%" else status, color = VlogPaper, fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
        }
        Button(
            onClick = {
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                ) legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                else beginExport()
            },
            enabled = !busy && clips.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = VlogBrass, contentColor = VlogInk, disabledContainerColor = VlogPanel),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "書き出し中…" else "縦型VLOGを書き出す", fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun VlogOverlayPreview(title: String, dateLine: String) {
    Box(
        Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF34332F))
    ) {
        Column(
            Modifier.fillMaxWidth().background(Color(0xAA10110F)).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(title.ifBlank { "VLOG TITLE" }, color = VlogPaper, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(dateLine.ifBlank { "YYYY.MM.DD" }, color = VlogBrass, fontSize = 12.sp, letterSpacing = 1.sp)
        }
        Text("9:16  PREVIEW", color = Color(0xFFDDD8CE), fontSize = 10.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp))
    }
}

@Composable
private fun ClipEditorCard(
    clip: VlogClip,
    index: Int,
    editable: Boolean,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onCaptionChange: (String) -> Unit,
    onTrimStart: (Long) -> Unit,
    onTrimEnd: (Long) -> Unit
) {
    Surface(color = VlogPanel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}. ${clip.displayName}", color = VlogPaper, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(enabled = editable, onClick = { onMove(-1) }) { Text("↑", color = VlogBrass) }
                TextButton(enabled = editable, onClick = { onMove(1) }) { Text("↓", color = VlogBrass) }
                TextButton(enabled = editable, onClick = onRemove) { Text("書出しから外す", color = Color(0xFFE5A19A)) }
            }
            Text("${formatCaptureTime(clip.capturedAtMillis)} 撮影 · 長さ ${formatMs(clip.durationMs)} · 使用 ${formatMs(clip.trimStartMs)}–${formatMs(clip.trimEndMs)}", color = VlogMuted, fontSize = 11.sp)
            OutlinedTextField(
                value = clip.caption,
                onValueChange = onCaptionChange,
                label = { Text("ひとこと（80文字まで）") },
                singleLine = true,
                enabled = editable,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("開始", color = VlogMuted, fontSize = 11.sp)
            Slider(
                value = clip.trimStartMs.toFloat(),
                onValueChange = { onTrimStart(it.roundToLong()) },
                valueRange = 0f..max(1L, clip.trimEndMs - 250).toFloat(),
                enabled = editable && clip.durationMs > 250
            )
            Text("終了", color = VlogMuted, fontSize = 11.sp)
            Slider(
                value = clip.trimEndMs.toFloat(),
                onValueChange = { onTrimEnd(it.roundToLong()) },
                valueRange = minOf(250L, clip.durationMs).toFloat()..clip.durationMs.toFloat(),
                enabled = editable && clip.durationMs > 250
            )
        }
    }
}

private fun readClipInfo(
    context: Context,
    uri: Uri,
    capturedAtMillis: Long = System.currentTimeMillis(),
    caption: String = "",
    privateLogId: String? = null,
): VlogClip? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(1) ?: return null
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: "動画 ${uri.lastPathSegment ?: "clip"}"
        val extractor = MediaExtractor()
        val audioSignature = try {
            extractor.setDataSource(context, uri, null)
            val audioFormat = (0 until extractor.trackCount)
                .map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            audioFormat?.let {
                val channels = it.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val sampleRate = it.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                "${channels}ch/${sampleRate}Hz"
            }
        } catch (_: Exception) {
            "unknown"
        } finally {
            runCatching { extractor.release() }
        }
        VlogClip(
            uri = uri,
            displayName = name,
            durationMs = duration,
            audioSignature = audioSignature,
            capturedAtMillis = capturedAtMillis,
            caption = caption,
            privateLogId = privateLogId,
        )
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private fun createComposition(clips: List<VlogClip>, title: String, dateLine: String): Composition {
    val editedItems = clips.map { clip ->
        val clippedMediaItem = MediaItem.Builder()
            .setUri(clip.uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.trimStartMs)
                    .setEndPositionMs(clip.trimEndMs)
                    .build()
            )
            .build()
        val bitmap = makeOverlayBitmap(title, dateLine, formatCaptureTime(clip.capturedAtMillis), clip.caption)
        val overlay = OverlayEffect(listOf(BitmapOverlay.createStaticBitmapOverlay(bitmap)))
        val effects = Effects(
            emptyList(),
            listOf(Presentation.createForWidthAndHeight(720, 1280, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP), overlay)
        )
        EditedMediaItem.Builder(clippedMediaItem).setEffects(effects).build()
    }
    val sequence = EditedMediaItemSequence.withAudioAndVideoFrom(editedItems)
    return Composition.Builder(sequence).build()
}

private fun makeOverlayBitmap(title: String, dateLine: String, capturedAt: String, caption: String): Bitmap {
    val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(150, 16, 17, 15) }
    canvas.drawRoundRect(RectF(0f, 0f, 720f, 180f), 0f, 0f, backgroundPaint)
    canvas.drawRect(RectF(0f, 1080f, 720f, 1280f), backgroundPaint)
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(243, 240, 232)
        textSize = 46f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(221, 187, 128)
        textSize = 27f
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(243, 240, 232)
        textSize = 34f
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    canvas.drawText(ellipsize(title.ifBlank { "VLOG" }, titlePaint, 650f), 34f, 72f, titlePaint)
    canvas.drawText(ellipsize(dateLine.ifBlank { " " }, datePaint, 650f), 34f, 126f, datePaint)
    canvas.drawText(capturedAt, 34f, 1148f, datePaint)
    if (caption.isNotBlank()) canvas.drawText(ellipsize(caption, captionPaint, 650f), 34f, 1212f, captionPaint)
    return bitmap
}

private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    var result = text
    while (result.isNotEmpty() && paint.measureText("$result…") > maxWidth) result = result.dropLast(1)
    return "$result…"
}

private suspend fun awaitExport(
    transformer: Transformer,
    composition: Composition,
    outputFile: File,
    onProgress: (Int) -> Unit
) = suspendCancellableCoroutine<Unit> { continuation ->
    val handler = Handler(Looper.getMainLooper())
    val progressPoll = object : Runnable {
        override fun run() {
            if (!continuation.isActive) return
            val holder = ProgressHolder()
            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
            handler.postDelayed(this, 350)
        }
    }
    val listener = object : Transformer.Listener {
        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
            handler.removeCallbacks(progressPoll)
            transformer.removeListener(this)
            if (continuation.isActive) continuation.resume(Unit)
        }

        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
            handler.removeCallbacks(progressPoll)
            transformer.removeListener(this)
            if (continuation.isActive) continuation.resumeWithException(exportException)
        }
    }
    transformer.addListener(listener)
    continuation.invokeOnCancellation {
        handler.removeCallbacks(progressPoll)
        runCatching { transformer.cancel() }
        runCatching { transformer.removeListener(listener) }
        outputFile.delete()
    }
    transformer.start(composition, outputFile.absolutePath)
    handler.post(progressPoll)
}

private fun estimateOutputSize(context: Context, clips: List<VlogClip>): Long {
    val bytes = clips.sumOf { clip ->
        runCatching {
            context.contentResolver.query(clip.uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0).coerceAtLeast(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }
    val selectedDuration = clips.sumOf { (it.trimEndMs - it.trimStartMs).coerceAtLeast(0) }
    return max(64L * 1024 * 1024, max(bytes / 3, selectedDuration * 350L))
}

private fun copyToMediaStore(context: Context, source: File, title: String): Uri {
    require(source.isFile && source.length() > 0L) { "書き出し動画が空です" }
    val resolver = context.contentResolver
    val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    } else {
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
    val safeTitle = title.trim().ifBlank { "VLOG" }.take(48)
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "${safeTitle}_${System.currentTimeMillis()}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Yohaku")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
    }
    val uri = resolver.insert(collection, values) ?: error("MediaStoreに保存先を作成できません")
    try {
        resolver.openOutputStream(uri, "w")?.use { output -> source.inputStream().use { input -> input.copyTo(output) } }
            ?: error("保存先を開けません")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val updated = resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            check(updated == 1) { "保存した動画をギャラリーへ公開できませんでした" }
        }
        return uri
    } catch (error: Exception) {
        resolver.delete(uri, null, null)
        throw error
    }
}

private fun formatMs(ms: Long): String {
    val safe = ms.coerceAtLeast(0)
    return "%d:%02d.%01d".format(Locale.getDefault(), safe / 60_000, (safe / 1_000) % 60, (safe % 1_000) / 100)
}

private fun formatCaptureTime(millis: Long): String =
    java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

private fun startOfLocalDay(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun shiftLocalDay(millis: Long, amount: Int): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    add(Calendar.DAY_OF_MONTH, amount)
}.timeInMillis

private fun sameLocalDay(first: Long, second: Long): Boolean =
    startOfLocalDay(first) == startOfLocalDay(second)
