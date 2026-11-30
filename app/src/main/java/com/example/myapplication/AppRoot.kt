package com.example.myapplication

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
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
 * Root of the app: Google sign-in, Google Calendar OAuth, camera permissions,
 * gallery photo picker, calendar launcher, text-size scaling, bottom navigation,
 * and the screen switch.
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
                            )
                            Screen.SETTINGS -> SettingsScreen(
                                vm = vm,
                                onConnectCalendar = { vm.requestCalendarAccess() },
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
                    )
                    Screen.WRAP_UP -> WrapUpScreen(vm)
                    Screen.SUCCESS -> SuccessScreen(vm, onOpenCalendar = { vm.lastSavedEvent?.let(openCalendarAt) })
                }
            }
        }
    }
}

private fun decodeBitmapFromUri(context: Context, uri: Uri): Bitmap? {
    val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        }
    } ?: return null
    val scaled = ImageCompressor.scaleDown(raw, 1600)
    if (scaled !== raw) raw.recycle()
    return scaled
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
