package com.example.myapplication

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val POLISH_MONTHS = listOf(
    "Styczeń", "Luty", "Marzec", "Kwiecień", "Maj", "Czerwiec",
    "Lipiec", "Sierpień", "Wrzesień", "Październik", "Listopad", "Grudzień",
)
private val POLISH_WEEKDAYS = listOf("Pn", "Wt", "Śr", "Cz", "Pt", "So", "Nd")

/**
 * "Kalendarz" tab: interactive monthly calendar marking scanned events with green dots,
 * Google Calendar synchronization + Gemini `.xml` import, day/month filtering, and direct
 * launch into the system calendar app.
 */
@Composable
fun CalendarScreen(
    vm: AppViewModel,
    onViewInCalendar: (EventEntity) -> Unit,
    onOpenSystemCalendar: () -> Unit,
    onSyncGoogleCalendar: () -> Unit,
    onImportXml: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val todayCal = remember { Calendar.getInstance() }
    val todayIso = remember {
        String.format(
            Locale.US,
            "%04d-%02d-%02d",
            todayCal.get(Calendar.YEAR),
            todayCal.get(Calendar.MONTH) + 1,
            todayCal.get(Calendar.DAY_OF_MONTH),
        )
    }

    var displayedYear by remember { mutableIntStateOf(todayCal.get(Calendar.YEAR)) }
    var displayedMonth by remember { mutableIntStateOf(todayCal.get(Calendar.MONTH)) } // 0-based
    var selectedDateIso by remember { mutableStateOf<String?>(null) }

    // Only the set of dates is needed for the green dots -> no per-date list allocations (groupBy)
    val eventDates = remember(vm.history) { vm.history.mapTo(HashSet()) { it.date } }
    val realEventsCount = remember(vm.history) { vm.history.count { !it.isExampleEvent } }
    val syncedCount = remember(vm.history) { vm.history.count { !it.isExampleEvent && it.isSyncedWithGoogle } }
    val monthPrefix = remember(displayedYear, displayedMonth) {
        String.format(Locale.US, "%04d-%02d-", displayedYear, displayedMonth + 1)
    }
    val visibleEvents = remember(vm.history, selectedDateIso, monthPrefix) {
        if (selectedDateIso != null) {
            vm.history.filter { it.date == selectedDateIso }
        } else {
            vm.history.filter { it.date.startsWith(monthPrefix) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .statusBarsPadding(),
    ) {
        AppTopBar(
            title = "Kalendarz",
            showLogo = false,
            trailing = {
                StatusPill(
                    label = if (vm.calendarAuthorized) "Google Sync" else "Lokalny",
                    color = if (vm.calendarAuthorized) AppColors.AccentGreen else AppColors.TextSecondary,
                )
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "sync_card", contentType = "sync_card") {
                GoogleCalendarSyncCard(
                    totalCount = realEventsCount,
                    syncedCount = syncedCount,
                    lastSyncMillis = vm.settings.lastCalendarSyncMillis,
                    isSyncing = vm.isSyncingCalendar,
                    statusMessage = vm.syncStatusMessage,
                    statusIsError = vm.syncStatusIsError,
                    onSyncNow = onSyncGoogleCalendar,
                    onImportXml = onImportXml,
                    onDismissStatus = vm::dismissSyncStatus,
                )
            }

            item(key = "month_card", contentType = "month_card") {
                MonthCalendarCard(
                    year = displayedYear,
                    monthZeroBased = displayedMonth,
                    todayIso = todayIso,
                    selectedDateIso = selectedDateIso,
                    eventDates = eventDates,
                    onPrevMonth = {
                        if (displayedMonth == 0) {
                            displayedMonth = 11
                            displayedYear -= 1
                        } else {
                            displayedMonth -= 1
                        }
                        selectedDateIso = null
                    },
                    onNextMonth = {
                        if (displayedMonth == 11) {
                            displayedMonth = 0
                            displayedYear += 1
                        } else {
                            displayedMonth += 1
                        }
                        selectedDateIso = null
                    },
                    onSelectDay = { iso ->
                        selectedDateIso = if (selectedDateIso == iso) null else iso
                    },
                )
            }

            item(key = "section_header", contentType = "section_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val heading = remember(selectedDateIso) {
                        if (selectedDateIso != null) {
                            "Wydarzenia: ${EventFormats.isoToDisplayDate(selectedDateIso!!) ?: selectedDateIso}"
                        } else {
                            "Wydarzenia w tym miesiącu"
                        }
                    }
                    Text(
                        text = heading,
                        style = appText(17.sp, FontWeight.SemiBold, AppColors.TextPrimary),
                    )
                    if (selectedDateIso != null) {
                        Text(
                            text = "Pokaż miesiąc",
                            style = appText(13.sp, FontWeight.SemiBold, AppColors.AccentGreen),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selectedDateIso = null }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            if (visibleEvents.isEmpty()) {
                item(key = "empty_month", contentType = "empty_month") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = AppColors.FieldBg,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = if (selectedDateIso != null) {
                                    "Brak wydarzeń w wybranym dniu"
                                } else {
                                    "Brak wydarzeń w tym miesiącu"
                                },
                                style = appText(14.5.sp, FontWeight.Medium, AppColors.TextSecondary),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                items(visibleEvents, key = { it.id }, contentType = { "event" }) { event ->
                    EventCard(
                        event = event,
                        onClick = {
                            if (event.saved) onViewInCalendar(event) else vm.addToCalendarFromHistory(event)
                        },
                        onDelete = { vm.deleteEvent(event) },
                    )
                }
            }

            item(key = "open_system_cal", contentType = "open_system_cal") {
                Spacer(Modifier.height(4.dp))
                OutlinedGreenButton(
                    text = "OTWÓRZ KALENDARZ SYSTEMOWY",
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                    onClick = onOpenSystemCalendar,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun GoogleCalendarSyncCard(
    totalCount: Int,
    syncedCount: Int,
    lastSyncMillis: Long,
    isSyncing: Boolean,
    statusMessage: String?,
    statusIsError: Boolean,
    onSyncNow: () -> Unit,
    onImportXml: () -> Unit,
    onDismissStatus: () -> Unit,
) {
    val lastSyncLabel = remember(lastSyncMillis) {
        if (lastSyncMillis <= 0L) {
            "Jeszcze nie synchronizowano"
        } else {
            "Ostatnia synchr.: ${EventFormats.format("dd.MM HH:mm", Date(lastSyncMillis))}"
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = AppColors.Surface,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, AppColors.BorderLight),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Synchronizacja Google Calendar",
                        style = appText(15.sp, FontWeight.Bold, AppColors.TextPrimary),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = lastSyncLabel,
                        style = appText(12.sp, color = AppColors.TextSecondary),
                    )
                }
                StatusPill(
                    label = "$syncedCount / $totalCount",
                    color = AppColors.AccentGreen,
                    backgroundColor = AppColors.SoftGreen,
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    color = AppColors.PrimaryGreen,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isSyncing, onClick = onSyncNow)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color.White,
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.CloudSync,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isSyncing) "SYNCHRONIZACJA..." else "SYNCHRONIZUJ",
                            style = appText(12.5.sp, FontWeight.Bold, Color.White, letterSpacing = 0.4.sp),
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = AppColors.ScanBoxBg,
                    border = BorderStroke(1.dp, AppColors.BorderField),
                ) {
                    Row(
                        modifier = Modifier
                            .clickable(enabled = !isSyncing, onClick = onImportXml)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.UploadFile,
                            contentDescription = "Importuj .xml",
                            tint = AppColors.AccentGreen,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = ".XML",
                            style = appText(12.5.sp, FontWeight.Bold, AppColors.AccentGreen),
                        )
                    }
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                val bannerBg = if (statusIsError) AppColors.ErrorBg else AppColors.SoftGreen
                val bannerFg = if (statusIsError) AppColors.Error else AppColors.AccentGreen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(bannerBg)
                        .border(1.dp, bannerFg.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = statusMessage,
                        style = appText(12.sp, FontWeight.Medium, bannerFg),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Zamknij komunikat",
                        tint = bannerFg,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable(onClick = onDismissStatus),
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthCalendarCard(
    year: Int,
    monthZeroBased: Int,
    todayIso: String,
    selectedDateIso: String?,
    eventDates: Set<String>,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectDay: (String) -> Unit,
) {
    val weeks = remember(year, monthZeroBased) { buildMonthGridWeeks(year, monthZeroBased) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = AppColors.Surface,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, AppColors.BorderLight),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(AppColors.ScanBoxBg)
                        .clickable(onClick = onPrevMonth),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Poprzedni miesiąc",
                        tint = AppColors.AccentGreen,
                    )
                }

                Text(
                    text = "${POLISH_MONTHS[monthZeroBased]} $year",
                    style = appText(17.sp, FontWeight.Bold, AppColors.TextPrimary),
                )

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(AppColors.ScanBoxBg)
                        .clickable(onClick = onNextMonth),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Następny miesiąc",
                        tint = AppColors.AccentGreen,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                POLISH_WEEKDAYS.forEach { day ->
                    Text(
                        text = day,
                        style = appText(12.sp, FontWeight.SemiBold, AppColors.TextMuted),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            weeks.forEach { week ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    week.forEach { cell ->
                        if (cell == null) {
                            Spacer(Modifier.weight(1f).aspectRatio(1f))
                        } else {
                            val isSelected = cell.iso == selectedDateIso
                            val isToday = cell.iso == todayIso
                            val hasEvent = cell.iso in eventDates

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .padding(2.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> AppColors.PrimaryGreen
                                            isToday -> AppColors.NavActivePill
                                            else -> Color.Transparent
                                        },
                                    )
                                    .clickable { onSelectDay(cell.iso) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = cell.label,
                                        style = appText(
                                            size = 13.5.sp,
                                            weight = if (isSelected || isToday || hasEvent) FontWeight.Bold else FontWeight.Normal,
                                            color = when {
                                                isSelected -> Color.White
                                                isToday -> AppColors.PrimaryGreenDark
                                                else -> AppColors.TextPrimary
                                            },
                                        ),
                                    )
                                    if (hasEvent) {
                                        Spacer(Modifier.height(2.dp))
                                        Box(
                                            Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(if (isSelected) Color.White else AppColors.AccentGreen),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class CalendarDayCell(val label: String, val iso: String)

/** Builds a Monday-first calendar week grid with preformatted ISO dates and labels. */
private fun buildMonthGridWeeks(year: Int, monthZeroBased: Int): List<List<CalendarDayCell?>> {
    val cal = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, monthZeroBased)
        set(Calendar.DAY_OF_MONTH, 1)
    }
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    // Calendar.MONDAY == 2 .. Calendar.SUNDAY == 1 -> map to 0..6 (Mon..Sun)
    val firstDayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
    val leadingBlanks = (firstDayOfWeek + 5) % 7
    val monthNumber = monthZeroBased + 1
    val cells = MutableList<CalendarDayCell?>(leadingBlanks) { null }
    for (d in 1..daysInMonth) {
        cells.add(
            CalendarDayCell(
                label = d.toString(),
                iso = String.format(Locale.US, "%04d-%02d-%02d", year, monthNumber, d),
            ),
        )
    }
    while (cells.size % 7 != 0) cells.add(null)
    return cells.chunked(7)
}
