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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Ustawienia" tab: Google Account + Calendar sync, Gemini AI (.xml) configuration,
 * XML import/export, theme, text scale, vibration, and debug toggles.
 */
@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onConnectCalendar: () -> Unit,
    onSyncCalendar: () -> Unit,
    onImportXml: () -> Unit,
    onExportXml: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    onSaveDebugLog: () -> Unit = {},
    onShareDebugLog: () -> Unit = {},
) {
    val settings = vm.settings
    val context = LocalContext.current
    val user = vm.currentUser

    var apiKeyDraft by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var showApiKey by remember { mutableStateOf(false) }
    val isGeminiConfigured = GeminiConfig.isConfigured(settings.geminiApiKey)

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
            // Gemini AI (.xml) Recognition Card
            SettingsCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "GEMINI AI · ROZPOZNAWANIE ZDJĘĆ (.XML)",
                        style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.8.sp),
                    )
                    StatusPill(
                        label = when {
                            settings.useMockExtractor -> "Tryb Mock .xml"
                            isGeminiConfigured -> "Aktywne"
                            else -> "Wymaga klucza"
                        },
                        color = when {
                            settings.useMockExtractor -> AppColors.Warning
                            isGeminiConfigured -> AppColors.AccentGreen
                            else -> AppColors.Warning
                        },
                    )
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Model: ${settings.geminiModel}",
                    style = appText(16.5.sp, FontWeight.Bold, AppColors.TextPrimary),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Zdjęcie plakatu jest wysyłane do Gemini z promptem rozpoznającym treść, a odpowiedź wraca jako plik .xml z danymi wydarzenia.",
                    style = appText(13.sp, color = AppColors.TextSecondary, lineHeight = 18.sp),
                )

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppSettings.GEMINI_MODEL_OPTIONS.forEach { (modelId, shortLabel) ->
                        val selected = settings.geminiModel == modelId
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 36.dp)
                                .clip(CircleShape)
                                .background(if (selected) AppColors.PrimaryGreen else AppColors.ScanBoxBg, CircleShape)
                                .border(
                                    width = 1.dp,
                                    color = if (selected) AppColors.PrimaryGreen else AppColors.BorderLight,
                                    shape = CircleShape,
                                )
                                .clickable {
                                    settings.updateGeminiModel(modelId)
                                    Haptics.vibrate(context, settings.vibrationEnabled, Haptics.Kind.TAP)
                                }
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = shortLabel,
                                style = appText(
                                    size = 11.sp,
                                    weight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else AppColors.TextPrimary,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = "KLUCZ GEMINI API (AI STUDIO)",
                    style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.6.sp),
                )
                Spacer(Modifier.height(6.dp))

                val inputShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(inputShape)
                        .background(AppColors.FieldBg, inputShape)
                        .border(1.dp, AppColors.BorderField, inputShape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        singleLine = true,
                        visualTransformation = if (showApiKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        textStyle = appText(13.5.sp, FontWeight.Medium, AppColors.TextPrimary),
                        cursorBrush = SolidColor(AppColors.PrimaryGreen),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (apiKeyDraft.isEmpty()) {
                                    Text(
                                        text = if (isGeminiConfigured) {
                                            "Użyto klucza z local.properties / AppConfig"
                                        } else {
                                            "Wklej klucz AIza... (lub dodaj w local.properties)"
                                        },
                                        style = appText(12.5.sp, color = AppColors.TextMuted),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = if (showApiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (showApiKey) "Ukryj klucz" else "Pokaż klucz",
                        tint = AppColors.TextSecondary,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { showApiKey = !showApiKey },
                    )
                }

                if (apiKeyDraft.trim() != settings.geminiApiKey) {
                    Spacer(Modifier.height(10.dp))
                    PrimaryGreenButton(
                        text = if (apiKeyDraft.isBlank()) "WYCZYŚĆ NADPISANY KLUCZ" else "ZAPISZ KLUCZ GEMINI API",
                        icon = Icons.Outlined.AutoAwesome,
                        onClick = {
                            settings.updateGeminiApiKey(apiKeyDraft)
                            if (apiKeyDraft.isNotBlank() && settings.useMockExtractor) {
                                settings.updateUseMockExtractor(false)
                            }
                            Haptics.vibrate(context, settings.vibrationEnabled, Haptics.Kind.SUCCESS)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = AppColors.BorderLight)
                Spacer(Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedGreenButton(
                        text = "IMPORTUJ .XML",
                        icon = Icons.Outlined.UploadFile,
                        enabled = !vm.isSyncingCalendar,
                        onClick = onImportXml,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedGreenButton(
                        text = "EKSPORTUJ .XML",
                        icon = Icons.Outlined.Download,
                        enabled = vm.history.isNotEmpty(),
                        onClick = onExportXml,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (user != null) {
                SettingsCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "KONTO GOOGLE & KALENDARZ",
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

                    Spacer(Modifier.height(12.dp))
                    SettingToggleRow(
                        title = "Automatyczna synchronizacja",
                        subtitle = "Wysyłaj rozpoznane wydarzenia i pliki .xml prosto do Google Calendar",
                        checked = settings.autoSyncCalendar,
                        onCheckedChange = { enabled ->
                            settings.updateAutoSyncCalendar(enabled)
                            Haptics.vibrate(context, settings.vibrationEnabled, Haptics.Kind.TAP)
                        },
                    )

                    Spacer(Modifier.height(14.dp))
                    if (!vm.calendarAuthorized) {
                        PrimaryGreenButton(
                            text = if (vm.isAuthorizingCalendar) "ŁĄCZENIE..." else "POŁĄCZ KALENDARZ GOOGLE",
                            icon = Icons.Outlined.EventAvailable,
                            enabled = !vm.isAuthorizingCalendar,
                            onClick = onConnectCalendar,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                    }

                    PrimaryGreenButton(
                        text = if (vm.isSyncingCalendar) "SYNCHRONIZOWANIE..." else "SYNCHRONIZUJ Z GOOGLE CALENDAR",
                        icon = Icons.Outlined.CloudSync,
                        enabled = !vm.isSyncingCalendar,
                        onClick = onSyncCalendar,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    vm.syncStatusMessage?.let { status ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = status,
                            style = appText(
                                size = 12.5.sp,
                                color = if (vm.syncStatusIsError) AppColors.Error else AppColors.AccentGreen,
                            ),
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

            // History & Phone Storage Retention Card
            HistoryAndStorageLimitCard(vm = vm)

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
                    title = "Tryb offline (Mock .xml)",
                    subtitle = "Symuluj odpowiedź .xml lokalnie bez wysyłania zdjęcia do Gemini API",
                    checked = settings.useMockExtractor,
                    onCheckedChange = { enabled ->
                        settings.updateUseMockExtractor(enabled)
                        Haptics.vibrate(context, settings.vibrationEnabled, Haptics.Kind.TAP)
                    },
                )

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = AppColors.BorderLight)
                Spacer(Modifier.height(12.dp))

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

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = AppColors.BorderLight)
                Spacer(Modifier.height(12.dp))

                SettingToggleRow(
                    title = "Przykładowe wydarzenia (Debug)",
                    subtitle = "Pokaż testowe wydarzenia w aplikacji (wyłącz podczas testowania AI)",
                    checked = settings.showExampleEvents,
                    onCheckedChange = { enabled -> vm.setExampleEventsEnabled(enabled) },
                )

                Spacer(Modifier.height(10.dp))
                OutlinedGreenButton(
                    text = if (settings.showExampleEvents) {
                        "DEBUG: WYŁĄCZ PRZYKŁADOWE WYDARZENIA"
                    } else {
                        "DEBUG: WŁĄCZ PRZYKŁADOWE WYDARZENIA"
                    },
                    icon = if (settings.showExampleEvents) Icons.Outlined.DeleteOutline else Icons.Outlined.Science,
                    accent = if (settings.showExampleEvents) AppColors.Error else AppColors.AccentGreen,
                    onClick = { vm.toggleExampleEvents() },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(8.dp))
                OutlinedGreenButton(
                    text = "TEST: WCZYTAJ PRZYKŁADOWY GEMINI .XML",
                    icon = Icons.Outlined.Science,
                    enabled = !vm.isSyncingCalendar,
                    onClick = { vm.importSampleGeminiXml() },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = AppColors.BorderLight)
                Spacer(Modifier.height(12.dp))

                val logFilePath by DebugLog.logFilePath.collectAsState()
                // Size is tracked in memory by the background log writer -> zero disk I/O on the UI thread.
                val logSizeBytes by DebugLog.logSizeBytes.collectAsState()
                val logSizeKb = (logSizeBytes / 1024L).coerceAtLeast(if (logSizeBytes > 0L) 1L else 0L)

                Text(
                    text = "LOGI DIAGNOSTYCZNE I BŁĘDY (PLIK)",
                    style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.7.sp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Wszystkie kroki, nagłówki HTTP, błędy (np. 503 / 404) i ślady wyjątków są zapisywane automatycznie do pliku ($logSizeKb KB).",
                    style = appText(12.5.sp, color = AppColors.TextSecondary, lineHeight = 17.5.sp),
                )
                if (!logFilePath.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = logFilePath.orEmpty(),
                        style = monoText(10.sp, color = AppColors.TextMuted),
                    )
                }
                vm.logStatusMessage?.let { msg ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = msg,
                        style = appText(12.5.sp, FontWeight.SemiBold, AppColors.AccentGreen),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryGreenButton(
                        text = "ZAPISZ LOG (.TXT)",
                        icon = Icons.Outlined.Download,
                        onClick = onSaveDebugLog,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedGreenButton(
                        text = "UDOSTĘPNIJ",
                        icon = Icons.Outlined.Share,
                        onClick = onShareDebugLog,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedGreenButton(
                    text = "WYCZYŚĆ PLIK LOGÓW",
                    icon = Icons.Outlined.DeleteOutline,
                    accent = AppColors.Error,
                    onClick = { vm.clearDebugLogs() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text(
                text = "SILNIK: ${vm.extractorName} · SIM: ${AppConfig.SIMULATED_ERROR}",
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
private fun ScaleChip(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    fontSize: TextUnit = 14.5.sp,
    onClick: () -> Unit,
) {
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
            .padding(horizontal = 8.dp)
            .fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = appText(
                size = fontSize,
                weight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) Color.White else AppColors.TextPrimary,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private data class PendingRetentionConfirmation(
    val title: String,
    val message: String,
    val onConfirm: () -> Unit,
)

@Composable
private fun HistoryAndStorageLimitCard(vm: AppViewModel) {
    val settings = vm.settings
    val usage = vm.storageUsage
    val realEventCount = remember(vm.history, usage.realEventsCount) {
        val fromHistory = vm.history.count { !it.isExampleEvent }
        maxOf(fromHistory, usage.realEventsCount)
    }

    var pendingConfirmation by remember { mutableStateOf<PendingRetentionConfirmation?>(null) }

    pendingConfirmation?.let { dialog ->
        AlertDialog(
            onDismissRequest = { pendingConfirmation = null },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.TextPrimary,
            textContentColor = AppColors.TextSecondary,
            title = {
                Text(
                    text = dialog.title,
                    style = appText(18.sp, FontWeight.Bold, AppColors.TextPrimary),
                )
            },
            text = {
                Text(
                    text = dialog.message,
                    style = appText(14.sp, color = AppColors.TextSecondary, lineHeight = 20.sp),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val action = dialog.onConfirm
                        pendingConfirmation = null
                        action()
                    },
                ) {
                    Text(
                        text = "ZASTOSUJ",
                        style = appText(13.5.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.4.sp),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmation = null }) {
                    Text(
                        text = "ANULUJ",
                        style = appText(13.5.sp, FontWeight.SemiBold, AppColors.TextSecondary),
                    )
                }
            },
        )
    }

    fun requestEventCountLimit(limit: Int) {
        if (limit > 0 && realEventCount > limit) {
            val overflow = realEventCount - limit
            pendingConfirmation = PendingRetentionConfirmation(
                title = "Zastosować limit $limit wydarzeń?",
                message = "W historii aplikacji znajduje się obecnie $realEventCount wydarzeń. " +
                    "Zastosowanie nowego limitu spowoduje usunięcie $overflow najstarszych wydarzeń " +
                    "z aplikacji (wpisy w Kalendarzu Google pozostaną bez zmian).",
                onConfirm = { vm.applyHistoryEventLimit(limit) },
            )
        } else {
            vm.applyHistoryEventLimit(limit)
        }
    }

    fun requestStorageMbLimit(limitMb: Int) {
        val limitBytes = limitMb.toLong() * HistoryRetentionManager.BYTES_PER_MB
        if (usage.totalBytes > limitBytes && realEventCount > 0) {
            pendingConfirmation = PendingRetentionConfirmation(
                title = "Zastosować limit $limitMb MB?",
                message = "Aplikacja zajmuje obecnie ${usage.formattedTotal}. " +
                    "Aby zmieścić się w limicie $limitMb MB, wyczyszczona zostanie pamięć podręczna, " +
                    "a w razie potrzeby najstarsze wydarzenia zostaną usunięte z historii aplikacji " +
                    "(wpisy w Kalendarzu Google pozostaną bez zmian).",
                onConfirm = { vm.applyStorageMbLimit(limitMb) },
            )
        } else {
            vm.applyStorageMbLimit(limitMb)
        }
    }

    val activePillLabel = when (settings.historyLimitMode) {
        HistoryLimitMode.EVENT_COUNT -> {
            if (settings.maxHistoryEvents == AppSettings.UNLIMITED_HISTORY) {
                "Bez limitu"
            } else {
                "Maks. ${settings.maxHistoryEvents} wyd."
            }
        }
        HistoryLimitMode.STORAGE_MB -> "Maks. ${settings.maxStorageMb} MB"
    }

    val progressFraction = usage.copy(realEventsCount = realEventCount).usageFraction(
        mode = settings.historyLimitMode,
        maxEvents = settings.maxHistoryEvents,
        maxStorageMb = settings.maxStorageMb,
    )

    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "PAMIĘĆ I HISTORIA WYDARZEŃ",
                style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.8.sp),
            )
            StatusPill(
                label = activePillLabel,
                color = AppColors.AccentGreen,
            )
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = "Limit historii lub pamięci telefonu",
            style = appText(16.5.sp, FontWeight.Bold, AppColors.TextPrimary),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Po przekroczeniu wybranego limitu najstarsze wydarzenia są automatycznie usuwane z historii aplikacji (wpisy w Kalendarzu Google pozostają bez zmian).",
            style = appText(13.sp, color = AppColors.TextSecondary, lineHeight = 18.sp),
        )

        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.FieldBg)
                .border(1.dp, AppColors.BorderLight, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val countSummary = if (
                    settings.historyLimitMode == HistoryLimitMode.EVENT_COUNT &&
                    settings.maxHistoryEvents > 0
                ) {
                    "$realEventCount / ${settings.maxHistoryEvents}"
                } else {
                    "$realEventCount"
                }
                Text(
                    text = "Wydarzenia w historii: $countSummary",
                    style = appText(13.sp, FontWeight.SemiBold, AppColors.TextPrimary),
                )
                val storageSummary = if (settings.historyLimitMode == HistoryLimitMode.STORAGE_MB) {
                    "${usage.formattedTotal} / ${settings.maxStorageMb} MB"
                } else {
                    usage.formattedTotal
                }
                Text(
                    text = storageSummary,
                    style = appText(12.5.sp, FontWeight.Bold, AppColors.AccentGreen),
                )
            }

            if (progressFraction != null) {
                val barColor = if (progressFraction >= 0.85f) AppColors.Warning else AppColors.PrimaryGreen
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(AppColors.ScanBoxBg),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction.coerceIn(0.03f, 1f))
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(barColor),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = "TRYB OGRANICZANIA",
            style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.6.sp),
        )
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeChip(
                label = HistoryLimitMode.EVENT_COUNT.label,
                icon = Icons.Outlined.History,
                selected = settings.historyLimitMode == HistoryLimitMode.EVENT_COUNT,
                modifier = Modifier.weight(1f),
            ) {
                if (settings.historyLimitMode != HistoryLimitMode.EVENT_COUNT) {
                    if (settings.maxHistoryEvents > 0 && realEventCount > settings.maxHistoryEvents) {
                        requestEventCountLimit(settings.maxHistoryEvents)
                    } else {
                        vm.switchHistoryLimitMode(HistoryLimitMode.EVENT_COUNT)
                    }
                }
            }
            ThemeChip(
                label = HistoryLimitMode.STORAGE_MB.label,
                icon = Icons.Outlined.Storage,
                selected = settings.historyLimitMode == HistoryLimitMode.STORAGE_MB,
                modifier = Modifier.weight(1f),
            ) {
                if (settings.historyLimitMode != HistoryLimitMode.STORAGE_MB) {
                    requestStorageMbLimit(settings.maxStorageMb)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = AppColors.BorderLight)
        Spacer(Modifier.height(12.dp))

        if (settings.historyLimitMode == HistoryLimitMode.EVENT_COUNT) {
            Text(
                text = "MAKSYMALNA LICZBA WYDARZEŃ W HISTORII",
                style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.6.sp),
            )
            Spacer(Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSettings.EVENT_COUNT_LIMIT_OPTIONS.chunked(2).forEach { rowOptions ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowOptions.forEach { limit ->
                            val label = if (limit == AppSettings.UNLIMITED_HISTORY) {
                                "Bez limitu"
                            } else {
                                "$limit wydarzeń"
                            }
                            ScaleChip(
                                label = label,
                                selected = settings.maxHistoryEvents == limit,
                                fontSize = 13.5.sp,
                                modifier = Modifier.weight(1f),
                            ) {
                                requestEventCountLimit(limit)
                            }
                        }
                    }
                }
            }
        } else {
            Text(
                text = "MAKSYMALNE UŻYCIE PAMIĘCI TELEFONU",
                style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.6.sp),
            )
            Spacer(Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSettings.STORAGE_MB_LIMIT_OPTIONS.chunked(3).forEach { rowOptions ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowOptions.forEach { limitMb ->
                            ScaleChip(
                                label = "$limitMb MB",
                                selected = settings.maxStorageMb == limitMb,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            ) {
                                requestStorageMbLimit(limitMb)
                            }
                        }
                    }
                }
            }
        }

        vm.retentionStatusMessage?.let { msg ->
            Spacer(Modifier.height(10.dp))
            Text(
                text = msg,
                style = appText(12.5.sp, FontWeight.Medium, AppColors.AccentGreen),
            )
        }
    }
}
