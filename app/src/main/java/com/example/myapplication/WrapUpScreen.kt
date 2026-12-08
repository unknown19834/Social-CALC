package com.example.myapplication

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Editable summary of the extracted event before saving to the calendar. */
@Composable
fun WrapUpScreen(vm: AppViewModel) {
    val form = vm.form
    val bitmap = vm.capturedBitmap

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        AppTopBar(
            title = "Szczegóły wydarzenia",
            showLogo = false,
            onBack = { vm.goBack() },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Optional preview banner of the scanned poster
            if (bitmap != null) {
                val image = remember(bitmap) { bitmap.asImageBitmap() }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, AppColors.BorderLight),
                    shadowElevation = 1.dp,
                ) {
                    Image(
                        bitmap = image,
                        contentDescription = "Zeskanowany plakat",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = AppColors.Surface,
                shadowElevation = 2.dp,
                border = BorderStroke(1.dp, AppColors.BorderLight),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Sprawdź dane odczytane ze zdjęcia",
                            style = appText(13.5.sp, color = AppColors.TextSecondary),
                            modifier = Modifier.weight(1f),
                        )
                        if (form.sourceFormat == "xml") {
                            StatusPill(
                                label = if (vm.extraEventsFromScan.isNotEmpty()) {
                                    "Gemini .xml (+${vm.extraEventsFromScan.size})"
                                } else {
                                    "Gemini .xml"
                                },
                                color = AppColors.AccentGreen,
                                backgroundColor = AppColors.SoftGreen,
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    LabeledField("NAZWA WYDARZENIA", form.title, placeholder = "Tytuł wydarzenia") { value ->
                        vm.updateForm { it.copy(title = value) }
                    }
                    Spacer(Modifier.height(12.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LabeledField(
                            label = "DATA",
                            value = form.date,
                            placeholder = "dd.MM.yyyy",
                            modifier = Modifier.weight(1f),
                        ) { value -> vm.updateForm { it.copy(date = value) } }

                        LabeledField(
                            label = "GODZINA",
                            value = form.time,
                            placeholder = "19:00",
                            modifier = Modifier.weight(1f),
                        ) { value -> vm.updateForm { it.copy(time = value) } }
                    }

                    Spacer(Modifier.height(12.dp))
                    LabeledField("MIEJSCE", form.location, placeholder = "Klub, adres lub sala") { value ->
                        vm.updateForm { it.copy(location = value) }
                    }

                    Spacer(Modifier.height(12.dp))
                    LabeledField(
                        label = "OPIS",
                        value = form.description,
                        placeholder = "Dodatkowe informacje",
                        singleLine = false,
                        fieldModifier = Modifier.heightIn(min = 90.dp),
                    ) { value -> vm.updateForm { it.copy(description = value) } }
                }
            }

            Spacer(Modifier.height(2.dp))

            PrimaryGreenButton(
                text = if (vm.isSaving) "ZAPISYWANIE..." else "DODAJ DO KALENDARZA",
                icon = Icons.Outlined.EventAvailable,
                enabled = !vm.isSaving,
                onClick = { vm.addToCalendar() },
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedGreenButton(
                text = "USUŃ / ODRZUĆ WYDARZENIE",
                icon = Icons.Outlined.DeleteOutline,
                accent = AppColors.Error,
                enabled = !vm.isSaving,
                onClick = { vm.discardScannedEvent() },
                modifier = Modifier.fillMaxWidth(),
            )

            val accountLabel = vm.currentUser?.email ?: "niezalogowany"
            Text(
                text = "KONTO: $accountLabel · ${vm.extractorName}",
                style = monoText(10.sp, color = AppColors.TextMuted),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            )
        }

        DebugOverlay()
    }
}

@Composable
private fun LabeledField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    fieldModifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    Column(modifier) {
        Text(
            text = label,
            style = appText(11.sp, FontWeight.Bold, AppColors.AccentGreen, letterSpacing = 0.6.sp),
            modifier = Modifier.padding(start = 2.dp, bottom = 5.dp),
        )
        FormField(
            value = value,
            onChange = onChange,
            placeholder = placeholder,
            singleLine = singleLine,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .then(fieldModifier),
        )
    }
}

@Composable
private fun FormField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        textStyle = appText(14.5.sp, FontWeight.Medium, AppColors.TextPrimary),
        cursorBrush = SolidColor(AppColors.PrimaryGreen),
        modifier = modifier
            .clip(shape)
            .background(AppColors.FieldBg, shape)
            .border(1.dp, AppColors.BorderField, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        decorationBox = { innerTextField ->
            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(placeholder, style = appText(14.sp, color = AppColors.TextMuted))
                }
                innerTextField()
            }
        },
    )
}
