package com.example.myapplication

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

private enum class EventsFilter(val label: String) {
    ALL("Wszystkie"),
    SAVED("Dodane"),
    UNSAVED("Do dodania"),
}

/** "Wydarzenia" tab – full list of scanned events from Room with status filters. */
@Composable
fun HistoryScreen(
    vm: AppViewModel,
    onViewInCalendar: (EventEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedFilter by remember { mutableStateOf(EventsFilter.ALL) }
    val filteredEvents = remember(vm.history, selectedFilter) {
        when (selectedFilter) {
            EventsFilter.ALL -> vm.history
            EventsFilter.SAVED -> vm.history.filter { it.saved }
            EventsFilter.UNSAVED -> vm.history.filter { !it.saved }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .statusBarsPadding(),
    ) {
        AppTopBar(
            title = "Wydarzenia",
            showLogo = false,
            trailing = {
                val pillLabel = if (
                    vm.settings.historyLimitMode == HistoryLimitMode.EVENT_COUNT &&
                    vm.settings.maxHistoryEvents > 0 &&
                    !vm.settings.showExampleEvents
                ) {
                    "${vm.history.size}/${vm.settings.maxHistoryEvents}"
                } else {
                    "${vm.history.size}"
                }
                StatusPill(
                    label = pillLabel,
                    color = AppColors.AccentGreen,
                    backgroundColor = AppColors.SoftGreen,
                )
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EventsFilter.entries.forEach { filter ->
                val selected = filter == selectedFilter
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) AppColors.PrimaryGreen else AppColors.ScanBoxBg, CircleShape)
                        .border(
                            width = 1.dp,
                            color = if (selected) AppColors.PrimaryGreen else AppColors.BorderLight,
                            shape = CircleShape,
                        )
                        .clickable { selectedFilter = filter }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = filter.label,
                        style = appText(
                            size = 13.sp,
                            weight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Color.White else AppColors.TextSecondary,
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (vm.settings.showExampleEvents) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.WarningBg)
                    .border(1.dp, AppColors.Warning.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "DEBUG: Przykładowe wydarzenia są włączone",
                    style = appText(12.sp, FontWeight.Medium, AppColors.Warning),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "WYŁĄCZ",
                    style = appText(12.sp, FontWeight.Bold, AppColors.Warning, letterSpacing = 0.4.sp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { vm.setExampleEventsEnabled(false) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
        }

        if (filteredEvents.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = AppColors.FieldBg,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                    ) {
                        Text(
                            text = "Brak wydarzeń",
                            style = appText(17.sp, FontWeight.Bold, AppColors.TextPrimary),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when (selectedFilter) {
                                EventsFilter.ALL -> "Zeskanuj pierwszy plakat na zakładce Skanuj."
                                EventsFilter.SAVED -> "Żadne wydarzenie nie zostało jeszcze dodane do kalendarza."
                                EventsFilter.UNSAVED -> "Wszystkie zeskanowane wydarzenia są już w kalendarzu."
                            },
                            style = appText(14.sp, color = AppColors.TextSecondary),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(filteredEvents, key = { it.id }, contentType = { "event" }) { event ->
                    EventCard(
                        event = event,
                        onClick = {
                            if (event.saved) onViewInCalendar(event) else vm.addToCalendarFromHistory(event)
                        },
                        onDelete = { vm.deleteEvent(event) },
                    )
                }
            }
        }
    }
}
