package com.soundscape.app.navigation

import android.app.DatePickerDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.soundscape.app.presentation.R
import java.time.LocalDate

@Composable
internal fun pinDatePicker(current: LocalDate?, change: (LocalDate?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val clear = stringResource(R.string.pin_date_clear)
    return {
        val initial = current ?: LocalDate.now()
        val dialog = DatePickerDialog(context, { _, year, month, day -> change(LocalDate.of(year, month + 1, day)) },
            initial.year, initial.monthValue - 1, initial.dayOfMonth)
        if (current != null) dialog.setButton(DatePickerDialog.BUTTON_NEUTRAL, clear) { _, _ -> change(null) }
        dialog.show()
    }
}
