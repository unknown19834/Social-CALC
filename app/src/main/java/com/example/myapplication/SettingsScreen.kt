package com.example.myapplication

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "Ustawienia" tab: Google Account + Calendar sync, text scale, vibration, and debug toggles. */
@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onConnectCalendar: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = vm.settings
    val context = LocalContext.current
    val user = vm.currentUser

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .statusBarsPadding(),
    ) {
        AppTopBar(title = "Ustawienia", showLogo = false)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (user != null) {
                SettingsCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "KONTO GOOGLE",
                            style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.8.sp),
                        )
                        StatusPill(
                            label = when (user.authMode) {
                                GoogleAuthMode.OAUTH -> "Google OAuth"
                                GoogleAuthMode.DEVICE_ACCOUNT -> "Google"
                                GoogleAuthMode.DEMO -> "Tryb demo"
                            },
                            color = if (user.isDemo) AppColors.Warning else AppColors.AccentGreen,
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(AppColors.PrimaryGreen),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = user.initials,
                                style = appText(17.sp, FontWeight.Bold, Color.White),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = user.displayName,
                                style = appText(16.5.sp, FontWeight.Bold, AppColors.TextPrimary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = user.email,
                                style = appText(13.sp, color = AppColors.TextSecondary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = AppColors.BorderLight)
                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Kalendarz Google", style = appText(14.sp, FontWeight.Medium, AppColors.TextSecondary))
                        StatusPill(
                            label = if (vm.calendarAuthorized) "Połączono" else "Niepołączono",
                            color = if (vm.calendarAuthorized) AppColors.AccentGreen else AppColors.Warning,
                        )
                    }

                    if (!vm.calendarAuthorized) {
                        Spacer(Modifier.height(14.dp))
                        PrimaryGreenButton(
                            text = if (vm.isAuthorizingCalendar) "ŁĄCZENIE..." else "POŁĄCZ KALENDARZ GOOGLE",
                            icon = Icons.Outlined.EventAvailable,
                            enabled = !vm.isAuthorizingCalendar,
                            onClick = onConnectCalendar,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    vm.authError?.let { error ->
                        Spacer(Modifier.height(10.dp))
                        Text(error, style = appText(12.5.sp, color = AppColors.Error))
                    }

                    Spacer(Modifier.height(14.dp))
                    OutlinedGreenButton(
                        text = "Wyloguj się",
                        icon = Icons.AutoMirrored.Outlined.Logout,
                        accent = AppColors.Error,
                        onClick = onSignOut,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Appearance card: Theme mode + Text scale
            val systemDark = isSystemInDarkTheme()
            SettingsCard {
                Text(
                    text = "WYGLĄD",
                    style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.8.sp),
                )
                Spacer(Modifier.height(6.dp))
                Text("Motyw aplikacji", style = appText(17.sp, FontWeight.Bold, AppColors.TextPrimary))
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when (settings.themeMode) {
                        ThemeMode.SYSTEM -> "Dopasowany do systemu (wykryto: ${if (systemDark) "Ciemny" else "Jasny"})"
                        ThemeMode.LIGHT -> "Wymuszony motyw jasny"
                        ThemeMode.DARK -> "Wymuszony motyw ciemny"
                    },
                    style = appText(13.sp, color = AppColors.TextSecondary),
                )
                Spacer(Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        val icon = when (mode) {
                            ThemeMode.SYSTEM -> Icons.Outlined.BrightnessAuto
                            ThemeMode.LIGHT -> Icons.Outlined.LightMode
                            ThemeMode.DARK -> Icons.Outlined.DarkMode
                        }
                        ThemeChip(
                            label = mode.label,
                            icon = icon,
                            selected = settings.themeMode == mode,
                            modifier = Modifier.weight(1f),
                        ) {
                            settings.updateThemeMode(mode)
                            Haptics.vibrate(context, settings.vibrationEnabled, Haptics.Kind.TAP)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = AppColors.BorderLight)
                Spacer(Modifier.height(14.dp))

                Text("Rozmiar tekstu", style = appText(17.sp, FontWeight.Bold, AppColors.TextPrimary))
                Spacer(Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppSettings.TEXT_SCALES.forEach { scale ->
                        ScaleChip(
                            label = "${(scale * 100).toInt()}%",
                            selected = settings.textScale == scale,
                            modifier = Modifier.weight(1f),
                        ) { settings.updateTextScale(scale) }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.FieldBg)
                        .border(1.dp, AppColors.BorderLight, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "Podgląd: Do zobaczenia na wydarzeniu!",
                        style = appText(14.5.sp, color = AppColors.TextSecondary),
                    )
                }
            }

            // Vibration card
            SettingsCard {
                SettingToggleRow(
                    title = "Wibracje",
                    subtitle = "Delikatna wibracja przy robieniu zdjęcia i zapisie",
                    checked = settings.vibrationEnabled,
                    onCheckedChange = { enabled ->
                        settings.updateVibration(enabled)
                        Haptics.vibrate(context, enabled, Haptics.Kind.TAP)
                    },
                )
            }

            // Developer / debug card
            SettingsCard {
                Text(
                    text = "OPCJE DEWELOPERSKIE",
                    style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.8.sp),
                )
                Spacer(Modifier.height(10.dp))

                SettingToggleRow(
                    title = "Konsola debugowania",
                    subtitle = "Pokaż pasek logów skanowania na dole ekranu",
                    checked = settings.showDebugOverlay,
                    onCheckedChange = { enabled ->
                        settings.updateShowDebugOverlay(enabled)
                        Haptics.vibrate(context, settings.vibrationEnabled, Haptics.Kind.TAP)
                    },
                )

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = AppColors.BorderLight)
                Spacer(Modifier.height(12.dp))

                SettingToggleRow(
                    title = "Przycisk testu błędu",
                    subtitle = "Pokaż przycisk symulacji błędu na ekranie aparatu",
                    checked = settings.showDebugErrorButton,
                    onCheckedChange = { enabled ->
                        settings.updateShowDebugErrorButton(enabled)
                        Haptics.vibrate(context, settings.vibrationEnabled, Haptics.Kind.TAP)
                    },
                )
            }

            Text(
                text = "PROTOTYP · EXTRACTOR: ${vm.extractorName} · SIM: ${AppConfig.SIMULATED_ERROR}",
                style = monoText(10.sp, color = AppColors.TextMuted),
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = AppColors.Surface,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, AppColors.BorderLight),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = appText(16.sp, FontWeight.SemiBold, AppColors.TextPrimary))
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = appText(13.sp, color = AppColors.TextSecondary))
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AppColors.PrimaryGreen,
                uncheckedThumbColor = AppColors.TextMuted,
                uncheckedTrackColor = AppColors.ScanBoxBg,
                uncheckedBorderColor = AppColors.BorderField,
            ),
        )
    }
}

@Composable
private fun ThemeChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val shape = CircleShape
    val contentColor = if (selected) Color.White else AppColors.TextPrimary
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(if (selected) AppColors.PrimaryGreen else AppColors.ScanBoxBg, shape)
            .border(
                width = 1.dp,
                color = if (selected) AppColors.PrimaryGreen else AppColors.BorderLight,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = appText(
                size = 13.sp,
                weight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ScaleChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = CircleShape
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(if (selected) AppColors.PrimaryGreen else AppColors.ScanBoxBg, shape)
            .border(
                width = 1.dp,
                color = if (selected) AppColors.PrimaryGreen else AppColors.BorderLight,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = appText(
                size = 14.5.sp,
                weight = FontWeight.Bold,
                color = if (selected) Color.White else AppColors.TextPrimary,
            ),
        )
    }
}
