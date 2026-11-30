package com.example.myapplication

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Clean green-and-white Google sign-in entry screen matching Skaner Wydarzeń. */
@Composable
fun LoginScreen(
    vm: AppViewModel,
    onSignInWithGoogle: () -> Unit,
    onDemoSignIn: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppColors.SoftGreen),
                contentAlignment = Alignment.Center,
            ) {
                AppLogoIcon(size = 46.dp)
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "Social-CAL",
                style = appText(28.sp, FontWeight.Bold, AppColors.TextPrimary),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Zrób zdjęcie plakatu, aby automatycznie dodać wydarzenie do swojego kalendarza!",
                style = appText(14.5.sp, color = AppColors.TextSecondary, lineHeight = 21.sp),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            Spacer(Modifier.height(26.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = AppColors.Surface,
                shadowElevation = 3.dp,
                border = BorderStroke(1.dp, AppColors.BorderLight),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Połącz konto Google",
                        style = appText(18.sp, FontWeight.Bold, AppColors.TextPrimary),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))

                    FeatureBullet(
                        icon = Icons.Outlined.PhotoCamera,
                        title = "Zeskanuj plakat lub zrzut",
                        subtitle = "Użyj aparatu albo wybierz zdjęcie z galerii",
                    )
                    Spacer(Modifier.height(12.dp))
                    FeatureBullet(
                        icon = Icons.Outlined.AutoAwesome,
                        title = "Automatyczne rozpoznawanie",
                        subtitle = "Odczyt tytułu, daty, godziny i lokalizacji",
                    )
                    Spacer(Modifier.height(12.dp))
                    FeatureBullet(
                        icon = Icons.Outlined.EventAvailable,
                        title = "Zapis w Kalendarzu Google",
                        subtitle = "Jednym kliknięciem dodasz wydarzenie do planu",
                    )

                    Spacer(Modifier.height(22.dp))

                    GoogleSignInButton(
                        loading = vm.isSigningIn,
                        onClick = onSignInWithGoogle,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (AppConfig.ALLOW_DEMO_GOOGLE_SIGN_IN) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedGreenButton(
                            text = "Kontynuuj z kontem demo",
                            icon = Icons.Outlined.Science,
                            enabled = !vm.isSigningIn,
                            onClick = onDemoSignIn,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    vm.authError?.let { error ->
                        Spacer(Modifier.height(14.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.ErrorBg)
                                .border(1.dp, AppColors.Error.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = error,
                                style = appText(12.5.sp, color = AppColors.Error),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "Uprawnienia: calendar.events · Google OAuth 2.0",
                style = monoText(10.sp, color = AppColors.TextMuted),
                textAlign = TextAlign.Center,
            )
        }

        DebugOverlay()
    }
}

@Composable
private fun FeatureBullet(icon: ImageVector, title: String, subtitle: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.SoftGreen),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = AppColors.AccentGreen,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = appText(14.5.sp, FontWeight.SemiBold, AppColors.TextPrimary))
            Text(subtitle, style = appText(12.5.sp, color = AppColors.TextSecondary))
        }
    }
}

/** High-contrast Sign in with Google pill button with 4-color Google "G" mark. */
@Composable
private fun GoogleSignInButton(
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = CircleShape
    Surface(
        modifier = modifier
            .heightIn(min = 52.dp)
            .alpha(if (loading) 0.75f else 1f),
        shape = shape,
        color = AppColors.PrimaryGreen,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !loading, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "Logowanie...",
                    style = appText(15.sp, FontWeight.Bold, Color.White),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    GoogleGLogo(Modifier.size(16.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "Zaloguj się przez Google",
                    style = appText(15.sp, FontWeight.Bold, Color.White, letterSpacing = 0.2.sp),
                )
            }
        }
    }
}

/** Crisp vector rendering of the 4-color Google "G" mark. */
@Composable
private fun GoogleGLogo(modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawWithCache {
            val strokeWidth = size.minDimension * 0.2f
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            val topLeft = Offset(inset, inset)
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
            val barStart = Offset(size.width * 0.52f, size.height * 0.5f)
            val barEnd = Offset(size.width - inset * 0.4f, size.height * 0.5f)

            onDrawBehind {
                drawArc(
                    color = Color(0xFFEA4335),
                    startAngle = 215f,
                    sweepAngle = 105f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke,
                )
                drawArc(
                    color = Color(0xFFFBBC05),
                    startAngle = 145f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke,
                )
                drawArc(
                    color = Color(0xFF34A853),
                    startAngle = 45f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke,
                )
                drawArc(
                    color = Color(0xFF4285F4),
                    startAngle = -5f,
                    sweepAngle = 55f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke,
                )
                drawLine(
                    color = Color(0xFF4285F4),
                    start = barStart,
                    end = barEnd,
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Butt,
                )
            }
        },
    )
}
