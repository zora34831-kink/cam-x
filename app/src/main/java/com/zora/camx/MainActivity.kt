package com.zora.camx

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private val Ink = Color(0xFF07111D)
private val Cyan = Color(0xFF79E8F5)
private val Glass = Color(0xB31A2B3A)
private val White = Color(0xFFF4FAFF)

/** Layered glass treatment: soft shadow, cool translucent gradient and a fine reflective rim. */
private fun Modifier.liquidGlass(shape: androidx.compose.ui.graphics.Shape, tint: Color = Glass): Modifier =
    this.shadow(18.dp, shape, clip = false)
        .background(
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = .17f), tint.copy(alpha = .88f), Color(0xAA52758A).copy(alpha = .42f))
            ), shape
        )
        .border(
            BorderStroke(1.dp, Brush.linearGradient(listOf(Color.White.copy(.48f), Cyan.copy(.24f), Color.White.copy(.08f)))),
            shape
        )

class MainActivity : ComponentActivity() {
    private lateinit var cameraExecutor: ExecutorService

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraExecutor = Executors.newSingleThreadExecutor()
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.decorView.systemUiVisibility = (android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        setContent { CamXApp(cameraExecutor) }
    }

    override fun onDestroy() {
        if (::cameraExecutor.isInitialized) cameraExecutor.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun CamXApp(executor: ExecutorService) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var hasMicPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.containsKey(Manifest.permission.CAMERA)) hasPermission = result[Manifest.permission.CAMERA] == true
        if (result.containsKey(Manifest.permission.RECORD_AUDIO)) hasMicPermission = result[Manifest.permission.RECORD_AUDIO] == true
    }

    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf("FOTO") }
    var zoom by remember { mutableFloatStateOf(1f) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(8f) }
    var liveReady by remember { mutableStateOf(false) }
    val uiScope = rememberCoroutineScope()
    var flash by remember { mutableStateOf(false) }
    var stabilizer by remember { mutableStateOf(true) }
    var infoOpen by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Siap mengambil gambar") }
    var livePhoto by remember { mutableStateOf(false) }
    var qualityProfile by remember { mutableStateOf("HD") }
    var qualityMenu by remember { mutableStateOf(false) }
    var gridEnabled by remember { mutableStateOf(false) }
    var timerSeconds by remember { mutableIntStateOf(0) }
    var exposureIndex by remember { mutableIntStateOf(0) }
    var useFrontCamera by remember { mutableStateOf(false) }

    fun bindCamera(view: PreviewView, useStabilizer: Boolean) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val previewBuilder = Preview.Builder()
                if (useStabilizer) {
                    Camera2Interop.Extender(previewBuilder).setCaptureRequestOption(
                        android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                        android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                    )
                }
                val preview = previewBuilder.build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val imageBuilder = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setJpegQuality(100)
                if (qualityProfile == "ULTRA HD") {
                    imageBuilder.setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                            .build()
                    )
                }
                if (qualityProfile == "HDR") {
                    Camera2Interop.Extender(imageBuilder)
                        .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_MODE,
                            android.hardware.camera2.CaptureRequest.CONTROL_MODE_USE_SCENE_MODE)
                        .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_SCENE_MODE,
                            android.hardware.camera2.CaptureRequest.CONTROL_SCENE_MODE_HDR)
                }
                val capture = imageBuilder.build()
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .build()
                val video = VideoCapture.withOutput(recorder)
                provider.unbindAll()
                val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val bound = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture, video)
                camera = bound
                imageCapture = capture
                videoCapture = video
                minZoom = bound.cameraInfo.zoomState.value?.minZoomRatio ?: 1f
                maxZoom = bound.cameraInfo.zoomState.value?.maxZoomRatio ?: 8f
                zoom = 1f
                status = "Kamera aktif"
            } catch (e: Exception) {
                status = "Kamera tidak dapat dimulai"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    LaunchedEffect(hasPermission, previewView, stabilizer, qualityProfile, useFrontCamera) {
        val view = previewView
        if (hasPermission && view != null) bindCamera(view, stabilizer)
    }

    fun takePhoto(isLive: Boolean = false) {
        val capture = imageCapture ?: return
        val name = "CAMX_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CAM X")
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()
        capture.flashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                status = if (isLive) "Live Photo tersimpan" else "Foto tersimpan"
            }
            override fun onError(exception: ImageCaptureException) {
                status = "Gagal menyimpan foto"
            }
        })
    }

    fun startVideo(live: Boolean = false) {
        val capture = videoCapture ?: return
        val name = (if (live) "LIVE_" else "VIDEO_") + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CAM X")
        }
        val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values).build()
        var pending = capture.output.prepareRecording(context, output)
        if (hasMicPermission) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> { isRecording = true; status = if (live) "Merekam Live Photo…" else "Merekam video…" }
                is VideoRecordEvent.Finalize -> {
                    isRecording = false
                    recording = null
                    status = if (event.hasError()) "Video gagal disimpan" else "Video tersimpan"
                }
            }
        }
    }

    LaunchedEffect(mode, hasPermission) {
        liveReady = false
        if (mode == "LIVE" && hasPermission) {
            delay(250)
            startVideo(true)
            delay(1600)
            liveReady = isRecording
            if (liveReady) status = "Live Photo siap — ambil gambar"
        } else if (isRecording && mode != "VIDEO") {
            recording?.stop()
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = Ink, primary = Cyan, onBackground = White)) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF142638), Ink, Color.Black)))) {
            if (hasPermission) {
                AndroidView(
                    factory = { ctx -> PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE; previewView = this } },
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(camera, minZoom, maxZoom) {
                            detectTransformGestures { _, _, zoomChange, _ ->
                                val current = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: zoom
                                val next = (current * zoomChange).coerceIn(minZoom, maxZoom)
                                camera?.cameraControl?.setZoomRatio(next)
                                zoom = next
                            }
                        }
                        .pointerInput(mode) {
                        var drag = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { _, amount -> drag += amount },
                            onDragEnd = {
                                if (kotlin.math.abs(drag) > 70f) {
                                    val modes = listOf("FOTO", "VIDEO", "LIVE")
                                    val index = modes.indexOf(mode)
                                    mode = modes[(index + if (drag < 0) 1 else modes.size - 1) % modes.size]
                                }
                                drag = 0f
                            },
                            onDragCancel = { drag = 0f }
                        )
                    }
                )
            } else {
                Column(
                    Modifier.align(Alignment.Center).fillMaxWidth().safeDrawingPadding().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 26.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.size(116.dp)
                            .background(Brush.radialGradient(listOf(Cyan.copy(.30f), Color(0x332A6175), Color.Transparent)), CircleShape)
                            .border(1.dp, Cyan.copy(.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(Modifier.size(76.dp).liquidGlass(CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Photo, contentDescription = null, tint = Cyan, modifier = Modifier.size(34.dp))
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                    Text("CAM X", color = White, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("KAMERA SIAP DIGUNAKAN", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Izinkan akses kamera agar CAM X dapat menampilkan pratinjau dan mengambil foto.",
                        color = White.copy(.76f), fontSize = 14.sp, lineHeight = 21.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    Column(
                        Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(22.dp)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Photo, contentDescription = null, tint = Cyan)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Kamera", color = White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text("Untuk pratinjau, foto, dan video.", color = White.copy(.62f), fontSize = 11.sp)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Videocam, contentDescription = null, tint = Cyan)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Mikrofon", color = White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text("Diminta nanti hanya saat merekam audio video.", color = White.copy(.62f), fontSize = 11.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    GlassButton("LANJUTKAN  →") { permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA)) }
                    Spacer(Modifier.height(12.dp))
                    Text("Izin dapat diubah kapan saja melalui Pengaturan Android.", color = White.copy(.42f), fontSize = 10.sp)
                }
            }

            if (hasPermission) {
                if (gridEnabled) {
                    Canvas(Modifier.fillMaxSize()) {
                        val lineColor = Color.White.copy(alpha = .48f)
                        for (i in 1..2) {
                            val x = size.width * i / 3f
                            val y = size.height * i / 3f
                            drawLine(lineColor, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), 1.dp.toPx())
                            drawLine(lineColor, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), 1.dp.toPx())
                        }
                    }
                }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.55f), Color.Transparent, Color.Transparent, Color.Black.copy(.78f)))))

            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("CAM X", color = White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                    Text("MOBILE CAMERA", color = Cyan.copy(.9f), fontSize = 9.sp, letterSpacing = 2.5.sp)
                }
                GlassIcon(Icons.Default.FlashAuto, "Flash") { flash = !flash }
                Spacer(Modifier.width(9.dp))
                GlassIcon(Icons.Default.Info, "Info") { infoOpen = true }
            }

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(0.6f, 1f, 2f).forEach { factor ->
                        val available = factor >= minZoom - .02f
                        val selected = kotlin.math.abs(zoom - factor) < .08f
                        Box(
                            Modifier.liquidGlass(CircleShape, if (selected) Color(0xCC1D5667) else Glass)
                                .then(if (selected) Modifier.border(1.dp, Cyan.copy(.75f), CircleShape) else Modifier)
                                .clickable(enabled = available) {
                                    val target = if (factor < minZoom) minZoom else factor
                                    camera?.cameraControl?.setZoomRatio(target)
                                    zoom = target
                                    if (!available) status = "0,6× tidak didukung perangkat ini"
                                }.padding(horizontal = 15.dp, vertical = 9.dp)
                        ) { Text(if (factor == .6f) "0,6×" else "${factor.toInt()}×", color = if (selected) Cyan else White.copy(if (available) .95f else .35f), fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("ZOOM", color = White.copy(.62f), fontSize = 9.sp, modifier = Modifier.width(42.dp))
                    Slider(value = zoom.coerceIn(minZoom, maxZoom), onValueChange = { value -> zoom = value; camera?.cameraControl?.setZoomRatio(value) }, valueRange = minZoom..maxZoom, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan, inactiveTrackColor = White.copy(.25f)))
                    Text(String.format(Locale.US, "%.1f×", zoom), color = Cyan, fontSize = 11.sp, modifier = Modifier.width(44.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassButton(if (gridEnabled) "GRID ON" else "GRID") { gridEnabled = !gridEnabled }
                    GlassButton(if (timerSeconds == 0) "TIMER OFF" else "TIMER ${timerSeconds}s") { timerSeconds = when (timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 } }
                    GlassButton(if (useFrontCamera) "DEPAN" else "BELAKANG") { useFrontCamera = !useFrontCamera }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("EV", color = White.copy(.7f), fontSize = 10.sp)
                    Slider(value = exposureIndex.toFloat(), onValueChange = { v ->
                        val range = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                        exposureIndex = v.toInt().coerceIn(range?.lower ?: -2, range?.upper ?: 2)
                        camera?.cameraControl?.setExposureCompensationIndex(exposureIndex)
                    }, valueRange = -2f..2f, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan, inactiveTrackColor = White.copy(.25f)))
                    Text(if (exposureIndex > 0) "+$exposureIndex" else "$exposureIndex", color = Cyan, fontSize = 10.sp)
                }
                Spacer(Modifier.height(17.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    GlassIcon(Icons.Default.Settings, "Stabilizer") { stabilizer = !stabilizer; status = if (stabilizer) "Stabilizer aktif (jika didukung)" else "Stabilizer nonaktif" }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Row(Modifier.animateContentSize().liquidGlass(RoundedCornerShape(30.dp)).padding(4.dp)) {
                            listOf("FOTO", "VIDEO", "LIVE").forEach { item ->
                                Box(Modifier.background(if (mode == item) Cyan.copy(.22f) else Color.Transparent, RoundedCornerShape(24.dp)).clickable { mode = item }.padding(horizontal = 14.dp, vertical = 9.dp)) {
                                    Text(item, color = if (mode == item) Cyan else White.copy(.7f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    GlassIcon(if (mode == "VIDEO") Icons.Default.Videocam else Icons.Default.Photo, "Mode") { mode = if (mode == "VIDEO") "FOTO" else "VIDEO" }
                }
                Spacer(Modifier.height(17.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Box {
                        Box(
                            Modifier.liquidGlass(RoundedCornerShape(18.dp))
                                .clickable { qualityMenu = true }
                                .padding(horizontal = 15.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(qualityProfile, color = Cyan, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                                Text("KUALITAS", color = White.copy(.65f), fontSize = 8.sp, letterSpacing = 1.sp)
                            }
                        }
                        DropdownMenu(expanded = qualityMenu, onDismissRequest = { qualityMenu = false },
                            modifier = Modifier.background(Color(0xF21A2A39))) {
                            listOf("HD", "HDR", "ULTRA HD").forEach { profile ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(profile, color = if (qualityProfile == profile) Cyan else White, fontWeight = FontWeight.Bold)
                                            Text(when (profile) {
                                                "HD" -> "Foto tajam, pemrosesan cepat"
                                                "HDR" -> "Rentang cahaya lebih luas jika didukung"
                                                else -> "Resolusi tertinggi yang tersedia"
                                            }, color = White.copy(.58f), fontSize = 10.sp)
                                        }
                                    },
                                    onClick = {
                                        qualityProfile = profile
                                        qualityMenu = false
                                        status = "Mode $profile dipilih"
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(35.dp))
                    val shutterScale by animateFloatAsState(if (isRecording) .88f else 1f, label = "shutter")
                    Box(
                        Modifier.size(82.dp).scale(shutterScale).border(3.dp, if (mode == "LIVE" && liveReady) Cyan else White, CircleShape).padding(7.dp)
                            .background(if (isRecording) Color(0xFFFF5364) else Color.White, CircleShape)
                            .clickable(enabled = hasPermission) {
                                when (mode) {
                                    "FOTO" -> {
                                        if (timerSeconds > 0) {
                                            status = "Foto dalam ${timerSeconds} detik…"
                                            uiScope.launch { delay(timerSeconds * 1000L); takePhoto() }
                                        } else takePhoto()
                                    }
                                    "VIDEO" -> if (isRecording) recording?.stop() else {
                                        if (!hasMicPermission) permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) else startVideo()
                                    }
                                    "LIVE" -> {
                                        if (liveReady && isRecording) {
                                            takePhoto(true)
                                            status = "Menyimpan Live Photo…"
                                            uiScope.launch { delay(1600); recording?.stop() }
                                            liveReady = false
                                        } else status = "Tunggu sebentar untuk merekam momen sebelum foto"
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isRecording && mode == "VIDEO") Box(Modifier.size(25.dp).background(Color.White, RoundedCornerShape(6.dp)))
                    }
                    Spacer(Modifier.width(35.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("4K / HD", color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("AUTO", color = Cyan, fontSize = 9.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(if (mode == "LIVE" && !liveReady) "MENYIAPKAN LIVE PHOTO…" else status, color = White.copy(.72f), fontSize = 11.sp)
            }

            if (infoOpen) {
                AlertDialog(
                    onDismissRequest = { infoOpen = false },
                    containerColor = Color(0xF01B2B3A),
                    titleContentColor = White,
                    textContentColor = White.copy(.78f),
                    title = { Text("CAM X", fontWeight = FontWeight.Bold) },
                    text = { Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("Info Aplikasi")
                        Text("CAM X — kamera Android dengan foto berkualitas tinggi, video HD, Live Photo, dan kontrol kamera sesuai dukungan perangkat.")
                        Divider(color = White.copy(.16f))
                        Text("Info Developer")
                        Text("Developer: ZORA")
                        Text("Package: com.zora.camx")
                        Text("Versi: 1.0.0")
                        Text("Fitur 0,6× dan stabilisasi mengikuti kemampuan hardware perangkat.")
                    } },
                    confirmButton = { TextButton(onClick = { infoOpen = false }) { Text("TUTUP", color = Cyan) } }
                )
            }
            }
        }
    }
}

@Composable
private fun GlassButton(label: String, onClick: () -> Unit) {
    Box(Modifier.liquidGlass(RoundedCornerShape(28.dp)).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 13.dp)) {
        Text(label, color = Cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@Composable
private fun GlassIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).liquidGlass(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = description, tint = White, modifier = Modifier.size(20.dp))
    }
}
