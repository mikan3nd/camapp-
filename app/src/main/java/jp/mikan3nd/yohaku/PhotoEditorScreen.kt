package jp.mikan3nd.yohaku

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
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
import androidx.compose.foundation.text.BasicTextField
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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max

private val EditorInk = Color(0xFF10110F)
private val EditorPanel = Color(0xFF1A1B18)
private val EditorPaper = Color(0xFFF3F0E8)
private val EditorMuted = Color(0xFFAAA69D)
private val EditorBrass = Color(0xFFDDBB80)
private val WatermarkPalette = listOf(
    0xFFFFFFFF.toInt(), 0xFFFFD08A.toInt(), 0xFFBDE3D0.toInt(), 0xFF9FD5FF.toInt(), 0xFFE9A7A7.toInt(),
)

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
    var gpsLabel by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showAdjustments by remember { mutableStateOf(false) }
    var showWatermark by remember { mutableStateOf(true) }
    var showRecipeTools by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("画像を選んで現像を始めます") }

    fun notify(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            sourceUri = uri
            busy = true
            scope.launch {
                try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                sourceBitmap = null
                previewBitmap = null
                blurRects = emptyList()
                try {
                    sourceBitmap = withContext(Dispatchers.IO) { decodeDownsampled(context, uri) }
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
                        context.contentResolver.openInputStream(uri)?.use(CubeLut::read) ?: throw IllegalArgumentException("LUTファイルを開けません")
                    }
                    lutLabel = runCatching {
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }
                    }.getOrNull()?.takeIf(String::isNotBlank) ?: "読み込み済みLUT"
                    status = "3D LUT「$lutLabel」を適用します"
                } catch (e: Exception) { notify("LUTを読み込めません: ${e.message ?: "形式を確認してください"}") }
                finally { busy = false }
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
                    context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(recipeStore.exportJson()) } ?: error("保存先を開けません")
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

    LaunchedEffect(sourceUri, recipe.showLocation) {
        gpsLabel = if (recipe.showLocation && sourceUri != null) {
            withContext(Dispatchers.IO) { readGpsLabel(context, sourceUri!!) }
        } else null
    }

    LaunchedEffect(sourceBitmap, recipe, lut, lutLabel, exif, gpsLabel, blurRects) {
        val original = sourceBitmap ?: return@LaunchedEffect
        kotlinx.coroutines.delay(220)
        busy = true
        val rendered = runCatching {
            withContext(Dispatchers.Default) {
                PhotoProcessor.render(original, recipe, lut, blurRects = blurRects, capturedAt = exif?.capturedAt,
                    metadataLines = selectedMetadata(recipe, exif, lutLabel, gpsLabel))
            }
        }
        rendered.onSuccess { previewBitmap = it }
            .onFailure { status = "プレビュー処理に失敗しました: ${it.message ?: "画像を確認してください"}" }
        busy = false
    }

    DisposableEffect(previewBitmap) {
        val displayed = previewBitmap
        onDispose { if (displayed != null && displayed !== sourceBitmap && !displayed.isRecycled) displayed.recycle() }
    }

    val outputPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        if (uri != null) scope.launch {
            val original = sourceBitmap
            val source = sourceUri
            if (original == null || source == null) { notify("先に画像を選択してください"); return@launch }
            busy = true
            var rendered: Bitmap? = null
            var staging: File? = null
            try {
                rendered = withContext(Dispatchers.Default) {
                    PhotoProcessor.render(original, recipe, lut, blurRects = blurRects, metadataLines = selectedMetadata(recipe, exif, lutLabel, gpsLabel), capturedAt = exif?.capturedAt)
                }
                staging = File(context.cacheDir, "yohaku-export-${System.currentTimeMillis()}.jpg")
                val metadataCopied = withContext(Dispatchers.IO) {
                    staging!!.outputStream().use { out -> check(rendered!!.compress(Bitmap.CompressFormat.JPEG, 94, out)) { "JPEGを書き出せません" } }
                    val copied = ExifMetadata.copySafeMetadata(source, context.contentResolver, staging!!, recipe.keepGps)
                    context.contentResolver.openOutputStream(uri, "w")?.use { output -> staging!!.inputStream().use { it.copyTo(output) } } ?: error("選択した保存先を開けません")
                    copied
                }
                status = when {
                    !metadataCopied -> "編集済みJPEGを保存しました（EXIFの読取／コピーに失敗。GPS保持は保証されません）"
                    recipe.keepGps -> "編集済みJPEGを保存しました（GPS項目は元画像にある場合のみコピー）"
                    else -> "編集済みJPEGを保存しました（GPS情報は除外）"
                }
                notify(status)
            } catch (e: Exception) {
                deleteDocument(context, uri)
                notify("書き出しに失敗しました: ${e.message ?: "空き容量を確認してください"}")
            } finally {
                staging?.delete()
                rendered?.let { if (!it.isRecycled) it.recycle() }
                busy = false
            }
        }
    }
    val pairPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val original = sourceBitmap
            val source = sourceUri
            if (original == null || source == null) { notify("先に画像を選択してください"); return@launch }
            busy = true
            var zipFile: File? = null
            try {
                zipFile = withContext(Dispatchers.IO) {
                    createFramePairZip(context, original, source, recipe, lut, blurRects, selectedMetadata(recipe, exif, lutLabel, gpsLabel), exif?.capturedAt)
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "w")?.use { target -> zipFile!!.inputStream().use { it.copyTo(target) } } ?: error("保存先を開けません")
                }
                status = "フレームあり／なしの2枚をZIPに保存しました"
                notify(status)
            } catch (e: Exception) {
                deleteDocument(context, uri)
                notify("ペア出力に失敗しました。途中ファイルは破棄しました: ${e.message ?: "保存先を確認してください"}")
            } finally { zipFile?.delete(); busy = false }
        }
    }

    Column(Modifier.fillMaxSize().background(EditorInk).padding(WindowInsets.statusBars.asPaddingValues()).padding(WindowInsets.navigationBars.asPaddingValues()).padding(horizontal = 18.dp)) {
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
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize().pointerInput(bitmap, blurMode) {
                        if (!blurMode) return@pointerInput
                        var origin: Offset? = null
                        detectDragGestures(
                            onDragStart = { origin = it; activeBlurRect = normalizedRect(it, it) },
                            onDrag = { change, _ -> change.consume(); activeBlurRect = normalizedRect(origin ?: change.position, change.position) },
                            onDragEnd = {
                                val drawn = activeBlurRect
                                if (drawn != null && drawn.width > 8f && drawn.height > 8f) {
                                    val mapped = displayRectToBitmap(drawn, bitmap.width, bitmap.height, size.width.toFloat(), size.height.toFloat())
                                    if (mapped.width() > 1f && mapped.height() > 1f) blurRects = (blurRects + mapped).takeLast(32)
                                }
                                activeBlurRect = null
                            },
                            onDragCancel = { activeBlurRect = null },
                        )
                    }) {
                        val boxes = blurRects.map { bitmapRectToDisplay(it, bitmap.width, bitmap.height, size.width.toFloat(), size.height.toFloat()) } + listOfNotNull(activeBlurRect)
                        boxes.forEach { rect -> drawRect(Color(0xFFBDE3D0).copy(alpha = 0.24f), rect.topLeft, rect.size); drawRect(Color(0xFFBDE3D0), rect.topLeft, rect.size, style = Stroke(width = 2.dp.toPx())) }
                    }
                }
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(12.dp), color = EditorBrass)
            }
        }
        Text(if (blurMode) "プレビュー上をドラッグして、ナンバーや名札などのぼかし範囲を指定" else status, Modifier.fillMaxWidth().padding(vertical = 6.dp), color = EditorMuted, fontSize = 11.sp)
        Column(Modifier.weight(0.58f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CollapsibleHeader("ルックと調整", showAdjustments) { showAdjustments = !showAdjustments }
            if (showAdjustments) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    PhotoLookPreset.entries.forEach { look -> EditorChip(if (recipe.lookPreset == look) "● ${look.title}" else look.title) { recipe = look.createRecipe().copy(keepGps = recipe.keepGps) } }
                }
                EditorSlider("露出", recipe.exposureStops, -4f..4f, "${"%.1f".format(Locale.US, recipe.exposureStops)} EV") { recipe = recipe.copy(exposureStops = it) }
                EditorSlider("粒子", recipe.grainAmount, 0f..1f, "${(recipe.grainAmount * 100).toInt()}%") { recipe = recipe.copy(grainAmount = it) }
                EditorSlider("周辺光量", recipe.vignetteAmount, 0f..1f, "${(recipe.vignetteAmount * 100).toInt()}%") { recipe = recipe.copy(vignetteAmount = it) }
                EditorSlider("ハレーション", recipe.halationAmount, 0f..1f, "${(recipe.halationAmount * 100).toInt()}%") { recipe = recipe.copy(halationAmount = it) }
                if (recipe.lookPreset == PhotoLookPreset.CCD_Y2K || recipe.lookPreset == PhotoLookPreset.VHS) {
                    SettingSwitch("レトロ日付スタンプ", "右下に橙色で焼き込み", recipe.dateStampEnabled) { recipe = recipe.copy(dateStampEnabled = it) }
                }
            }

            CollapsibleHeader("ウォーターマーク", showWatermark) { showWatermark = !showWatermark }
            if (showWatermark) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    WatermarkStyle.entries.forEach { style -> EditorChip(if (recipe.watermark == style) "● ${watermarkLabel(style)}" else watermarkLabel(style)) { recipe = recipe.copy(watermark = style) } }
                }
                SettingSwitch("フレームを付ける", "内側にダブルライン", recipe.frameEnabled) { recipe = recipe.copy(frameEnabled = it) }
                WatermarkPosition.values().toList().chunked(4).forEach { positions ->
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        positions.forEach { pos -> EditorChip(if (recipe.watermarkPosition == pos) "● ${positionLabel(pos)}" else positionLabel(pos)) { recipe = recipe.copy(watermarkPosition = pos) } }
                    }
                }
                EditorSlider("文字サイズ", recipe.watermarkScale, 0.5f..2f, "${(recipe.watermarkScale * 100).toInt()}%") { recipe = recipe.copy(watermarkScale = it) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("文字色", color = EditorMuted, fontSize = 11.sp)
                    WatermarkPalette.forEach { color ->
                        val selected = recipe.watermarkColor == color
                        Surface(Modifier.width(28.dp).height(28.dp).clip(RoundedCornerShape(14.dp)).clickable { recipe = recipe.copy(watermarkColor = color) }, color = Color(color), shape = RoundedCornerShape(14.dp), border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, EditorBrass) else null) { }
                    }
                }
                BasicTextField(value = recipe.watermarkText, onValueChange = { recipe = recipe.copy(watermarkText = it.take(64)) }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = EditorPaper, fontSize = 13.sp), modifier = Modifier.fillMaxWidth().background(EditorPanel, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp), decorationBox = { inner -> Box { if (recipe.watermarkText.isEmpty()) Text("ウォーターマーク文字", color = EditorMuted, fontSize = 12.sp); inner() } })
                BasicTextField(value = recipe.photographerName, onValueChange = { recipe = recipe.copy(photographerName = it.take(80)) }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = EditorPaper, fontSize = 13.sp), modifier = Modifier.fillMaxWidth().background(EditorPanel, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp), decorationBox = { inner -> Box { if (recipe.photographerName.isEmpty()) Text("撮影者名（任意）", color = EditorMuted, fontSize = 12.sp); inner() } })
                Text("透かしに表示するメタデータ", color = EditorMuted, fontSize = 11.sp)
                SettingSwitch("カメラモデル", null, recipe.showCameraModel) { recipe = recipe.copy(showCameraModel = it) }
                SettingSwitch("レンズ／焦点距離", null, recipe.showLensFocalLength) { recipe = recipe.copy(showLensFocalLength = it) }
                SettingSwitch("F値", null, recipe.showAperture) { recipe = recipe.copy(showAperture = it) }
                SettingSwitch("シャッター速度", null, recipe.showShutterSpeed) { recipe = recipe.copy(showShutterSpeed = it) }
                SettingSwitch("ISO", null, recipe.showIso) { recipe = recipe.copy(showIso = it) }
                SettingSwitch("EV補正", null, recipe.showEv) { recipe = recipe.copy(showEv = it) }
                SettingSwitch("撮影日時", null, recipe.showDateTime) { recipe = recipe.copy(showDateTime = it) }
                SettingSwitch("LUT名", null, recipe.showLutName) { recipe = recipe.copy(showLutName = it) }
                SettingSwitch("位置情報（透かし表示）", "明示的にONにした場合のみ表示。GPS書き出しとは別設定", recipe.showLocation) { recipe = recipe.copy(showLocation = it) }
            }

            CollapsibleHeader("プライバシー・レシピ", showRecipeTools) { showRecipeTools = !showRecipeTools }
            if (showRecipeTools) {
                SettingSwitch("GPS位置情報をEXIFに含める", if (exif?.gpsPresent == true) "元画像に位置情報あり。初期設定は除外" else "位置情報は既定で除外", recipe.keepGps) { recipe = recipe.copy(keepGps = it) }
                Text("EXIF: ${exif?.camera ?: "カメラ情報なし"} · ${exif?.capturedAt ?: "撮影日時なし"} · ${if (exif?.gpsPresent == true) "位置情報あり" else "位置情報なし"}", color = EditorMuted, fontSize = 10.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    EditorButton("レシピ保存") {
                        val named = recipe.copy(name = "My Recipe ${SimpleDateFormat("MMdd-HHmm", Locale.US).format(Date())}")
                        runCatching { recipeStore.save(named); recipe = named; savedRecipes = recipeStore.list() }.onFailure { notify("レシピを保存できません: ${it.message}") }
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
            }
            Button(onClick = { outputPicker.launch("Yohaku_Edit_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg") }, enabled = sourceBitmap != null && !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = EditorBrass, contentColor = EditorInk)) {
                Text("別名でJPEGを書き出す（元画像を保持）", fontWeight = FontWeight.SemiBold)
            }
            EditorButton("フレームあり／なしの2枚をZIP保存") { pairPicker.launch("Yohaku_Pair_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.zip") }
            Text("GPSのEXIFコピーは初期OFFです。ペア書き出しは2枚を一時ZIPで完成させてから保存先へ渡します。", color = EditorMuted, fontSize = 10.sp, lineHeight = 14.sp)
            Spacer(Modifier.height(8.dp))
        }
    }
}

private fun selectedMetadata(recipe: PhotoRecipe, exif: ExifSummary?, lutName: String, gpsLabel: String?): List<String> = buildList {
    if (recipe.showCameraModel) exif?.camera?.let { add(it) }
    if (recipe.showLensFocalLength) exif?.focalLength?.let { add("${it}mm") }
    if (recipe.showAperture) exif?.aperture?.let { add("f/$it") }
    if (recipe.showShutterSpeed) exif?.exposureTime?.let { add("${it}s") }
    if (recipe.showIso) exif?.iso?.let { add("ISO $it") }
    if (recipe.showEv && recipe.exposureStops != 0f) add("${if (recipe.exposureStops > 0) "+" else ""}${"%.1f".format(Locale.US, recipe.exposureStops)} EV")
    if (recipe.showDateTime) exif?.capturedAt?.let { add(it) }
    if (recipe.showLutName && lutName != "なし") add("LUT: $lutName")
    if (recipe.showLocation && exif?.gpsPresent == true && gpsLabel != null) add(gpsLabel)
}

private fun readGpsLabel(context: android.content.Context, uri: Uri): String? = runCatching {
    val coordinates = context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).latLong } ?: return null
    if (coordinates.size < 2 || !coordinates[0].isFinite() || !coordinates[1].isFinite()) return null
    String.format(Locale.US, "%.5f°, %.5f°", coordinates[0], coordinates[1])
}.getOrNull()

@Composable
private fun CollapsibleHeader(title: String, expanded: Boolean, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick), color = EditorPanel, shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = EditorPaper, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(if (expanded) "−" else "＋", color = EditorBrass, fontSize = 17.sp)
        }
    }
}

@Composable
private fun SettingSwitch(label: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, color = EditorPaper, fontSize = 11.sp)
            if (detail != null) Text(detail, color = EditorMuted, fontSize = 9.sp, lineHeight = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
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

private fun watermarkLabel(style: WatermarkStyle) = when (style) {
    WatermarkStyle.NONE -> "なし"
    WatermarkStyle.CLASSIC -> "Classic"
    WatermarkStyle.TECH -> "Tech"
    WatermarkStyle.MINIMAL -> "Minimal"
    WatermarkStyle.RANGEFINDER -> "Rangefinder"
}

private fun positionLabel(position: WatermarkPosition) = when (position) {
    WatermarkPosition.BOTTOM_LEFT -> "左下"
    WatermarkPosition.BOTTOM_RIGHT -> "右下"
    WatermarkPosition.TOP_LEFT -> "左上"
    WatermarkPosition.TOP_RIGHT -> "右上"
}

private fun createFramePairZip(
    context: android.content.Context,
    original: Bitmap,
    sourceUri: Uri,
    recipe: PhotoRecipe,
    lut: CubeLut?,
    blurRects: List<android.graphics.RectF>,
    metadata: List<String>,
    capturedAt: String?,
): File {
    val stamp = System.currentTimeMillis()
    val zipFile = File(context.cacheDir, "yohaku-pair-$stamp.zip")
    val staged = mutableListOf<File>()
    try {
        val baseRecipe = if (recipe.watermark == WatermarkStyle.NONE) recipe.copy(watermark = WatermarkStyle.CLASSIC) else recipe
        val variants = listOf(true to "watermark_with_frame.jpg", false to "watermark_without_frame.jpg")
        variants.forEachIndexed { index, (frame, _) ->
            val rendered = PhotoProcessor.render(original, baseRecipe.copy(frameEnabled = frame), lut, blurRects, metadata, capturedAt)
            val file = File(context.cacheDir, "yohaku-pair-$stamp-$index.jpg")
            staged += file
            try {
                file.outputStream().use { output -> check(rendered.compress(Bitmap.CompressFormat.JPEG, 94, output)) { "ペアJPEGを書き出せません" } }
                val metadataCopied = ExifMetadata.copySafeMetadata(sourceUri, context.contentResolver, file, recipe.keepGps)
                if (recipe.keepGps && !metadataCopied) error("EXIFを読み取れず、GPS保持を確認できませんでした")
            } finally { if (!rendered.isRecycled) rendered.recycle() }
        }
        ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
            variants.forEachIndexed { index, (_, entryName) ->
                zip.putNextEntry(ZipEntry(entryName))
                staged[index].inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        check(zipFile.length() > 0L) { "ペアZIPが空です" }
        return zipFile
    } catch (e: Exception) {
        zipFile.delete()
        throw e
    } finally { staged.forEach(File::delete) }
}

private fun deleteDocument(context: android.content.Context, uri: Uri) {
    val removed = runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false)
    if (!removed) runCatching { context.contentResolver.delete(uri, null, null) }
}

private fun decodeDownsampled(context: android.content.Context, uri: Uri): Bitmap {
    val resolver = context.contentResolver
    val orientation = runCatching {
        resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: error("画像を開けません")
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "画像形式が未対応です" }
    var sample = 1
    while (bounds.outWidth.toLong() / sample * (bounds.outHeight.toLong() / sample) > 7_800_000L) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = max(1, sample); inPreferredConfig = Bitmap.Config.ARGB_8888 }
    val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: error("画像を読み込めません")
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
    return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also { if (it !== decoded) decoded.recycle() }
}

private fun normalizedRect(start: Offset, end: Offset): Rect = Rect(minOf(start.x, end.x), minOf(start.y, end.y), maxOf(start.x, end.x), maxOf(start.y, end.y))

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
