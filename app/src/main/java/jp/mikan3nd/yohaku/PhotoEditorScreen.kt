package jp.mikan3nd.yohaku

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

private val EditorInk = Color(0xFF10110F)
private val EditorPanel = Color(0xFF1A1B18)
private val EditorPaper = Color(0xFFF3F0E8)
private val EditorMuted = Color(0xFFAAA69D)
private val EditorBrass = Color(0xFFDDBB80)

@Composable
fun PhotoEditorScreen(initialPhoto: Uri?, initialLook: PhotoLookPreset = PhotoLookPreset.NATURAL, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recipeStore = remember(context) { RecipeStore(context) }
    var sourceUri by remember { mutableStateOf(initialPhoto) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var recipe by remember(initialLook) { mutableStateOf(initialLook.createRecipe()) }
    var blurMode by remember { mutableStateOf(false) }
    var blurRects by remember { mutableStateOf(emptyList<android.graphics.RectF>()) }
    var activeBlurRect by remember { mutableStateOf<Rect?>(null) }
    var lut by remember { mutableStateOf<CubeLut?>(null) }
    var lutLabel by remember { mutableStateOf("なし") }
    var savedRecipes by remember { mutableStateOf(emptyList<PhotoRecipe>()) }
    var exif by remember { mutableStateOf<ExifSummary?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("画像を選んで現像を始めます") }

    fun notify(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            sourceUri = uri
            busy = true
            scope.launch {
                try {
                    context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) { }
                sourceBitmap = null
                previewBitmap = null
                blurRects = emptyList()
                try {
                    val loaded = withContext(Dispatchers.IO) { decodeDownsampled(context, uri) }
                    sourceBitmap = loaded
                    exif = withContext(Dispatchers.IO) { ExifMetadata.read(uri, context.contentResolver) }
                    status = "元画像は変更せず、別ファイルとして書き出します"
                } catch (e: Exception) {
                    status = "画像を読み込めませんでした: ${e.message ?: "形式を確認してください"}"
                    notify(status)
                } finally { busy = false }
            }
        }
    }
    val lutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    lut = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use(CubeLut::read)
                            ?: throw IllegalArgumentException("LUTファイルを開けません")
                    }
                    lutLabel = "読込済み"
                    status = "3D LUTを適用します"
                } catch (e: Exception) {
                    notify("LUTを読み込めません: ${e.message ?: "形式を確認してください"}")
                } finally { busy = false }
            }
        }
    }
    val importRecipePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("ファイルを開けません") }
                savedRecipes = recipeStore.importJson(json)
                status = "レシピを取り込みました (${savedRecipes.size}件)"
            } catch (e: Exception) { notify("レシピを取り込めません: ${e.message ?: "JSONを確認してください"}") }
        }
    }
    val exportRecipePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(recipeStore.exportJson()) }
                        ?: error("保存先を開けません")
                }
                status = "レシピを書き出しました"
            } catch (e: Exception) { notify("書き出しに失敗しました: ${e.message}") }
        }
    }

    LaunchedEffect(initialPhoto) {
        if (sourceBitmap == null && initialPhoto != null) {
            busy = true
            runCatching { withContext(Dispatchers.IO) { decodeDownsampled(context, initialPhoto) } }
                .onSuccess { sourceBitmap = it; sourceUri = initialPhoto; exif = withContext(Dispatchers.IO) { ExifMetadata.read(initialPhoto, context.contentResolver) } }
                .onFailure { status = "撮影画像を読み込めませんでした" }
            busy = false
        }
        savedRecipes = recipeStore.list()
    }

    LaunchedEffect(sourceBitmap, recipe, lut, exif, blurRects) {
        val original = sourceBitmap ?: return@LaunchedEffect
        kotlinx.coroutines.delay(220)
        busy = true
        val rendered = runCatching {
            withContext(Dispatchers.Default) {
                PhotoProcessor.render(
                    original,
                    recipe,
                    lut,
                    blurRects = blurRects,
                    capturedAt = exif?.capturedAt,
                    metadataLines = buildList {
                        exif?.camera?.let(::add)
                        exif?.capturedAt?.let(::add)
                        exif?.let { summary ->
                            listOfNotNull(summary.exposureTime?.let { "${it}s" }, summary.aperture?.let { "f/$it" }, summary.iso?.let { "ISO $it" }).joinToString("  ").takeIf(String::isNotBlank)?.let(::add)
                        }
                    }
                )
            }
        }
        rendered.onSuccess { fresh ->
            previewBitmap = fresh
        }.onFailure { status = "プレビュー処理に失敗しました: ${it.message ?: "画像を確認してください"}" }
        busy = false
    }

    DisposableEffect(previewBitmap) {
        val displayed = previewBitmap
        onDispose {
            if (displayed != null && displayed !== sourceBitmap && !displayed.isRecycled) displayed.recycle()
        }
    }

    val outputPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        if (uri != null) scope.launch {
            val original = sourceBitmap
            val source = sourceUri
            if (original == null || source == null) { notify("先に画像を選択してください"); return@launch }
            busy = true
            try {
                val rendered = withContext(Dispatchers.Default) {
                    PhotoProcessor.render(
                        original,
                        recipe,
                        lut,
                        blurRects = blurRects,
                        metadataLines = listOfNotNull(exif?.camera, exif?.capturedAt),
                        capturedAt = exif?.capturedAt,
                    )
                }
                val tempFile = File(context.cacheDir, "yohaku-export-${System.currentTimeMillis()}.jpg")
                try {
                    withContext(Dispatchers.IO) {
                        tempFile.outputStream().use { out -> check(rendered.compress(Bitmap.CompressFormat.JPEG, 94, out)) { "JPEGを書き出せません" } }
                        ExifMetadata.copySafeMetadata(source, context.contentResolver, tempFile, recipe.keepGps)
                        context.contentResolver.openOutputStream(uri, "w")?.use { output -> tempFile.inputStream().use { it.copyTo(output) } }
                            ?: error("選択した保存先を開けません")
                    }
                } finally {
                    tempFile.delete()
                    if (!rendered.isRecycled) rendered.recycle()
                }
                status = if (recipe.keepGps) "編集済み画像を保存しました（位置情報を含む設定）" else "編集済み画像を保存しました（GPS情報は除外）"
                notify(status)
            } catch (e: Exception) { notify("書き出しに失敗しました: ${e.message ?: "空き容量を確認してください"}") }
            finally { busy = false }
        }
    }

    Column(
        Modifier.fillMaxSize().background(EditorInk).padding(WindowInsets.statusBars.asPaddingValues()).padding(WindowInsets.navigationBars.asPaddingValues()).padding(horizontal = 18.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("写真を現像", color = EditorPaper, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            EditorChip("戻る", onClick = onBack)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EditorButton("画像を選択") { imagePicker.launch(arrayOf("image/*")) }
            EditorButton(".cube LUT ${if (lutLabel != "なし") "✓" else ""}") { lutPicker.launch(arrayOf("*/*")) }
            EditorButton(if (blurMode) "ぼかし指定中" else "手動ぼかし") { blurMode = !blurMode; activeBlurRect = null }
            if (blurRects.isNotEmpty()) EditorButton("領域解除") { blurRects = emptyList() }
        }
        Spacer(Modifier.height(8.dp))
        Surface(Modifier.fillMaxWidth().weight(0.42f), color = EditorPanel, shape = RoundedCornerShape(18.dp)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val bitmap = previewBitmap
                if (bitmap != null) androidx.compose.foundation.Image(bitmap.asImageBitmap(), contentDescription = "編集プレビュー", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else Text("画像を選択してください", color = EditorMuted)
                if (bitmap != null) {
                    androidx.compose.foundation.Canvas(
                        Modifier.fillMaxSize().pointerInput(bitmap, blurMode) {
                            if (!blurMode) return@pointerInput
                            var origin: Offset? = null
                            detectDragGestures(
                                onDragStart = { origin = it; activeBlurRect = normalizedRect(it, it) },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val start = origin ?: change.position
                                    activeBlurRect = normalizedRect(start, change.position)
                                },
                                onDragEnd = {
                                    val drawn = activeBlurRect
                                    if (drawn != null && drawn.width > 8f && drawn.height > 8f) {
                                        val mapped = displayRectToBitmap(drawn, bitmap.width, bitmap.height, size.width.toFloat(), size.height.toFloat())
                                        if (mapped.width() > 1f && mapped.height() > 1f) blurRects = (blurRects + mapped).takeLast(32)
                                    }
                                    activeBlurRect = null
                                },
                                onDragCancel = { activeBlurRect = null }
                            )
                        }
                    ) {
                        val boxes = blurRects.map { bitmapRectToDisplay(it, bitmap.width, bitmap.height, size.width.toFloat(), size.height.toFloat()) } + listOfNotNull(activeBlurRect)
                        boxes.forEach { rect ->
                            drawRect(Color(0xFFBDE3D0).copy(alpha = 0.24f), rect.topLeft, rect.size)
                            drawRect(Color(0xFFBDE3D0), rect.topLeft, rect.size, style = Stroke(width = 2.dp.toPx()))
                        }
                    }
                }
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(12.dp), color = EditorBrass)
            }
        }
        Text(if (blurMode) "プレビュー上をドラッグして、ナンバーや名札などのぼかし範囲を指定" else status, Modifier.fillMaxWidth().padding(vertical = 6.dp), color = EditorMuted, fontSize = 11.sp)
        Column(Modifier.weight(0.58f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("ルック", color = EditorMuted, fontSize = 11.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                PhotoLookPreset.entries.forEach { look ->
                    EditorChip(if (recipe.lookPreset == look) "● ${look.title}" else look.title) {
                        recipe = look.createRecipe().copy(keepGps = recipe.keepGps)
                    }
                }
            }
            EditorSlider("露出", recipe.exposureStops, -4f..4f, "${"%.1f".format(Locale.US, recipe.exposureStops)} EV") { recipe = recipe.copy(exposureStops = it) }
            EditorSlider("粒子", recipe.grainAmount, 0f..1f, "${(recipe.grainAmount * 100).toInt()}%") { recipe = recipe.copy(grainAmount = it) }
            EditorSlider("周辺光量", recipe.vignetteAmount, 0f..1f, "${(recipe.vignetteAmount * 100).toInt()}%") { recipe = recipe.copy(vignetteAmount = it) }
            EditorSlider("ハレーション", recipe.halationAmount, 0f..1f, "${(recipe.halationAmount * 100).toInt()}%") { recipe = recipe.copy(halationAmount = it) }
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("透かし", Modifier.weight(1f), color = EditorPaper, fontSize = 12.sp)
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    WatermarkStyle.entries.forEach { style ->
                        EditorChip(if (recipe.watermark == style) "● ${style.name}" else style.name) { recipe = recipe.copy(watermark = style) }
                    }
                }
            }
            if (recipe.lookPreset == PhotoLookPreset.CCD_Y2K) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("CCD日付スタンプ", color = EditorPaper, fontSize = 12.sp)
                        Text("画像の右下に橙色で焼き込み", color = EditorMuted, fontSize = 10.sp)
                    }
                    Switch(checked = recipe.dateStampEnabled, onCheckedChange = { recipe = recipe.copy(dateStampEnabled = it) })
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("GPS位置情報を含める", color = EditorPaper, fontSize = 12.sp)
                    Text(if (exif?.gpsPresent == true) "元画像に位置情報あり。初期設定は除外" else "既定で位置情報は除外されます", color = EditorMuted, fontSize = 10.sp)
                }
                Switch(checked = recipe.keepGps, onCheckedChange = { recipe = recipe.copy(keepGps = it) })
            }
            Text("EXIF: ${exif?.camera ?: "カメラ情報なし"} · ${exif?.capturedAt ?: "撮影日時なし"} · ${if (exif?.gpsPresent == true) "位置情報あり" else "位置情報なし"}", color = EditorMuted, fontSize = 10.sp)
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                EditorButton("レシピ保存") {
                    val named = recipe.copy(name = "My Recipe ${SimpleDateFormat("MMdd-HHmm", Locale.US).format(Date())}")
                    runCatching { recipeStore.save(named); recipe = named; savedRecipes = recipeStore.list() }
                        .onFailure { notify("レシピを保存できません: ${it.message}") }
                }
                EditorButton("JSON出力") { exportRecipePicker.launch("yohaku-recipes.json") }
                EditorButton("JSON取込") { importRecipePicker.launch(arrayOf("application/json", "text/*", "*/*")) }
            }
            if (savedRecipes.isNotEmpty()) {
                Text("保存済みレシピ", color = EditorMuted, fontSize = 10.sp)
                savedRecipes.forEach { saved ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        EditorChip(saved.name, onClick = { recipe = saved; status = "レシピ「${saved.name}」を適用中" })
                        Spacer(Modifier.width(6.dp))
                        EditorChip("削除", onClick = { recipeStore.delete(saved.id); savedRecipes = recipeStore.list() })
                    }
                }
            }
            Button(onClick = { outputPicker.launch("Yohaku_Edit_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg") }, enabled = sourceBitmap != null && !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = EditorBrass, contentColor = EditorInk)) {
                Text("別名でJPEG書き出し（元画像を保持）", fontWeight = FontWeight.SemiBold)
            }
            Text("プライバシー: EXIFは撮影・カメラ情報の許可リストのみを再構築し、GPSは明示的に有効化した場合のみコピーします。", color = EditorMuted, fontSize = 10.sp, lineHeight = 14.sp)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun EditorSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, detail: String, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(62.dp), color = EditorMuted, fontSize = 11.sp)
        Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f).height(34.dp))
        Text(detail, Modifier.width(50.dp), color = EditorPaper, fontSize = 10.sp, textAlign = TextAlign.End)
    }
}

@Composable
private fun EditorButton(label: String, onClick: () -> Unit) {
    Surface(Modifier.clip(RoundedCornerShape(15.dp)).clickable(onClick = onClick), color = EditorPanel, shape = RoundedCornerShape(15.dp)) {
        Text(label, Modifier.padding(horizontal = 12.dp, vertical = 9.dp), color = EditorPaper, fontSize = 10.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun EditorChip(label: String, onClick: () -> Unit) {
    Surface(Modifier.clip(RoundedCornerShape(15.dp)).clickable(onClick = onClick), color = EditorPanel, shape = RoundedCornerShape(15.dp)) {
        Text(label, Modifier.padding(horizontal = 9.dp, vertical = 7.dp), color = EditorPaper, fontSize = 9.sp, textAlign = TextAlign.Center)
    }
}

private fun decodeDownsampled(context: android.content.Context, uri: Uri): Bitmap {
    val resolver = context.contentResolver
    val orientation = runCatching {
        resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: error("画像を開けません")
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "画像形式が未対応です" }
    var sample = 1
    while (bounds.outWidth.toLong() / sample * (bounds.outHeight.toLong() / sample) > 7_800_000L) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = max(1, sample); inPreferredConfig = Bitmap.Config.ARGB_8888 }
    val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: error("画像を読み込めません")
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
    }
    if (matrix.isIdentity) return decoded
    return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
        if (it !== decoded) decoded.recycle()
    }
}

private fun normalizedRect(start: Offset, end: Offset): Rect = Rect(
    left = minOf(start.x, end.x),
    top = minOf(start.y, end.y),
    right = maxOf(start.x, end.x),
    bottom = maxOf(start.y, end.y)
)

private fun displayRectToBitmap(rect: Rect, bitmapWidth: Int, bitmapHeight: Int, canvasWidth: Float, canvasHeight: Float): android.graphics.RectF {
    val scale = minOf(canvasWidth / bitmapWidth, canvasHeight / bitmapHeight)
    val offsetX = (canvasWidth - bitmapWidth * scale) / 2f
    val offsetY = (canvasHeight - bitmapHeight * scale) / 2f
    fun x(value: Float) = ((value - offsetX) / scale).coerceIn(0f, bitmapWidth.toFloat())
    fun y(value: Float) = ((value - offsetY) / scale).coerceIn(0f, bitmapHeight.toFloat())
    return android.graphics.RectF(x(rect.left), y(rect.top), x(rect.right), y(rect.bottom))
}

private fun bitmapRectToDisplay(rect: android.graphics.RectF, bitmapWidth: Int, bitmapHeight: Int, canvasWidth: Float, canvasHeight: Float): Rect {
    val scale = minOf(canvasWidth / bitmapWidth, canvasHeight / bitmapHeight)
    val offsetX = (canvasWidth - bitmapWidth * scale) / 2f
    val offsetY = (canvasHeight - bitmapHeight * scale) / 2f
    return Rect(offsetX + rect.left * scale, offsetY + rect.top * scale, offsetX + rect.right * scale, offsetY + rect.bottom * scale)
}
