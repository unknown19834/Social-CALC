package com.example.myapplication

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Clean green-and-white confirmation screen shown after adding an event to the calendar. */
@Composable
fun SuccessScreen(vm: AppViewModel, onOpenCalendar: () -> Unit) {
    val event = vm.lastSavedEvent

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        AppTopBar(title = "Social-CAL")

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(124.dp)
                    .clip(CircleShape)
                    .background(AppColors.SoftGreen),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(CircleShape)
                        .background(AppColors.PrimaryGreen),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "Sukces",
                        tint = Color.White,
                        modifier = Modifier.size(46.dp),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            StatusPill(
                label = "Zapisano w kalendarzu",
                color = AppColors.AccentGreen,
                backgroundColor = AppColors.SoftGreen,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Wydarzenie dodane!",
                style = appText(28.sp, FontWeight.Bold, AppColors.TextPrimary),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Wydarzenie zostało zapisane i pojawiło się na Twojej liście ostatnio dodanych.",
                style = appText(14.5.sp, color = AppColors.TextSecondary, lineHeight = 20.sp),
                textAlign = TextAlign.Center,
            )

            if (event != null) {
                Spacer(Modifier.height(22.dp))
                EventCard(
                    event = event,
                    onClick = onOpenCalendar,
                    onDelete = {
                        vm.deleteEvent(event)
                        vm.scanNext()
                    },
                )
            }

            Spacer(Modifier.height(28.dp))
            PrimaryGreenButton(
                text = "ZESKANUJ KOLEJNY PLAKAT",
                icon = Icons.Outlined.PhotoCamera,
                onClick = { vm.scanNext() },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedGreenButton(
                text = "OTWÓRZ W KALENDARZU",
                icon = Icons.Outlined.CalendarToday,
                onClick = onOpenCalendar,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        DebugOverlay()
    }
}
