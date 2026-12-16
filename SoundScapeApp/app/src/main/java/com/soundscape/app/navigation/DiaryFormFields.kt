package com.soundscape.app.navigation

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R as Ui
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val PHOTO_LIMIT = 10
private const val TITLE_LIMIT = 150

@Composable
internal fun DiaryGroup(label: Int, hint: String = "", content: @Composable () -> Unit) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val large = label == R.string.d18_photos || label == R.string.d18_music || label == R.string.d18_pin
            Text(stringResource(label), color = colors.text,
                style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge)
            if (hint.isNotEmpty()) {
                val badge = if (large) Modifier.background(colors.primarySoft, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 4.dp) else Modifier
                Text(hint, badge, color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
        content()
    }
}

@Composable
internal fun Modifier.diaryCard(): Modifier {
    val colors = SoundScapeTheme.colors
    val shape = RoundedCornerShape(16.dp)
    return clip(shape).background(colors.surface).border(1.dp, colors.outline, shape)
}

@Composable
internal fun DiaryChoice(icon: Int, label: String, detail: String = "", action: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().diaryCard().clickable(onClick = action).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(20.dp), colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = colors.text, style = MaterialTheme.typography.labelLarge)
            if (detail.isNotEmpty()) Text(detail, color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
        }
        Icon(painterResource(Ui.drawable.ic_chevron_right), null, Modifier.size(18.dp), colors.textMuted)
    }
}

@Composable
internal fun DiaryFields(form: DiaryFormState) {
    val context = LocalContext.current
    var place by rememberSaveable { mutableStateOf(false) }
    DiaryGroup(R.string.d18_title) {
        DiaryText(form.title, R.string.d18_title_hint) { form.title = it.take(TITLE_LIMIT) }
    }
    DiaryGroup(R.string.d18_place) {
        DiaryChoice(Ui.drawable.ic_map_pin, form.place.ifBlank { stringResource(R.string.d18_place_hint) },
            if (form.place.isEmpty()) stringResource(R.string.d18_none) else "") {
            place = true
        }
    }
    DiaryGroup(R.string.d18_date) {
        val formatted = form.date?.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ru")))
        DiaryChoice(Ui.drawable.ic_ss12_calendar_days, formatted ?: stringResource(R.string.d18_date_hint)) {
            val date = form.date ?: LocalDate.now()
            DatePickerDialog(context, { _, y, m, d -> form.date = LocalDate.of(y, m + 1, d) },
                date.year, date.monthValue - 1, date.dayOfMonth).show()
        }
    }
    DiaryGroup(R.string.d18_body, stringResource(R.string.d18_optional)) {
        DiaryText(form.body, R.string.d18_body_hint, true) { form.body = it }
    }
    if (place) PlaceDialog(form) { place = false }
}

@Composable
private fun PlaceDialog(form: DiaryFormState, close: () -> Unit) {
    var value by rememberSaveable { mutableStateOf(form.place) }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.d18_place_hint)) },
        text = { OutlinedTextField(value, { value = it }, singleLine = true) },
        confirmButton = { TextButton({
            if (value.trim() != form.place) {
                form.point = null
                form.pin = null
                form.pinTitle = ""
            }
            form.place = value.trim()
            close()
        }) { Text(stringResource(R.string.d18_done)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.device_cancel)) } })
}

@Composable
private fun DiaryText(value: String, hint: Int, multi: Boolean = false, change: (String) -> Unit) {
    val colors = SoundScapeTheme.colors
    val style = MaterialTheme.typography.bodyMedium
    BasicTextField(value, change, Modifier.fillMaxWidth().diaryCard().padding(16.dp),
        textStyle = style.copy(color = colors.text), singleLine = !multi, minLines = if (multi) BODY_LINES else 1,
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(stringResource(hint), color = colors.textMuted, style = style)
                inner()
            }
        })
}

private const val BODY_LINES = 4

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun DiaryPhotos(
    form: DiaryFormState, count: Int, add: (() -> Unit)?, photo: @Composable (Int) -> Unit,
) {
    val visible = (0 until count).filterNot { it in form.removed }
    DiaryGroup(R.string.d18_photos, "${visible.size} / $PHOTO_LIMIT") {
        Text(stringResource(R.string.d18_limit), style = MaterialTheme.typography.bodySmall,
            color = SoundScapeTheme.colors.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            visible.forEach { index ->
                key(index) {
                    Box(Modifier.size(88.dp).diaryCard()) {
                        photo(index)
                        IconButton({ form.removed += index }, Modifier.align(Alignment.TopEnd).size(32.dp)
                            .background(SoundScapeTheme.colors.surface, RoundedCornerShape(16.dp))) {
                            Icon(painterResource(Ui.drawable.ic_x), stringResource(R.string.offline_delete),
                                Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
        if (add != null && visible.size < PHOTO_LIMIT) {
            Column(Modifier.fillMaxWidth().diaryCard().clickable(onClick = add).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(painterResource(Ui.drawable.ic_image_plus), null, Modifier.size(24.dp),
                    SoundScapeTheme.colors.primary)
                Text(stringResource(R.string.d18_add_photo), style = MaterialTheme.typography.labelLarge,
                    color = SoundScapeTheme.colors.text)
                Text(stringResource(R.string.d18_gallery), style = MaterialTheme.typography.bodySmall,
                    color = SoundScapeTheme.colors.textMuted)
            }
        }
    }
}
