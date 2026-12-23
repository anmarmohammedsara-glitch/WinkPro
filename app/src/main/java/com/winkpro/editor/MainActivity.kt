package com.winkpro.editor

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import android.content.Context
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF171326)
private val Violet = Color(0xFF8B5CF6)
private val Panel = Color(0xFF242037)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WinkProAppBitmapLoader.currentResolver = contentResolver
        setContent { WinkProApp(
            onSave = { bitmap -> saveBitmap(bitmap) },
            onMessage = { message -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show() },
            context = this
        ) }
    }

    private fun saveBitmap(bitmap: Bitmap): Boolean {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "WinkPro_${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/WinkPro")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            contentResolver.openOutputStream(uri)?.use {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) return false
            } ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}

private data class FilterPreset(val title: String, val saturation: Float, val contrast: Float,
                                val red: Float, val green: Float, val blue: Float)

private val presets = listOf(
    FilterPreset("أصلي", 1f, 1f, 1f, 1f, 1f),
    FilterPreset("حيوي", 1.35f, 1.08f, 1.02f, 1.01f, 1.04f),
    FilterPreset("دافئ", 1.12f, 1.04f, 1.08f, 1.02f, 0.94f),
    FilterPreset("بارد", 1.08f, 1.05f, 0.94f, 1.01f, 1.09f),
    FilterPreset("هادئ", 0.72f, 0.96f, 1.03f, 1.01f, 0.98f),
    FilterPreset("أبيض وأسود", 0f, 1.08f, 1f, 1f, 1f)
)

@Composable
fun WinkProApp(onSave: (Bitmap) -> Boolean, onMessage: (String) -> Unit, context: Context) {
    var sourceUri by remember { mutableStateOf<Uri?>(null) }
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var editedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var selectedPreset by remember { mutableStateOf(presets.first()) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var rotationDegrees by remember { mutableIntStateOf(0) }
    var mirrored by remember { mutableStateOf(false) }
    var softness by remember { mutableFloatStateOf(0f) }
    var loading by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var faceScanBusy by remember { mutableStateOf(false) }
    var faceScanResult by remember { mutableStateOf("لم يتم تحليل الوجوه بعد") }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { sourceUri = uri; tab = 1 }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onMessage("تم اختيار الفيديو. أدوات تحرير الفيديو قيد التطوير.")
    }

    LaunchedEffect(sourceUri) {
        val uri = sourceUri ?: return@LaunchedEffect
        loading = true
        sourceBitmap = withContext(Dispatchers.IO) {
            try { uri.let { WinkProAppBitmapLoader.load(it) } } catch (_: Exception) { null }
        }
        editedBitmap = sourceBitmap
        selectedPreset = presets.first()
        brightness = 0f
        contrast = 1f
        saturation = 1f
        rotationDegrees = 0
        mirrored = false
        softness = 0f
        loading = false
        if (sourceBitmap == null) onMessage("تعذر فتح الصورة")
    }

    LaunchedEffect(sourceBitmap, selectedPreset, brightness, contrast, saturation, rotationDegrees, mirrored, softness) {
        val original = sourceBitmap ?: return@LaunchedEffect
        editedBitmap = withContext(Dispatchers.Default) {
            applyAdjustments(original, selectedPreset, brightness, contrast, saturation,
                rotationDegrees, mirrored, softness)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Violet, background = Ink, surface = Panel,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(containerColor = Ink, bottomBar = {
            NavigationBar(containerColor = Panel) {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Home, null) }, label = { Text("الرئيسية") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.AutoFixHigh, null) }, label = { Text("تحرير الصور") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.Person, null) }, label = { Text("حول التطبيق") })
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Wink Pro", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                        Text("استوديو الصور والفيديو", color = Color.LightGray, fontSize = 13.sp)
                    }
                    Surface(color = Violet.copy(alpha = .18f), shape = RoundedCornerShape(14.dp)) {
                        Text("PRO", Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            color = Color(0xFFC4B5FD), fontWeight = FontWeight.Bold)
                    }
                }

                when (tab) {
                    0 -> {
                        Text("ابدأ مشروعك", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ActionCard("تحرير صورة", "فلاتر وألوان", Icons.Default.Image,
                                Modifier.weight(1f)) { imagePicker.launch("image/*") }
                            ActionCard("تحرير فيديو", "استيراد فيديو", Icons.Default.Movie,
                                Modifier.weight(1f)) { videoPicker.launch("video/*") }
                        }
                        Surface(color = Panel, shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.fillMaxWidth().weight(1f)) {
                            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center) {
                                Icon(Icons.Default.AutoAwesome, null, tint = Violet, modifier = Modifier.size(48.dp))
                                Text("تحرير الصور والفيديو", fontWeight = FontWeight.Bold)
                                Text("اختر ملفاً للبدء", color = Color.LightGray)
                            }
                        }
                    }
                    1 -> {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("محرر الصور", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { imagePicker.launch("image/*") }) { Text("اختيار صورة") }
                        }
                        Surface(color = Panel, shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth().weight(1f)) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                when {
                                    loading -> CircularProgressIndicator(color = Violet)
                                    editedBitmap != null -> Image(
                                        bitmap = editedBitmap!!.asImageBitmap(),
                                        contentDescription = "معاينة الصورة",
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Default.AddPhotoAlternate, null, tint = Violet,
                                            modifier = Modifier.size(48.dp))
                                        Text("اختر صورة لعرضها وتحريرها")
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = {
                                    val bitmap = sourceBitmap
                                    if (bitmap == null) {
                                        faceScanResult = "اختر صورة أولاً"
                                    } else {
                                        faceScanBusy = true
                                        faceScanResult = "جارٍ تحليل الصورة..."
                                        detectFaces(bitmap,
                                            onSuccess = { count ->
                                                faceScanBusy = false
                                                faceScanResult = if (count == 0)
                                                    "لم يتم العثور على وجه في الصورة"
                                                else "تم اكتشاف $count وجه(وجوه). هذه نتيجة تحديد مواقع الوجوه فقط."
                                            },
                                            onFailure = {
                                                faceScanBusy = false
                                                faceScanResult = "تعذر تحليل الصورة. حاول بصورة أخرى."
                                            }
                                        )
                                    }
                                },
                                enabled = sourceBitmap != null && !faceScanBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = Violet),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (faceScanBusy) CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp), strokeWidth = 2.dp,
                                    color = Color.White
                                ) else Icon(Icons.Default.Face, null)
                                Spacer(Modifier.width(6.dp))
                                Text("اكتشاف الوجوه")
                            }
                        }
                        Text(faceScanResult, color = Color.LightGray, fontSize = 12.sp)
                        Text(
                            "ميزة تجريبية: تحدد عدد الوجوه فقط. لا تنفذ تنعيم البشرة أو إزالة العيوب.",
                            color = Color.LightGray, fontSize = 11.sp
                        )
                        Text("الفلاتر", fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(presets) { preset ->
                                FilterChip(
                                    selected = selectedPreset == preset,
                                    onClick = { selectedPreset = preset },
                                    label = { Text(preset.title) }
                                )
                            }
                        }
                        Text("ضبط الصورة", fontWeight = FontWeight.Bold)
                        AdjustmentSlider("السطوع", brightness, -0.35f, 0.35f) { brightness = it }
                        AdjustmentSlider("التباين", contrast, 0.5f, 1.8f) { contrast = it }
                        AdjustmentSlider("التشبع", saturation, 0f, 2f) { saturation = it }
                        Text("رتوش تجريبية", fontWeight = FontWeight.Bold)
                        AdjustmentSlider("النعومة العامة", softness, 0f, 0.35f) { softness = it }
                        Text(
                            "هذا التأثير ينعّم الصورة كاملة، وليس الجلد وحده؛ قد يقلل تفاصيل العينين والشعر.",
                            color = Color.LightGray, fontSize = 11.sp
                        )
                        Text("التحويل", fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { rotationDegrees = (rotationDegrees + 90) % 360 },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.RotateRight, null)
                                Spacer(Modifier.width(5.dp))
                                Text("تدوير")
                            }
                            OutlinedButton(
                                onClick = { mirrored = !mirrored },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Flip, null)
                                Spacer(Modifier.width(5.dp))
                                Text("عكس")
                            }
                        }
                        TextButton(onClick = {
                            selectedPreset = presets.first()
                            brightness = 0f
                            contrast = 1f
                            saturation = 1f
                            rotationDegrees = 0
                            mirrored = false
                            softness = 0f
                        }, modifier = Modifier.align(Alignment.End)) {
                            Text("إعادة ضبط")
                        }
                        Button(
                            onClick = {
                                val bitmap = editedBitmap
                                if (bitmap != null) onMessage(
                                    if (onSave(bitmap)) "تم حفظ الصورة في Pictures/WinkPro"
                                    else "تعذر حفظ الصورة"
                                ) else onMessage("اختر صورة أولاً")
                            },
                            enabled = editedBitmap != null,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Violet)
                        ) {
                            Icon(Icons.Default.Save, null)
                            Spacer(Modifier.width(8.dp))
                            Text("حفظ الصورة")
                        }
                    }
                    else -> {
                        Text("حول Wink Pro", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text("الإصدار التجريبي 0.6.0", color = Color.LightGray)
                        Text("تطبيق مستقل قيد التطوير. الفلاتر الأساسية تعمل محلياً على الجهاز.")
                        Text("اكتشاف الوجوه أضيف في هذا الإصدار باستخدام ML Kit. تنعيم البشرة الموضعي وإزالة العيوب وإزالة الخلفية وتحرير الفيديو المتقدم لم تُنفذ بعد.",
                            color = Color.LightGray)
                    }
                }
            }
        }
    }
}

private fun detectFaces(
    bitmap: Bitmap,
    onSuccess: (Int) -> Unit,
    onFailure: () -> Unit
) {
    val options = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
        .build()
    val detector = FaceDetection.getClient(options)
    val image = InputImage.fromBitmap(bitmap, 0)
    detector.process(image)
        .addOnSuccessListener { faces ->
            onSuccess(faces.size)
            detector.close()
        }
        .addOnFailureListener {
            onFailure()
            detector.close()
        }
}

private object WinkProAppBitmapLoader {
    fun load(uri: Uri): Bitmap? = currentResolver?.let { resolver ->
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    }
    var currentResolver: android.content.ContentResolver? = null
}


private fun applyAdjustments(
    input: Bitmap,
    preset: FilterPreset,
    brightness: Float,
    contrast: Float,
    extraSaturation: Float,
    rotationDegrees: Int,
    mirrored: Boolean,
    softness: Float
): Bitmap {
    val saturationMatrix = ColorMatrix().apply {
        setSaturation(preset.saturation * extraSaturation)
    }
    val c = (preset.contrast * contrast).coerceIn(0.1f, 3f)
    val offset = (128f * (1f - c)) + brightness * 255f
    val toneMatrix = ColorMatrix(floatArrayOf(
        c * preset.red, 0f, 0f, 0f, offset,
        0f, c * preset.green, 0f, 0f, offset,
        0f, 0f, c * preset.blue, 0f, offset,
        0f, 0f, 0f, 1f, 0f
    ))
    saturationMatrix.postConcat(toneMatrix)
    val output = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
    Canvas(output).drawBitmap(input, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(saturationMatrix)
    })

    val softened = if (softness > 0.001f) applyGlobalSoftness(output, softness) else output
    if (rotationDegrees == 0 && !mirrored) return softened

    val transform = Matrix().apply {
        postRotate(rotationDegrees.toFloat())
        if (mirrored) postScale(-1f, 1f)
    }
    return Bitmap.createBitmap(softened, 0, 0, softened.width, softened.height, transform, true)
}

private fun applyGlobalSoftness(input: Bitmap, amount: Float): Bitmap {
    val strength = amount.coerceIn(0f, 0.35f)
    val scale = (1f - strength * 0.55f).coerceIn(0.8f, 1f)
    val small = Bitmap.createScaledBitmap(
        input, (input.width * scale).toInt().coerceAtLeast(1),
        (input.height * scale).toInt().coerceAtLeast(1), true
    )
    val softened = Bitmap.createScaledBitmap(small, input.width, input.height, true)
    val result = input.copy(Bitmap.Config.ARGB_8888, true)
    Canvas(result).drawBitmap(softened, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        alpha = (strength * 180f).toInt()
    })
    if (small !== input && !small.isRecycled) small.recycle()
    if (softened !== input && softened !== small && !softened.isRecycled) softened.recycle()
    return result
}

@Composable
private fun AdjustmentSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 13.sp)
            Text("${(value * 100).toInt()}%", color = Color.LightGray, fontSize = 12.sp)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(thumbColor = Violet, activeTrackColor = Violet)
        )
    }
}

@Composable
private fun ActionCard(title: String, subtitle: String,
                       icon: androidx.compose.ui.graphics.vector.ImageVector,
                       modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier.height(132.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, null, tint = Violet, modifier = Modifier.size(30.dp))
            Column {
                Text(title, fontWeight = FontWeight.Bold)
                Text(subtitle, color = Color.LightGray, fontSize = 12.sp)
            }
        }
    }
}
