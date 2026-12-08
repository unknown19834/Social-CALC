package com.example.myapplication

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.LocalActivity
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Complete color palette for Social-CAL, with dedicated Light and Dark variants. */
@Immutable
data class AppPalette(
    val background: Color,
    val surface: Color,
    val scanBoxBg: Color,
    val navBarBg: Color,
    val navActivePill: Color,
    val navActiveContent: Color,
    val fieldBg: Color,
    val softGreen: Color,
    val primaryGreen: Color,
    val primaryGreenDark: Color,
    val accentGreen: Color,
    val lightGreen: Color,
    val cameraEmerald: Color,
    val iconMuted: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val borderLight: Color,
    val borderField: Color,
    val warning: Color,
    val warningBg: Color,
    val error: Color,
    val errorBg: Color,
    val cameraDarkBg: Color,
    val cameraScrim: Color,
)

val LightAppPalette = AppPalette(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    scanBoxBg = Color(0xFFEBF2ED),
    navBarBg = Color(0xFFEBF1EC),
    navActivePill = Color(0xFFC3E3CB),
    navActiveContent = Color(0xFF0D6E33),
    fieldBg = Color(0xFFF3F7F4),
    softGreen = Color(0xFFE3F2E7),
    primaryGreen = Color(0xFF0D6E33),
    primaryGreenDark = Color(0xFF095226),
    accentGreen = Color(0xFF1E8244),
    lightGreen = Color(0xFF47A866),
    cameraEmerald = Color(0xFF2ECC71),
    iconMuted = Color(0xFF7D9889),
    textPrimary = Color(0xFF111814),
    textSecondary = Color(0xFF45534B),
    textMuted = Color(0xFF77857D),
    borderLight = Color(0xFFE1E8E3),
    borderField = Color(0xFFD3DFD7),
    warning = Color(0xFFD97706),
    warningBg = Color(0xFFFEF3C7),
    error = Color(0xFFC62828),
    errorBg = Color(0xFFFDECEC),
    cameraDarkBg = Color(0xFF0A100D),
    cameraScrim = Color(0xB309110D),
)

val DarkAppPalette = AppPalette(
    background = Color(0xFF0E1411),
    surface = Color(0xFF161F1A),
    scanBoxBg = Color(0xFF18251E),
    navBarBg = Color(0xFF141D18),
    navActivePill = Color(0xFF1F4A2F),
    navActiveContent = Color(0xFF86EFAC),
    fieldBg = Color(0xFF121A16),
    softGreen = Color(0xFF1B3324),
    primaryGreen = Color(0xFF1A8443),
    primaryGreenDark = Color(0xFFA6E8BC),
    accentGreen = Color(0xFF4ADE80),
    lightGreen = Color(0xFF5CD685),
    cameraEmerald = Color(0xFF34D399),
    iconMuted = Color(0xFF6E8C7A),
    textPrimary = Color(0xFFEDF4EF),
    textSecondary = Color(0xFFA8B8AE),
    textMuted = Color(0xFF7C8E83),
    borderLight = Color(0xFF26352C),
    borderField = Color(0xFF2F4237),
    warning = Color(0xFFFBBF24),
    warningBg = Color(0xFF36280E),
    error = Color(0xFFF87171),
    errorBg = Color(0xFF38181A),
    cameraDarkBg = Color(0xFF080D0A),
    cameraScrim = Color(0xBF060B08),
)

val LocalAppPalette = staticCompositionLocalOf { LightAppPalette }

/** Theme-aware color accessor backed by [LocalAppPalette] (switches automatically between Light & Dark). */
object AppColors {
    val Background: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.background
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.surface
    val ScanBoxBg: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.scanBoxBg
    val NavBarBg: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.navBarBg
    val NavActivePill: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.navActivePill
    val NavActiveContent: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.navActiveContent
    val FieldBg: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.fieldBg
    val SoftGreen: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.softGreen

    val PrimaryGreen: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.primaryGreen
    val PrimaryGreenDark: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.primaryGreenDark
    val AccentGreen: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.accentGreen
    val LightGreen: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.lightGreen
    val CameraEmerald: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.cameraEmerald
    val IconMuted: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.iconMuted

    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.textSecondary
    val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.textMuted

    val BorderLight: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.borderLight
    val BorderField: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.borderField

    val Warning: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.warning
    val WarningBg: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.warningBg
    val Error: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.error
    val ErrorBg: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.errorBg

    val CameraDarkBg: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.cameraDarkBg
    val CameraScrim: Color @Composable @ReadOnlyComposable get() = LocalAppPalette.current.cameraScrim
}

/** Clean sans-serif text style across the app. */
@Composable
fun appText(
    size: TextUnit,
    weight: FontWeight = FontWeight.Normal,
    color: Color = AppColors.TextPrimary,
    letterSpacing: TextUnit = 0.sp,
    lineHeight: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    color = color,
    fontSize = size,
    fontWeight = weight,
    fontFamily = FontFamily.SansSerif,
    letterSpacing = letterSpacing,
    lineHeight = lineHeight,
)

/** Compact monospace style for technical captions and debug logs. */
@Composable
fun monoText(
    size: TextUnit,
    weight: FontWeight = FontWeight.Medium,
    color: Color = AppColors.TextMuted,
    letterSpacing: TextUnit = 0.4.sp,
): TextStyle = TextStyle(
    color = color,
    fontSize = size,
    fontWeight = weight,
    fontFamily = FontFamily.Monospace,
    letterSpacing = letterSpacing,
)

/** Overlapping dual-tone green rounded squares brand mark from the top bar. */
@Composable
fun AppLogoIcon(modifier: Modifier = Modifier, size: Dp = 30.dp) {
    val lightGreen = AppColors.LightGreen
    val primaryGreen = AppColors.PrimaryGreen

    Spacer(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val sq = w * 0.66f
                val r = CornerRadius(w * 0.16f, w * 0.16f)
                val path = Path().apply {
                    moveTo(w * 0.28f, h * 0.56f)
                    cubicTo(
                        w * 0.28f, h * 0.36f,
                        w * 0.72f, h * 0.36f,
                        w * 0.72f, h * 0.62f,
                    )
                }
                val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round)
                val topRightPos = Offset(w - sq, 0f)
                val bottomLeftPos = Offset(0f, h - sq)
                val sqSize = Size(sq, sq)
                onDrawBehind {
                    drawRoundRect(
                        color = lightGreen,
                        topLeft = topRightPos,
                        size = sqSize,
                        cornerRadius = r,
                    )
                    drawRoundRect(
                        color = primaryGreen,
                        topLeft = bottomLeftPos,
                        size = sqSize,
                        cornerRadius = r,
                    )
                    drawPath(
                        path = path,
                        color = Color.White,
                        style = stroke,
                    )
                }
            },
    )
}

/** Large muted sage-green camera with bottom-right plus badge for the dashed scan dropzone. */
@Composable
fun CameraPlusGraphic(modifier: Modifier = Modifier, size: Dp = 88.dp) {
    val tint = AppColors.IconMuted
    val cutout = AppColors.ScanBoxBg

    Spacer(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height

                val bumpPath = Path().apply {
                    moveTo(w * 0.30f, h * 0.24f)
                    lineTo(w * 0.36f, h * 0.12f)
                    lineTo(w * 0.58f, h * 0.12f)
                    lineTo(w * 0.64f, h * 0.24f)
                    close()
                }
                val bodyTopLeft = Offset(w * 0.08f, h * 0.22f)
                val bodySize = Size(w * 0.78f, h * 0.56f)
                val bodyRadius = CornerRadius(w * 0.11f, w * 0.11f)
                val flashCenter = Offset(w * 0.74f, h * 0.34f)
                val flashRadius = w * 0.032f
                val lensCenter = Offset(w * 0.47f, h * 0.50f)
                val lensOuterRadius = w * 0.17f
                val lensInnerRadius = w * 0.11f
                val badgeCenter = Offset(w * 0.77f, h * 0.73f)
                val badgeRadius = w * 0.16f
                val badgeCutoutRadius = badgeRadius + (w * 0.04f)
                val arm = badgeRadius * 0.48f
                val stroke = w * 0.042f
                val hStart = Offset(badgeCenter.x - arm, badgeCenter.y)
                val hEnd = Offset(badgeCenter.x + arm, badgeCenter.y)
                val vStart = Offset(badgeCenter.x, badgeCenter.y - arm)
                val vEnd = Offset(badgeCenter.x, badgeCenter.y + arm)

                onDrawBehind {
                    drawPath(bumpPath, color = tint)
                    drawRoundRect(
                        color = tint,
                        topLeft = bodyTopLeft,
                        size = bodySize,
                        cornerRadius = bodyRadius,
                    )
                    drawCircle(color = cutout, radius = flashRadius, center = flashCenter)
                    drawCircle(color = cutout, radius = lensOuterRadius, center = lensCenter)
                    drawCircle(color = tint, radius = lensInnerRadius, center = lensCenter)
                    drawCircle(color = cutout, radius = badgeCutoutRadius, center = badgeCenter)
                    drawCircle(color = tint, radius = badgeRadius, center = badgeCenter)
                    drawLine(color = cutout, start = hStart, end = hEnd, strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(color = cutout, start = vStart, end = vEnd, strokeWidth = stroke, cap = StrokeCap.Round)
                }
            },
    )
}

/** Clean top bar with brand logo (or back arrow) and title. */
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    showLogo: Boolean = true,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AppColors.ScanBoxBg)
                    .clickable(onClickLabel = "Wróć", onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Wróć",
                    tint = AppColors.TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
        } else if (showLogo) {
            AppLogoIcon(size = 28.dp)
            Spacer(Modifier.width(12.dp))
        }

        Text(
            text = title,
            style = appText(22.sp, FontWeight.SemiBold, AppColors.TextPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/** Primary pill-shaped forest green CTA button matching the reference mockup. */
@Composable
fun PrimaryGreenButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val shape = CircleShape
    Surface(
        modifier = modifier
            .heightIn(min = 52.dp)
            .alpha(if (enabled) 1f else 0.5f),
        shape = shape,
        color = AppColors.PrimaryGreen,
        shadowElevation = if (enabled) 2.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = text,
                style = appText(14.sp, FontWeight.Bold, Color.White, letterSpacing = 0.5.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Secondary clean outlined pill button adapted for both light and dark surfaces. */
@Composable
fun OutlinedGreenButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accent: Color = AppColors.AccentGreen,
    enabled: Boolean = true,
) {
    val shape = CircleShape
    Surface(
        modifier = modifier
            .heightIn(min = 50.dp)
            .alpha(if (enabled) 1f else 0.5f),
        shape = shape,
        color = AppColors.Surface,
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = text,
                style = appText(14.sp, FontWeight.SemiBold, accent, letterSpacing = 0.3.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Circular dark-frosted icon button used over the live camera preview. */
@Composable
fun CameraHudIcon(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    size: Dp = 22.dp,
    onClick: () -> Unit,
) {
    val bg = if (active) AppColors.PrimaryGreen else Color(0x99121B15)
    val borderColor = if (active) AppColors.CameraEmerald else Color.White.copy(alpha = 0.28f)
    val tint = if (!enabled) Color.White.copy(alpha = 0.4f) else Color.White

    Box(
        modifier = modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(1.dp, borderColor, CircleShape)
            .clickable(enabled = enabled, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(size),
        )
    }
}

/** Subtle status badge pill. */
@Composable
fun StatusPill(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    backgroundColor: Color = color.copy(alpha = 0.14f),
) {
    val shape = CircleShape
    Row(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor, shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = appText(11.sp, FontWeight.SemiBold, color, letterSpacing = 0.3.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val EVENT_CARD_SHAPE = RoundedCornerShape(16.dp)
private val STATUS_BADGE_SHAPE = RoundedCornerShape(8.dp)
private val THUMBNAIL_SHAPE = RoundedCornerShape(12.dp)
private val NAV_ITEM_SHAPE = RoundedCornerShape(14.dp)
private val DEBUG_OVERLAY_SHAPE = RoundedCornerShape(10.dp)

/**
 * Elevated event card matching the "Ostatnio dodane" cards in both light and dark modes:
 * left poster thumbnail + bold title + date/time + green location pin & "Dodano" / "Dodaj" status.
 */
@Composable
fun EventCard(
    event: EventEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDelete: (() -> Unit)? = null,
) {
    val canDelete = !event.isExampleEvent && onDelete != null
    var confirmDelete by remember(event.id) { mutableStateOf(false) }

    if (confirmDelete && canDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.TextPrimary,
            textContentColor = AppColors.TextSecondary,
            title = {
                Text(
                    text = "Usunąć wydarzenie?",
                    style = appText(18.sp, FontWeight.Bold, AppColors.TextPrimary),
                )
            },
            text = {
                val extraInfo = if (event.isSyncedWithGoogle) {
                    " Zostanie również usunięte z Kalendarza Google (jeśli jest dostępne połączenie / uprawnienia)."
                } else {
                    ""
                }
                Text(
                    text = "Czy na pewno chcesz usunąć „${event.title}” z listy rozpoznanych wydarzeń?$extraInfo",
                    style = appText(14.sp, color = AppColors.TextSecondary, lineHeight = 20.sp),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete.invoke()
                    },
                ) {
                    Text(
                        text = "USUŃ",
                        style = appText(13.5.sp, FontWeight.Bold, AppColors.Error, letterSpacing = 0.4.sp),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(
                        text = "ANULUJ",
                        style = appText(13.5.sp, FontWeight.SemiBold, AppColors.TextSecondary),
                    )
                }
            },
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = EVENT_CARD_SHAPE,
        color = AppColors.Surface,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, AppColors.BorderLight),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EventPosterThumbnail(
                path = event.thumbnailPath,
                title = event.title,
                modifier = Modifier.size(72.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = event.title,
                        style = appText(16.sp, FontWeight.Bold, AppColors.TextPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (canDelete) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(AppColors.ErrorBg)
                                .clickable(
                                    onClickLabel = "Usuń wydarzenie",
                                    onClick = { confirmDelete = true },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Usuń wydarzenie",
                                tint = AppColors.Error,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = event.cardDateTime,
                    style = appText(14.sp, FontWeight.Normal, AppColors.TextSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (event.location.isNotBlank()) {
                        Icon(
                            imageVector = Icons.Filled.LocationOn,
                            contentDescription = null,
                            tint = AppColors.AccentGreen,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = event.location,
                            style = appText(13.5.sp, FontWeight.Normal, AppColors.TextSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    Spacer(Modifier.width(8.dp))

                    if (event.isExampleEvent) {
                        Box(
                            modifier = Modifier
                                .clip(STATUS_BADGE_SHAPE)
                                .background(AppColors.ScanBoxBg)
                                .border(1.dp, AppColors.BorderField, STATUS_BADGE_SHAPE)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "PRZYKŁAD",
                                style = appText(10.5.sp, FontWeight.Bold, AppColors.TextSecondary, letterSpacing = 0.3.sp),
                                maxLines = 1,
                            )
                        }
                    } else if (event.isSyncedWithGoogle) {
                        Text(
                            text = "Google Cal ✓",
                            style = appText(12.5.sp, FontWeight.SemiBold, AppColors.AccentGreen),
                            maxLines = 1,
                        )
                    } else if (event.saved) {
                        Text(
                            text = "Dodano",
                            style = appText(13.5.sp, FontWeight.Medium, AppColors.AccentGreen),
                            maxLines = 1,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(STATUS_BADGE_SHAPE)
                                .background(AppColors.WarningBg)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "Dodaj",
                                style = appText(12.sp, FontWeight.SemiBold, AppColors.Warning),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private val THUMBNAIL_CACHE = LruCache<String, ImageBitmap>(48)

internal fun evictCachedThumbnail(path: String?) {
    if (!path.isNullOrBlank()) {
        THUMBNAIL_CACHE.remove(path)
    }
}

private val POSTER_PALETTES = listOf(
    listOf(Color(0xFF1F3B2C), Color(0xFF0D6E33)),
    listOf(Color(0xFF2B4C3B), Color(0xFF47A866)),
    listOf(Color(0xFF3A2D4C), Color(0xFF7A4E7A)),
    listOf(Color(0xFF1E3A5F), Color(0xFF2E7D6B)),
    listOf(Color(0xFF5A3825), Color(0xFFB56E3B)),
)

private val POSTER_ICONS by lazy {
    listOf(
        Icons.Outlined.MusicNote,
        Icons.Outlined.Palette,
        Icons.Outlined.LocalActivity,
        Icons.Outlined.Event,
    )
}

/**
 * Displays the saved poster thumbnail bitmap (decoded asynchronously off the main thread
 * and cached in memory), or a tasteful stylized mini-poster graphic when no photo file exists.
 */
@Composable
fun EventPosterThumbnail(
    path: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val cachedBitmap = remember(path) { path?.let { THUMBNAIL_CACHE.get(it) } }
    val bitmap by produceState(initialValue = cachedBitmap, key1 = path) {
        if (value == null && path != null) {
            value = withContext(Dispatchers.IO) {
                decodeThumbnailBitmap(path)?.also { THUMBNAIL_CACHE.put(path, it) }
            }
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .clip(THUMBNAIL_SHAPE)
                .border(1.dp, AppColors.BorderLight, THUMBNAIL_SHAPE),
        )
    } else {
        val hash = abs(title.hashCode())
        val colors = POSTER_PALETTES[hash % POSTER_PALETTES.size]
        val icon = POSTER_ICONS[hash % POSTER_ICONS.size]
        val gradient = remember(colors) { Brush.linearGradient(colors) }

        Box(
            modifier = modifier
                .clip(THUMBNAIL_SHAPE)
                .background(gradient),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.size(30.dp),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.25f))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = title.take(10).uppercase(),
                    style = appText(7.5.sp, FontWeight.Bold, Color.White.copy(alpha = 0.92f), letterSpacing = 0.4.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

/** 4-tab bottom navigation bar matching the reference design (Skanuj, Wydarzenia, Kalendarz, Ustawienia). */
@Composable
fun AppBottomNavBar(
    currentScreen: Screen,
    onSelectScan: () -> Unit,
    onSelectEvents: () -> Unit,
    onSelectCalendar: () -> Unit,
    onSelectSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.NavBarBg),
    ) {
        HorizontalDivider(thickness = 1.dp, color = AppColors.BorderLight)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavTabItem(
                label = "Skanuj",
                icon = if (currentScreen == Screen.SCAN) Icons.Filled.PhotoCamera else Icons.Outlined.PhotoCamera,
                selected = currentScreen == Screen.SCAN,
                onClick = onSelectScan,
                modifier = Modifier.weight(1f),
            )
            NavTabItem(
                label = "Wydarzenia",
                icon = Icons.Outlined.CalendarToday,
                selected = currentScreen == Screen.HISTORY,
                onClick = onSelectEvents,
                modifier = Modifier.weight(1f),
            )
            NavTabItem(
                label = "Kalendarz",
                icon = Icons.Outlined.CalendarMonth,
                selected = currentScreen == Screen.CALENDAR,
                onClick = onSelectCalendar,
                modifier = Modifier.weight(1f),
            )
            NavTabItem(
                label = "Ustawienia",
                icon = Icons.Outlined.Settings,
                selected = currentScreen == Screen.SETTINGS,
                onClick = onSelectSettings,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NavTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = if (selected) AppColors.NavActiveContent else AppColors.TextSecondary
    Column(
        modifier = modifier
            .clip(NAV_ITEM_SHAPE)
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .width(60.dp)
                .height(32.dp)
                .clip(CircleShape)
                .background(if (selected) AppColors.NavActivePill else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = appText(
                size = 11.5.sp,
                weight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun decodeThumbnailBitmap(path: String): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    var sampleSize = 1
    val maxDim = AppConfig.THUMBNAIL_MAX_DIMENSION_PX
    val largest = maxOf(bounds.outWidth, bounds.outHeight)
    while (largest / (sampleSize * 2) >= maxDim) sampleSize *= 2
    // Poster thumbnails are opaque JPEGs -> RGB_565 halves RAM and GPU texture upload bandwidth
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    BitmapFactory.decodeFile(path, options)?.asImageBitmap()
}.getOrNull()

/** Controls visibility of [DebugOverlay] across all screens (configured in Settings). */
val LocalShowDebugOverlay = compositionLocalOf { AppConfig.SHOW_DEBUG_OVERLAY }

/** Last pipeline messages on screen (toggleable in Settings). */
@Composable
fun DebugOverlay(modifier: Modifier = Modifier) {
    if (!LocalShowDebugOverlay.current) return
    val lines by DebugLog.lines.collectAsState()
    if (lines.isEmpty()) return
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(DEBUG_OVERLAY_SHAPE)
            .background(Color(0xE816201A), DEBUG_OVERLAY_SHAPE)
            .border(1.dp, AppColors.PrimaryGreen.copy(alpha = 0.45f), DEBUG_OVERLAY_SHAPE)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        val startIndex = (lines.size - 3).coerceAtLeast(0)
        for (i in startIndex until lines.size) {
            val line = lines[i]
            Text(
                text = line,
                color = when {
                    line.startsWith(DebugLog.FAIL) -> Color(0xFFFF8A80)
                    line.startsWith(DebugLog.WARN) -> Color(0xFFFFD180)
                    line.startsWith(DebugLog.OK) -> Color(0xFF81C784)
                    else -> Color(0xFFCFE0D5)
                },
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
