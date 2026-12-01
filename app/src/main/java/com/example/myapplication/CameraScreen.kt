package com.example.myapplication

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/** Background thread for CameraX JPEG/YUV -> Bitmap decoding, scaling, and rotation (keeps UI 60fps). */
private val CAMERA_CAPTURE_EXECUTOR = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "SocialCal-CameraCapture").apply { isDaemon = true }
}

/** Holds the CameraX use case that takes photos. Created once in AppRoot. */
class CameraController {
    val imageCapture: ImageCapture = ImageCapture.Builder()
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        .build()

    /** false -> shutter uses MockImage (no camera / no permission). */
    var isBound by mutableStateOf(false)
}

/**
 * Live Camera viewfinder, LLM Processing screen, and Error overlay styled with the
 * green-and-white Skaner Wydarzeń palette.
 */
@Composable
fun CameraScreen(
    vm: AppViewModel,
    controller: CameraController,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onPickFromGallery: () -> Unit,
    onShutter: () -> Unit,
    onSaveDebugLog: () -> Unit = {},
    onShareDebugLog: () -> Unit = {},
) {
    val processing = vm.screen == Screen.PROCESSING
    val error = vm.screen == Screen.ERROR
    val liveCamera = vm.screen == Screen.CAMERA

    Box(
        Modifier
            .fillMaxSize()
            .background(AppColors.CameraDarkBg),
    ) {
        if (liveCamera && hasPermission) {
            CameraPreview(controller, Modifier.fillMaxSize())
        } else if (!processing && !error) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(AppColors.ScanBoxBg),
            )
            NoPermissionPlaceholder(
                onRequestPermission = onRequestPermission,
                onPickFromGallery = onPickFromGallery,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        // Top & bottom subtle gradient when live camera is active
        if (liveCamera && hasPermission) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CAMERA_HUD_SCRIM_BRUSH),
            )
        }

        // Frozen photo + green scan beam while analyzing poster
        if (processing) {
            vm.capturedBitmap?.let { bitmap ->
                val image = remember(bitmap) { bitmap.asImageBitmap() }
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(AppColors.CameraScrim),
            )
            GreenScanBeamOverlay()
        }

        // Emerald viewfinder brackets when camera or processing is active
        if (!error && ((liveCamera && hasPermission) || processing)) {
            ScannerFrameOverlay(
                scanning = processing,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = 28.dp, end = 28.dp, top = 84.dp, bottom = 144.dp),
            )
        }

        // Top controls bar
        if (!error) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CameraHudIcon(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    description = "Wróć",
                    enabled = true,
                ) { vm.goBack() }

                if (vm.settings.showDebugErrorButton && liveCamera) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(AppColors.Warning.copy(alpha = 0.9f), CircleShape)
                            .clickable { vm.triggerDebugError() }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = "DEBUG: TEST BŁĘDU",
                            style = appText(11.sp, FontWeight.Bold, Color.White, letterSpacing = 0.6.sp),
                        )
                    }
                } else {
                    StatusPill(
                        label = if (processing) "Analizowanie..." else "Skaner gotowy",
                        color = Color.White,
                        backgroundColor = AppColors.PrimaryGreen.copy(alpha = 0.88f),
                    )
                }

                CameraHudIcon(
                    icon = if (vm.flashEnabled) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                    description = if (vm.flashEnabled) "Lampa włączona" else "Lampa wyłączona",
                    enabled = liveCamera && hasPermission,
                    active = vm.flashEnabled,
                ) { vm.toggleFlash() }
            }
        }

        if (processing) {
            LoadingIndicator(progress = vm.scanProgress, modifier = Modifier.align(Alignment.Center))
        }

        if (liveCamera) {
            CameraBottomBar(
                modifier = Modifier.align(Alignment.BottomCenter),
                onGallery = onPickFromGallery,
                onShutter = onShutter,
                onHistory = vm::openHistory,
            )
        }

        if (error) {
            val lastErrorDetails by DebugLog.lastErrorDetails.collectAsState()
            val autoLogPath by DebugLog.logFilePath.collectAsState()
            ErrorOverlay(
                message = vm.errorMessage,
                code = vm.errorCode,
                technicalDetails = lastErrorDetails,
                autoLogFilePath = autoLogPath,
                logStatusMessage = vm.logStatusMessage,
                onSaveDebugLog = onSaveDebugLog,
                onShareDebugLog = onShareDebugLog,
                onDismiss = vm::dismissError,
            )
        }

        DebugOverlay(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (liveCamera) 118.dp else 8.dp),
        )
    }
}

/** Constant top/bottom HUD scrim (allocated once instead of on every CameraScreen recomposition). */
private val CAMERA_HUD_SCRIM_BRUSH = Brush.verticalGradient(
    0f to Color(0x8808120C),
    0.2f to Color.Transparent,
    0.74f to Color.Transparent,
    1f to Color(0xB308120C),
)

/** Crisp emerald corner brackets framing the poster. */
@Composable
private fun ScannerFrameOverlay(scanning: Boolean, modifier: Modifier = Modifier) {
    val accent = if (scanning) AppColors.CameraEmerald else Color.White
    Box(
        modifier = modifier.drawBehind {
            val cornerLen = 30.dp.toPx()
            val stroke = 3.dp.toPx()
            val w = size.width
            val h = size.height

            fun drawCorner(x0: Float, y0: Float, dx: Float, dy: Float) {
                drawLine(accent, Offset(x0, y0), Offset(x0 + dx, y0), stroke, StrokeCap.Round)
                drawLine(accent, Offset(x0, y0), Offset(x0, y0 + dy), stroke, StrokeCap.Round)
            }

            drawCorner(0f, 0f, cornerLen, cornerLen)
            drawCorner(w, 0f, -cornerLen, cornerLen)
            drawCorner(0f, h, cornerLen, -cornerLen)
            drawCorner(w, h, -cornerLen, -cornerLen)
        },
    ) {
        if (!scanning) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .clip(CircleShape)
                    .background(Color(0x990D1F14))
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "Umieść plakat w ramce",
                    style = appText(12.sp, FontWeight.Medium, Color.White),
                )
            }
        }
    }
}

/** Animated emerald scanning beam sweeping vertically while extracting poster data (draw-phase only). */
@Composable
private fun GreenScanBeamOverlay() {
    val beamColor = AppColors.CameraEmerald
    val transition = rememberInfiniteTransition(label = "scanBeam")
    val fractionState = transition.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.80f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "beamY",
    )
    Spacer(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val bandHeight = 68.dp.toPx()
                val halfBand = bandHeight / 2f
                val horizontalInset = 28.dp.toPx()
                val strokeWidth = 2.5.dp.toPx()
                val bandBrush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        beamColor.copy(alpha = 0.24f),
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = bandHeight,
                )
                onDrawBehind {
                    val y = size.height * fractionState.value
                    translate(top = y - halfBand) {
                        drawRect(
                            brush = bandBrush,
                            topLeft = Offset.Zero,
                            size = Size(size.width, bandHeight),
                        )
                    }
                    drawLine(
                        color = beamColor,
                        start = Offset(horizontalInset, y),
                        end = Offset(size.width - horizontalInset, y),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                    )
                }
            },
    )
}

@Composable
private fun CameraBottomBar(
    modifier: Modifier,
    onGallery: () -> Unit,
    onShutter: () -> Unit,
    onHistory: () -> Unit,
) {
    val dockShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    Box(
        modifier
            .fillMaxWidth()
            .clip(dockShape)
            .background(Color(0xE60B150F), dockShape)
            .navigationBarsPadding()
            .height(108.dp),
    ) {
        CameraHudIcon(
            icon = Icons.Outlined.PhotoLibrary,
            description = "Wybierz z galerii",
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 32.dp),
            size = 24.dp,
            onClick = onGallery,
        )

        // Clean white-and-green shutter button
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(78.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f), CircleShape)
                .border(3.dp, Color.White, CircleShape)
                .clickable(onClickLabel = "Zrób zdjęcie", onClick = onShutter)
                .padding(7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(AppColors.PrimaryGreen),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoCamera,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
        }

        CameraHudIcon(
            icon = Icons.Outlined.History,
            description = "Wydarzenia",
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 32.dp),
            size = 24.dp,
            onClick = onHistory,
        )
    }
}

@Composable
private fun LoadingIndicator(progress: Float, modifier: Modifier = Modifier) {
    val shownProgressState = animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 250),
        label = "scanProgress",
    )
    val trackColor = AppColors.SoftGreen
    val barColor = AppColors.PrimaryGreen

    Surface(
        modifier = modifier.padding(horizontal = 32.dp),
        shape = RoundedCornerShape(24.dp),
        color = AppColors.Surface,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, AppColors.BorderLight),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(64.dp),
                    color = barColor,
                    trackColor = trackColor,
                    strokeWidth = 4.5.dp,
                )
                AnimatedProgressPercent(shownProgressState)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Analizowanie plakatu...",
                style = appText(17.sp, FontWeight.Bold, AppColors.TextPrimary),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Odczytywanie daty, miejsca i tytułu",
                style = appText(13.sp, color = AppColors.TextSecondary),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(14.dp))
            Spacer(
                Modifier
                    .width(210.dp)
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(trackColor)
                    .drawBehind {
                        val fillWidth = size.width * shownProgressState.value.coerceAtLeast(0.05f)
                        val radius = CornerRadius(size.height / 2f, size.height / 2f)
                        drawRoundRect(
                            color = barColor,
                            size = Size(fillWidth, size.height),
                            cornerRadius = radius,
                        )
                    },
            )
        }
    }
}

@Composable
private fun AnimatedProgressPercent(progressState: State<Float>) {
    Text(
        text = "${(progressState.value * 100).roundToInt()}%",
        style = appText(14.sp, FontWeight.Bold, AppColors.AccentGreen),
    )
}

@Composable
private fun ErrorOverlay(
    message: String,
    code: String,
    technicalDetails: String?,
    autoLogFilePath: String?,
    logStatusMessage: String?,
    onSaveDebugLog: () -> Unit,
    onShareDebugLog: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showDetails by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3101914))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = AppColors.Surface,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, AppColors.BorderLight),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 24.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(AppColors.ErrorBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = "Błąd",
                        tint = AppColors.Error,
                        modifier = Modifier.size(38.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Błąd skanowania",
                    style = appText(23.sp, FontWeight.Bold, AppColors.TextPrimary),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = message,
                    style = appText(14.sp, color = AppColors.TextSecondary, lineHeight = 20.sp),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                StatusPill(
                    label = "KOD: $code",
                    color = AppColors.Error,
                    backgroundColor = AppColors.ErrorBg,
                )

                if (!technicalDetails.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (showDetails) "Ukryj szczegóły techniczne ▲" else "Pokaż szczegóły techniczne ▼",
                        style = appText(12.5.sp, FontWeight.SemiBold, AppColors.AccentGreen),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showDetails = !showDetails }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    if (showDetails) {
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.FieldBg)
                                .border(1.dp, AppColors.BorderLight, RoundedCornerShape(12.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                        ) {
                            Text(
                                text = technicalDetails,
                                style = monoText(10.5.sp, color = AppColors.TextPrimary),
                            )
                        }
                    }
                }

                if (!autoLogFilePath.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Auto-zapis logów: $autoLogFilePath",
                        style = monoText(9.5.sp, color = AppColors.TextMuted),
                        textAlign = TextAlign.Center,
                    )
                }

                if (!logStatusMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = logStatusMessage,
                        style = appText(12.5.sp, FontWeight.SemiBold, AppColors.AccentGreen),
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(Modifier.height(14.dp))
                OutlinedGreenButton(
                    text = "ZAPISZ PEŁNE LOGI (.TXT)",
                    icon = Icons.Outlined.Download,
                    onClick = onSaveDebugLog,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedGreenButton(
                    text = "UDOSTĘPNIJ LOGI",
                    icon = Icons.Outlined.Share,
                    onClick = onShareDebugLog,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(10.dp))
                PrimaryGreenButton(
                    text = "WRÓĆ DO SKANERA",
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun NoPermissionPlaceholder(
    onRequestPermission: () -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.padding(horizontal = 24.dp),
        shape = RoundedCornerShape(22.dp),
        color = AppColors.Surface,
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, AppColors.BorderLight),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(AppColors.SoftGreen),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoCamera,
                    contentDescription = null,
                    tint = AppColors.AccentGreen,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Wymagany dostęp do aparatu",
                style = appText(19.sp, FontWeight.Bold, AppColors.TextPrimary),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Zezwól na dostęp do aparatu, aby skanować plakaty na żywo, albo wybierz zdjęcie z galerii.",
                style = appText(13.5.sp, color = AppColors.TextSecondary, lineHeight = 19.sp),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            PrimaryGreenButton(
                text = "ZEZWÓL NA APARAT",
                onClick = onRequestPermission,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedGreenButton(
                text = "WYBIERZ Z GALERII",
                icon = Icons.Outlined.PhotoLibrary,
                onClick = onPickFromGallery,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Bez uprawnień przycisk migawki użyje przykładowego plakatu.",
                style = appText(11.5.sp, color = AppColors.TextMuted),
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(0.9f),
            )
        }
    }
}

@Composable
internal fun CameraPreview(
    controller: CameraController,
    modifier: Modifier = Modifier,
    useCompatibleMode: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = context as? LifecycleOwner
    val previewView = remember(context, useCompatibleMode) {
        PreviewView(context).apply {
            if (useCompatibleMode) {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        var provider: ProcessCameraProvider? = null
        var disposed = false

        if (lifecycleOwner == null) {
            DebugLog.fail("CAMERA", "No LifecycleOwner – camera cannot be started")
        } else {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (disposed) return@addListener
                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    val preview = Preview.Builder().build()
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        controller.imageCapture,
                    )
                    controller.isBound = true
                    DebugLog.ok("CAMERA", "Back camera started (preview + capture)")
                } catch (e: Exception) {
                    controller.isBound = false
                    DebugLog.fail("CAMERA", "Could not start camera: ${e.message}", e)
                }
            }, ContextCompat.getMainExecutor(context))
        }

        onDispose {
            disposed = true
            provider?.unbindAll()
            controller.isBound = false
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

/** Takes a photo (or returns a mock image when the camera is unavailable). */
fun takePhoto(
    context: Context,
    controller: CameraController,
    onCaptured: (Bitmap) -> Unit,
    onFailed: (Throwable) -> Unit,
) {
    if (!controller.isBound) {
        DebugLog.warn("CAPTURE", "Camera not available – using MOCK image")
        onCaptured(MockImage.create())
        return
    }
    DebugLog.info("CAPTURE", "Taking picture...")
    val mainExecutor = ContextCompat.getMainExecutor(context)
    controller.imageCapture.takePicture(
        CAMERA_CAPTURE_EXECUTOR,
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bitmap = try {
                    rotateAndScale(image.toBitmap(), image.imageInfo.rotationDegrees)
                } catch (e: Exception) {
                    mainExecutor.execute { onFailed(e) }
                    return
                } finally {
                    image.close()
                }
                mainExecutor.execute { onCaptured(bitmap) }
            }

            override fun onError(exception: ImageCaptureException) {
                mainExecutor.execute { onFailed(exception) }
            }
        },
    )
}

/**
 * Scales down to at most 1600 px and applies EXIF/sensor rotation in a single [Matrix] pass,
 * avoiding an extra intermediate [Bitmap] allocation when rotation is non-zero.
 */
private fun rotateAndScale(source: Bitmap, rotationDegrees: Int): Bitmap {
    val maxDim = 1600
    val largest = max(source.width, source.height)
    val needsScale = largest > maxDim
    val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
    if (!needsScale && normalizedRotation == 0) return source

    val matrix = Matrix().apply {
        if (needsScale) {
            val ratio = maxDim.toFloat() / largest
            postScale(ratio, ratio)
        }
        if (normalizedRotation != 0) {
            postRotate(normalizedRotation.toFloat())
        }
    }
    val transformed = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    if (transformed !== source) source.recycle()
    return transformed
}
