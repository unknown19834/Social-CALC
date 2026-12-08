package com.example.myapplication

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myapplication.ui.theme.MyApplicationTheme
import kotlinx.coroutines.launch

private val SHEET_PEEK_HEIGHT = 68.dp

/**
 * Main "Skanuj" hub screen:
 * - Instant live CameraX viewfinder inside the large rounded camera box
 * - Direct photo capture button ("ZRÓB ZDJĘCIE") + gallery button ("WYBIERZ Z GALERII") below
 * - Slide-up "Ostatnio dodane" drawer that locks open once expanded for smooth scrolling,
 *   toggled via the arrow button in the top-right corner of the drawer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanHomeScreen(
    vm: AppViewModel,
    controller: CameraController,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onShutter: () -> Unit,
    onPickFromGallery: () -> Unit,
    onViewInCalendar: (EventEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    ScanHomeContent(
        events = vm.history,
        controller = controller,
        hasPermission = hasPermission,
        flashEnabled = vm.flashEnabled,
        showDebugErrorButton = vm.settings.showDebugErrorButton,
        showExampleEvents = vm.settings.showExampleEvents,
        onToggleFlash = vm::toggleFlash,
        onDebugError = vm::triggerDebugError,
        onToggleExampleEvents = vm::toggleExampleEvents,
        onRequestPermission = onRequestPermission,
        onShutter = onShutter,
        onPickFromGallery = onPickFromGallery,
        onEventClick = { event ->
            if (event.saved) onViewInCalendar(event) else vm.addToCalendarFromHistory(event)
        },
        onEventDelete = vm::deleteEvent,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScanHomeContent(
    events: List<EventEntity>,
    controller: CameraController?,
    hasPermission: Boolean,
    flashEnabled: Boolean,
    showDebugErrorButton: Boolean,
    onToggleFlash: () -> Unit,
    onDebugError: () -> Unit,
    onRequestPermission: () -> Unit,
    onShutter: () -> Unit,
    onPickFromGallery: () -> Unit,
    onEventClick: (EventEntity) -> Unit,
    modifier: Modifier = Modifier,
    onEventDelete: (EventEntity) -> Unit = {},
    showExampleEvents: Boolean = false,
    onToggleExampleEvents: () -> Unit = {},
    initialSheetValue: SheetValue = SheetValue.PartiallyExpanded,
) {
    val sheetState = rememberStandardBottomSheetState(
        initialValue = initialSheetValue,
        skipHiddenState = true,
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
    val coroutineScope = rememberCoroutineScope()
    val isExpanded = sheetState.currentValue == SheetValue.Expanded

    // Close the locked drawer cleanly if the user presses system Back
    BackHandler(enabled = isExpanded) {
        coroutineScope.launch { sheetState.partialExpand() }
    }

    BottomSheetScaffold(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
        scaffoldState = scaffoldState,
        containerColor = AppColors.Background,
        sheetPeekHeight = SHEET_PEEK_HEIGHT,
        // Allow sliding up when collapsed, lock once expanded so scrolling the list never glitches
        sheetSwipeEnabled = !isExpanded,
        sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        sheetContainerColor = AppColors.Surface,
        sheetShadowElevation = 10.dp,
        sheetTonalElevation = 0.dp,
        sheetDragHandle = null,
        sheetContent = {
            RecentlyAddedDrawerContent(
                events = events,
                isExpanded = isExpanded,
                onToggleExpand = {
                    coroutineScope.launch {
                        if (isExpanded) {
                            sheetState.partialExpand()
                        } else {
                            sheetState.expand()
                        }
                    }
                },
                onEventClick = onEventClick,
                onEventDelete = onEventDelete,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.Background)
                .statusBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            AppTopBar(title = "Social-CAL")

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
            ) {
                // Full-area live camera viewfinder with floating description, center shutter & right gallery trigger
                LiveCameraBox(
                    controller = controller,
                    hasPermission = hasPermission,
                    flashEnabled = flashEnabled,
                    showDebugErrorButton = showDebugErrorButton,
                    showExampleEvents = showExampleEvents,
                    onToggleFlash = onToggleFlash,
                    onDebugError = onDebugError,
                    onToggleExampleEvents = onToggleExampleEvents,
                    onRequestPermission = onRequestPermission,
                    onShutter = onShutter,
                    onPickFromGallery = onPickFromGallery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 260.dp),
                )
            }
        }
    }
}

/**
 * Maximized embedded live camera viewfinder box on the main page.
 * Displays live CameraX preview immediately, a transparent floating description at the top,
 * framing brackets, flash toggle, a centered circular shutter button, and a circular gallery
 * icon button on the right.
 */
@Composable
private fun LiveCameraBox(
    controller: CameraController?,
    hasPermission: Boolean,
    flashEnabled: Boolean,
    showDebugErrorButton: Boolean,
    showExampleEvents: Boolean,
    onToggleFlash: () -> Unit,
    onDebugError: () -> Unit,
    onToggleExampleEvents: () -> Unit,
    onRequestPermission: () -> Unit,
    onShutter: () -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    val borderColor = AppColors.PrimaryGreen
    val isLive = hasPermission && controller != null

    Box(
        modifier = modifier
            .clip(shape)
            .background(if (isLive) AppColors.CameraDarkBg else AppColors.ScanBoxBg, shape)
            .then(
                if (isLive) {
                    Modifier.border(2.dp, borderColor, shape)
                } else {
                    Modifier.drawWithCache {
                        val strokePx = 2.dp.toPx()
                        val dashPx = 10.dp.toPx()
                        val gapPx = 6.dp.toPx()
                        val radius = CornerRadius(22.dp.toPx(), 22.dp.toPx())
                        val half = strokePx / 2f
                        val topLeft = Offset(half, half)
                        val rectSize = Size(size.width - strokePx, size.height - strokePx)
                        val dashedStroke = Stroke(
                            width = strokePx,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, gapPx), 0f),
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRoundRect(
                                color = borderColor,
                                topLeft = topLeft,
                                size = rectSize,
                                cornerRadius = radius,
                                style = dashedStroke,
                            )
                        }
                    }
                },
            ),
    ) {
        if (isLive) {
            // COMPATIBLE (TextureView) clips cleanly to RoundedCornerShape and never overlaps the drawer
            CameraPreview(
                controller = controller,
                useCompatibleMode = true,
                modifier = Modifier.fillMaxSize(),
            )

            // Combined gradient scrim + viewfinder corner brackets in a single cached draw layer
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val scrimBrush = Brush.verticalGradient(
                            0f to Color(0x8808120C),
                            0.28f to Color.Transparent,
                            0.72f to Color.Transparent,
                            1f to Color(0x9908120C),
                        )
                        val left = 18.dp.toPx()
                        val right = size.width - 18.dp.toPx()
                        val top = 76.dp.toPx()
                        val bottom = size.height - 104.dp.toPx()
                        val cornerLen = 24.dp.toPx()
                        val stroke = 2.5.dp.toPx()
                        val accent = Color.White.copy(alpha = 0.88f)

                        onDrawBehind {
                            drawRect(brush = scrimBrush)
                            if (right > left && bottom > top) {
                                fun drawCorner(x0: Float, y0: Float, dx: Float, dy: Float) {
                                    drawLine(accent, Offset(x0, y0), Offset(x0 + dx, y0), stroke, StrokeCap.Round)
                                    drawLine(accent, Offset(x0, y0), Offset(x0, y0 + dy), stroke, StrokeCap.Round)
                                }
                                drawCorner(left, top, cornerLen, cornerLen)
                                drawCorner(right, top, -cornerLen, cornerLen)
                                drawCorner(left, bottom, cornerLen, -cornerLen)
                                drawCorner(right, bottom, -cornerLen, -cornerLen)
                            }
                        }
                    },
            )
        } else {

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 64.dp, bottom = 92.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CameraPlusGraphic(size = 92.dp)
                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (hasPermission) "Podgląd aparatu" else "Wymagany dostęp do aparatu",
                    style = appText(18.sp, FontWeight.SemiBold, AppColors.TextPrimary),
                    textAlign = TextAlign.Center,
                )
                if (!hasPermission) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Zezwól na dostęp do aparatu, aby skanować plakaty na żywo.",
                        style = appText(13.sp, FontWeight.Normal, AppColors.TextSecondary),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AppColors.PrimaryGreen)
                            .clickable(onClick = onRequestPermission)
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = "ZEZWÓL NA APARAT",
                            style = appText(12.sp, FontWeight.Bold, Color.White, letterSpacing = 0.4.sp),
                        )
                    }
                }
            }
        }

        // Transparent hovering description & top controls over the top of the camera area
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isLive) Color(0x6608140D) else AppColors.Surface.copy(alpha = 0.72f),
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "Zrób zdjęcie plakatu, aby automatycznie dodać wydarzenie do kalendarza!",
                        style = appText(
                            size = 12.5.sp,
                            weight = FontWeight.Medium,
                            color = if (isLive) Color.White.copy(alpha = 0.95f) else AppColors.TextPrimary,
                            lineHeight = 17.sp,
                        ),
                    )
                }

                if (isLive) {
                    Spacer(Modifier.width(8.dp))
                    CameraHudIcon(
                        icon = if (flashEnabled) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                        description = if (flashEnabled) "Lampa włączona" else "Lampa wyłączona",
                        active = flashEnabled,
                        size = 20.dp,
                        modifier = Modifier.size(40.dp),
                        onClick = onToggleFlash,
                    )
                }
            }

            if (showDebugErrorButton) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(AppColors.Warning.copy(alpha = 0.9f), CircleShape)
                            .clickable(onClick = onDebugError)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "DEBUG: BŁĄD",
                            style = appText(10.5.sp, FontWeight.Bold, Color.White, letterSpacing = 0.5.sp),
                        )
                    }

                    val examplesBg = if (showExampleEvents) {
                        AppColors.PrimaryGreen.copy(alpha = 0.92f)
                    } else {
                        Color(0xB3121B15)
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(examplesBg, CircleShape)
                            .border(
                                width = 1.dp,
                                color = if (showExampleEvents) AppColors.CameraEmerald else Color.White.copy(alpha = 0.35f),
                                shape = CircleShape,
                            )
                            .clickable(onClick = onToggleExampleEvents)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = if (showExampleEvents) "DEBUG: PRZYKŁADY [WŁ.]" else "DEBUG: PRZYKŁADY [WYŁ.]",
                            style = appText(10.5.sp, FontWeight.Bold, Color.White, letterSpacing = 0.5.sp),
                        )
                    }
                }
            }
        }

        // Bottom camera controls: circular shutter in the center, small circular gallery trigger on the right
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(horizontal = 28.dp, vertical = 16.dp),
        ) {
            CircularShutterButton(
                onClick = onShutter,
                isOverLiveCamera = isLive,
                modifier = Modifier.align(Alignment.Center),
            )

            CircularGalleryButton(
                onClick = onPickFromGallery,
                isOverLiveCamera = isLive,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

/** Small circular gallery trigger button placed to the right of the shutter button. */
@Composable
private fun CircularGalleryButton(
    onClick: () -> Unit,
    isOverLiveCamera: Boolean,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (isOverLiveCamera) Color(0x99121B15) else AppColors.Surface
    val borderColor = if (isOverLiveCamera) Color.White.copy(alpha = 0.45f) else AppColors.BorderField
    val iconTint = if (isOverLiveCamera) Color.White else AppColors.PrimaryGreen

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .border(1.5.dp, borderColor, CircleShape)
            .clickable(onClickLabel = "Wybierz z galerii", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.PhotoLibrary,
            contentDescription = "Wybierz z galerii",
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** Circular shutter trigger button that captures a photo directly. */
@Composable
private fun CircularShutterButton(
    onClick: () -> Unit,
    isOverLiveCamera: Boolean,
    modifier: Modifier = Modifier,
) {
    val ringColor = if (isOverLiveCamera) Color.White else AppColors.PrimaryGreen
    val ringFill = if (isOverLiveCamera) Color.White.copy(alpha = 0.2f) else AppColors.SoftGreen
    Box(
        modifier = modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(ringFill, CircleShape)
            .border(3.dp, ringColor, CircleShape)
            .clickable(onClickLabel = "Zrób zdjęcie", onClick = onClick)
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(AppColors.PrimaryGreen),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.PhotoCamera,
                contentDescription = "Zrób zdjęcie",
                tint = Color.White,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

/**
 * Slide-up drawer holding the "Ostatnio dodane" header and scrollable event cards.
 * Once expanded, swipe-to-dismiss is disabled so scrolling the event list is completely smooth;
 * the arrow button in the top-right corner opens and closes the drawer cleanly.
 */
@Composable
private fun RecentlyAddedDrawerContent(
    events: List<EventEntity>,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onEventClick: (EventEntity) -> Unit,
    onEventDelete: (EventEntity) -> Unit,
) {
    val drawerShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(drawerShape)
            .background(AppColors.Surface, drawerShape)
            .border(1.dp, AppColors.BorderLight, drawerShape),
    ) {
        // Peek header: drag pill (when collapsed) + title + count badge + right-corner toggle arrow
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(SHEET_PEEK_HEIGHT)
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (!isExpanded) {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(AppColors.BorderField),
                )
                Spacer(Modifier.height(8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onToggleExpand),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Ostatnio dodane",
                        style = appText(17.5.sp, FontWeight.SemiBold, AppColors.TextPrimary),
                    )
                    Spacer(Modifier.width(10.dp))
                    StatusPill(
                        label = events.size.toString(),
                        color = AppColors.AccentGreen,
                        backgroundColor = AppColors.SoftGreen,
                    )
                }

                // Dedicated right-corner open/close arrow button
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(AppColors.SoftGreen)
                        .border(1.dp, AppColors.BorderLight, CircleShape)
                        .clickable(
                            onClickLabel = if (isExpanded) "Zamknij ostatnio dodane" else "Otwórz ostatnio dodane",
                            onClick = onToggleExpand,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                        contentDescription = if (isExpanded) "Zamknij ostatnio dodane" else "Otwórz ostatnio dodane",
                        tint = AppColors.NavActiveContent,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = AppColors.BorderLight)

        // Expandable scrollable body (free from sheet drag interference when locked open)
        if (events.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = AppColors.FieldBg,
                    border = BorderStroke(1.dp, AppColors.BorderLight),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "Brak zeskanowanych wydarzeń",
                            style = appText(15.sp, FontWeight.SemiBold, AppColors.TextPrimary),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Zeskanuj pierwszy plakat, aby zapisać go tutaj.",
                            style = appText(13.5.sp, color = AppColors.TextSecondary),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(events, key = { it.id }, contentType = { "event" }) { event ->
                    EventCard(
                        event = event,
                        onClick = { onEventClick(event) },
                        onDelete = { onEventDelete(event) },
                    )
                }
            }
        }
    }
}

private val PreviewSampleEvents = listOf(
    EventEntity(
        id = 1,
        title = "Koncert Rockowy",
        date = "2026-12-12",
        time = "19:00",
        location = "Klub Muzyczny",
        saved = true,
    ),
    EventEntity(
        id = 2,
        title = "Wystawa Sztuki",
        date = "2026-12-18",
        time = "18:00",
        location = "Galeria Miejska",
        saved = true,
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ScanHomePreview() {
    MyApplicationTheme(darkTheme = false) {
        Column(Modifier.fillMaxSize()) {
            ScanHomeContent(
                events = PreviewSampleEvents,
                controller = null,
                hasPermission = true,
                flashEnabled = false,
                showDebugErrorButton = false,
                onToggleFlash = {},
                onDebugError = {},
                onRequestPermission = {},
                onShutter = {},
                onPickFromGallery = {},
                onEventClick = {},
                modifier = Modifier.weight(1f),
            )
            AppBottomNavBar(
                currentScreen = Screen.SCAN,
                onSelectScan = {},
                onSelectEvents = {},
                onSelectCalendar = {},
                onSelectSettings = {},
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ScanHomeExpandedDrawerPreview() {
    MyApplicationTheme(darkTheme = false) {
        Column(Modifier.fillMaxSize()) {
            ScanHomeContent(
                events = PreviewSampleEvents,
                controller = null,
                hasPermission = true,
                flashEnabled = false,
                showDebugErrorButton = false,
                onToggleFlash = {},
                onDebugError = {},
                onRequestPermission = {},
                onShutter = {},
                onPickFromGallery = {},
                onEventClick = {},
                initialSheetValue = SheetValue.Expanded,
                modifier = Modifier.weight(1f),
            )
            AppBottomNavBar(
                currentScreen = Screen.SCAN,
                onSelectScan = {},
                onSelectEvents = {},
                onSelectCalendar = {},
                onSelectSettings = {},
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ScanHomeDarkPreview() {
    MyApplicationTheme(darkTheme = true) {
        Column(Modifier.fillMaxSize()) {
            ScanHomeContent(
                events = PreviewSampleEvents,
                controller = null,
                hasPermission = true,
                flashEnabled = false,
                showDebugErrorButton = false,
                onToggleFlash = {},
                onDebugError = {},
                onRequestPermission = {},
                onShutter = {},
                onPickFromGallery = {},
                onEventClick = {},
                modifier = Modifier.weight(1f),
            )
            AppBottomNavBar(
                currentScreen = Screen.SCAN,
                onSelectScan = {},
                onSelectEvents = {},
                onSelectCalendar = {},
                onSelectSettings = {},
            )
        }
    }
}
