package com.example.myapplication

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.ContextCompat
import com.example.myapplication.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Root of the app: Google sign-in, Google Calendar OAuth & provider sync, Gemini `.xml`
 * import/export pickers, camera permissions, gallery photo picker, calendar launcher,
 * text-size scaling, bottom navigation, and the screen switch.
 */
@Composable
fun AppRoot(vm: AppViewModel) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val coroutineScope = rememberCoroutineScope()
    val camera = remember { CameraController() }
    val currentScreen = vm.screen

    // --- camera permission (requested when entering the live camera screen)
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraPermissionRequested by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPermission = granted
        if (granted) {
            DebugLog.ok("PERMISSION", "Camera permission granted")
        } else {
            DebugLog.warn("PERMISSION", "Camera permission denied – shutter will use a mock image")
        }
    }
    LaunchedEffect(currentScreen) {
        if (currentScreen != Screen.LOGIN && !hasCameraPermission && !cameraPermissionRequested) {
            cameraPermissionRequested = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // --- Android Calendar permissions (used for direct Google Calendar provider sync on device accounts)
    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.READ_CALENDAR] == true &&
            grants[Manifest.permission.WRITE_CALENDAR] == true
        vm.onCalendarPermissionsResult(granted)
    }
    LaunchedEffect(vm.pendingCalendarPermissionRequest) {
        if (vm.pendingCalendarPermissionRequest) {
            vm.onCalendarPermissionRequestConsumed()
            calendarPermissionLauncher.launch(
                arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
            )
        }
    }

    // --- Gemini `.xml` import & export document pickers
    val xmlImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            vm.importEventsFromXmlUri(uri)
        } else {
            DebugLog.info("XML_IMPORT", "XML file selection cancelled")
        }
    }
    val openXmlImporter: () -> Unit = {
        xmlImportLauncher.launch(arrayOf("text/xml", "application/xml", "*/*"))
    }

    val xmlExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/xml"),
    ) { uri ->
        if (uri != null) {
            vm.exportEventsToXmlUri(uri)
        } else {
            DebugLog.info("XML_EXPORT", "XML export cancelled")
        }
    }
    val openXmlExporter: () -> Unit = {
        xmlExportLauncher.launch("social_cal_events.xml")
    }

    // --- Diagnostic debug log `.txt` file saver & Android share sheet
    val debugLogExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            vm.exportDebugLogToUri(uri)
        } else {
            DebugLog.info("LOG_EXPORT", "Debug log save cancelled")
        }
    }
    val openDebugLogExporter: () -> Unit = {
        debugLogExportLauncher.launch("social_cal_debug_${System.currentTimeMillis()}.txt")
    }
    val shareDebugLog: () -> Unit = {
        coroutineScope.launch {
            val logText = withContext(Dispatchers.IO) {
                DebugLog.readFullLogText(maxChars = 120_000)
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Social-CAL Debug Log")
                putExtra(Intent.EXTRA_TEXT, logText.ifBlank { "Brak zapisanych logów." })
            }
            runCatching {
                context.startActivity(Intent.createChooser(sendIntent, "Udostępnij logi diagnostyczne"))
            }.onFailure { e ->
                DebugLog.warn("LOG_SHARE", "Could not open share chooser: ${e.message}", e)
            }
        }
    }

    // --- Photo picker ("Wybierz z galerii")
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) {
            DebugLog.info("GALLERY", "Gallery selection cancelled")
            return@rememberLauncherForActivityResult
        }
        coroutineScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) { decodeBitmapFromUri(context, uri) }
                if (bitmap != null) {
                    Haptics.vibrate(context, vm.settings.vibrationEnabled, Haptics.Kind.TAP)
                    DebugLog.ok("GALLERY", "Loaded image from gallery (${bitmap.width}x${bitmap.height})")
                    vm.onPhotoCaptured(bitmap)
                } else {
                    vm.onCaptureFailed(IllegalStateException("Nie udało się odczytać wybranego zdjęcia."))
                }
            } catch (e: Exception) {
                vm.onCaptureFailed(e)
            }
        }
    }
    val openGalleryPicker: () -> Unit = {
        galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // --- Native Android Google Account Picker (used when GOOGLE_WEB_CLIENT_ID is not yet set)
    val deviceAccountPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val user = GoogleAuthClient.parseDeviceAccountPickerResult(result.data)
            if (user != null) {
                vm.onGoogleSignInResult(GoogleSignInResult.Success(user = user, idToken = null))
            } else {
                vm.onGoogleSignInResult(GoogleSignInResult.Error("No Google account was selected."))
            }
        } else {
            vm.onGoogleSignInResult(GoogleSignInResult.Cancelled)
        }
    }

    // --- Google Calendar OAuth consent resolution (AuthorizationClient)
    val calendarAuthLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            GoogleAuthClient.parseCalendarAuthorizationIntent(context, result.data)
                .onSuccess { token -> vm.onCalendarAuthorized(token) }
                .onFailure { e -> vm.onCalendarAuthFailed(e.message ?: "Calendar authorization failed.") }
        } else {
            vm.onCalendarAuthFailed("Google Calendar permission was declined.")
        }
    }

    LaunchedEffect(vm.pendingCalendarAuthRequest) {
        if (vm.pendingCalendarAuthRequest) {
            vm.onCalendarAuthRequestConsumed()
            if (activity == null) {
                vm.onCalendarAuthFailed("No foreground Activity available for authorization.")
            } else {
                GoogleAuthClient.requestCalendarAuthorization(
                    activity = activity,
                    onAuthorized = vm::onCalendarAuthorized,
                    onResolutionRequired = { pendingIntent ->
                        calendarAuthLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build(),
                        )
                    },
                    onError = vm::onCalendarAuthFailed,
                )
            }
        }
    }

    // --- system calendar (ADR 2)
    val calendarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        vm.onCalendarResult(result.resultCode)
    }
    val pendingIntent = vm.pendingCalendarIntent
    LaunchedEffect(pendingIntent) {
        if (pendingIntent != null) {
            vm.onCalendarIntentConsumed()
            try {
                calendarLauncher.launch(pendingIntent)
            } catch (e: ActivityNotFoundException) {
                vm.onCalendarLaunchFailed(e)
            }
        }
    }
    val openCalendarAt: (EventEntity) -> Unit = { event ->
        try {
            context.startActivity(CalendarHelper.buildViewIntent(event))
            DebugLog.ok("CALENDAR", "Opened calendar at ${event.displayDateTime}")
        } catch (e: ActivityNotFoundException) {
            vm.onCalendarLaunchFailed(e)
        }
    }
    val openSystemCalendar: () -> Unit = {
        try {
            context.startActivity(CalendarHelper.buildOpenCalendarIntent())
            DebugLog.ok("CALENDAR", "Opened system calendar")
        } catch (e: ActivityNotFoundException) {
            vm.onCalendarLaunchFailed(e)
        }
    }

    // --- flash (synchronous update via SideEffect avoids coroutine allocation)
    val desiredFlashMode = if (vm.flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
    SideEffect {
        if (camera.imageCapture.flashMode != desiredFlashMode) {
            camera.imageCapture.flashMode = desiredFlashMode
        }
    }

    BackHandler(enabled = currentScreen != Screen.SCAN && currentScreen != Screen.LOGIN) { vm.goBack() }

    // --- text size setting (50 / 100 / 150 %) applied to every text in the app
    val baseDensity = LocalDensity.current
    val textScale = vm.settings.textScale
    val scaledDensity = remember(baseDensity, textScale) {
        Density(baseDensity.density, baseDensity.fontScale * textScale)
    }

    // --- system / user-selected dark or light theme
    val systemDark = isSystemInDarkTheme()
    val useDarkTheme = when (vm.settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    // Keep system status bar & navigation bar icons readable whenever theme changes
    var lastAppliedDarkTheme by remember(activity) { mutableStateOf<Boolean?>(null) }
    SideEffect {
        if (lastAppliedDarkTheme != useDarkTheme) {
            lastAppliedDarkTheme = useDarkTheme
            val componentActivity = activity as? ComponentActivity ?: return@SideEffect
            val barStyle = if (useDarkTheme) {
                SystemBarStyle.dark(AndroidColor.TRANSPARENT)
            } else {
                SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
            }
            componentActivity.enableEdgeToEdge(
                statusBarStyle = barStyle,
                navigationBarStyle = barStyle,
            )
        }
    }

    val isTopLevelTab = currentScreen == Screen.SCAN ||
        currentScreen == Screen.HISTORY ||
        currentScreen == Screen.CALENDAR ||
        currentScreen == Screen.SETTINGS

    val capturePhoto: () -> Unit = {
        Haptics.vibrate(context, vm.settings.vibrationEnabled, Haptics.Kind.TAP)
        takePhoto(
            context = context,
            controller = camera,
            onCaptured = vm::onPhotoCaptured,
            onFailed = vm::onCaptureFailed,
        )
    }

    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalShowDebugOverlay provides vm.settings.showDebugOverlay,
    ) {
        MyApplicationTheme(darkTheme = useDarkTheme) {
            if (isTopLevelTab) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AppColors.Background),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        when (currentScreen) {
                            Screen.SCAN -> ScanHomeScreen(
                                vm = vm,
                                controller = camera,
                                hasPermission = hasCameraPermission,
                                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                onShutter = capturePhoto,
                                onPickFromGallery = openGalleryPicker,
                                onViewInCalendar = openCalendarAt,
                            )
                            Screen.HISTORY -> HistoryScreen(
                                vm = vm,
                                onViewInCalendar = openCalendarAt,
                            )
                            Screen.CALENDAR -> CalendarScreen(
                                vm = vm,
                                onViewInCalendar = openCalendarAt,
                                onOpenSystemCalendar = openSystemCalendar,
                                onSyncGoogleCalendar = { vm.syncWithGoogleCalendar() },
                                onImportXml = openXmlImporter,
                            )
                            Screen.SETTINGS -> SettingsScreen(
                                vm = vm,
                                onConnectCalendar = { vm.requestCalendarAccess() },
                                onSyncCalendar = { vm.syncWithGoogleCalendar() },
                                onImportXml = openXmlImporter,
                                onExportXml = openXmlExporter,
                                onSaveDebugLog = openDebugLogExporter,
                                onShareDebugLog = shareDebugLog,
                                onSignOut = {
                                    coroutineScope.launch {
                                        GoogleAuthClient.signOut(context)
                                        vm.signOut()
                                    }
                                },
                            )
                        }
                    }

                    DebugOverlay()

                    AppBottomNavBar(
                        currentScreen = currentScreen,
                        onSelectScan = { vm.goHome() },
                        onSelectEvents = { vm.openHistory() },
                        onSelectCalendar = { vm.openCalendarTab() },
                        onSelectSettings = { vm.openSettings() },
                    )
                }
            } else {
                when (currentScreen) {
                    Screen.LOGIN -> LoginScreen(
                        vm = vm,
                        onSignInWithGoogle = {
                            if (vm.isSigningIn) return@LoginScreen
                            vm.onGoogleSignInStarted()
                            coroutineScope.launch {
                                val result = GoogleAuthClient.signIn(activity ?: context)
                                if (result is GoogleSignInResult.UseDeviceAccountPicker) {
                                    try {
                                        deviceAccountPickerLauncher.launch(
                                            GoogleAuthClient.buildDeviceGoogleAccountPickerIntent(),
                                        )
                                    } catch (e: ActivityNotFoundException) {
                                        vm.onGoogleSignInResult(
                                            GoogleSignInResult.Error(
                                                "Google Account Picker is unavailable on this device. Use Demo Account below.",
                                                e,
                                            ),
                                        )
                                    }
                                } else {
                                    vm.onGoogleSignInResult(result)
                                }
                            }
                        },
                        onDemoSignIn = { vm.signInWithDemoGoogleAccount() },
                    )
                    Screen.CAMERA, Screen.PROCESSING, Screen.ERROR -> CameraScreen(
                        vm = vm,
                        controller = camera,
                        hasPermission = hasCameraPermission,
                        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onPickFromGallery = openGalleryPicker,
                        onShutter = capturePhoto,
                        onSaveDebugLog = openDebugLogExporter,
                        onShareDebugLog = shareDebugLog,
                    )
                    Screen.WRAP_UP -> WrapUpScreen(vm)
                    Screen.SUCCESS -> SuccessScreen(vm, onOpenCalendar = { vm.lastSavedEvent?.let(openCalendarAt) })
                }
            }
        }
    }
}

private const val GALLERY_MAX_DIMENSION_PX = 1600

/**
 * Decodes a gallery image directly at (close to) the target size instead of decoding the full
 * camera resolution first (a 50 MP photo would otherwise allocate ~200 MB before scaling).
 */
private fun decodeBitmapFromUri(context: Context, uri: Uri): Bitmap? {
    val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val largest = maxOf(info.size.width, info.size.height)
            if (largest > GALLERY_MAX_DIMENSION_PX) {
                val ratio = GALLERY_MAX_DIMENSION_PX.toFloat() / largest
                decoder.setTargetSize(
                    (info.size.width * ratio).toInt().coerceAtLeast(1),
                    (info.size.height * ratio).toInt().coerceAtLeast(1),
                )
            }
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        var sampleSize = 1
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        while (largest / (sampleSize * 2) >= GALLERY_MAX_DIMENSION_PX) sampleSize *= 2
        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        }
    } ?: return null
    val scaled = ImageCompressor.scaleDown(raw, GALLERY_MAX_DIMENSION_PX)
    if (scaled !== raw) raw.recycle()
    return scaled
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
