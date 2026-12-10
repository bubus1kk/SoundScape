package com.soundscape.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.presentation.R

@Composable
internal fun HistoryNotices(state: HistoryState?, offline: Boolean, actionError: Boolean) {
    HistoryNotice(R.drawable.ic_lock, "История сохраняется локально",
        "Только на этом устройстве. Не используется для ИИ-рекомендаций.", 86.dp, privacy = true)
    if (state?.enabled == false) HistoryNotice(R.drawable.ic_info, "Сохранение истории выключено",
        "Новые прослушивания не записываются. Старые записи доступны.", 81.dp)
    if (offline) HistoryNotice(com.soundscape.app.R.drawable.ic_ss08_wifi_off, "Нет подключения к интернету",
        "Локальная история остаётся доступной")
    if (state?.loading == true && state.retained?.items?.isNotEmpty() == true) {
        HistoryNotice(R.drawable.ic_refresh_cw, "Обновляем историю…", "Сохранённые записи остаются на экране")
    }
    if (state?.page is DomainResult.Failure && state.retained?.items?.isNotEmpty() == true) {
        HistoryNotice(R.drawable.ic_alert, "Не удалось обновить историю", "Сохранённые записи остаются доступны", 74.dp)
    }
    if (actionError) HistoryNotice(R.drawable.ic_alert, "Не удалось выполнить действие", "Попробуйте ещё раз.")
}

@Composable
private fun HistoryNotice(icon: Int, title: String, detail: String, minHeight: Dp = 70.dp, privacy: Boolean = false) {
    val colors = SoundScapeTheme.colors
    val background = if (privacy) colors.surface else colors.primarySoft
    val shape = RoundedCornerShape(if (privacy) 14.dp else 12.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = minHeight).background(background, shape)
        .padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (privacy) 12.dp else 13.dp)) {
        val iconModifier = if (privacy) {
            Modifier.size(40.dp).background(colors.primarySoft, RoundedCornerShape(12.dp))
        } else Modifier.size(24.dp)
        val tint = if (icon == R.drawable.ic_alert) colors.danger else colors.primary
        Box(iconModifier, contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(if (privacy) 20.dp else 24.dp), tint = tint)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = colors.text)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
    }
}

@Composable
internal fun HistoryEmpty(state: HistoryState, failed: Boolean, retry: () -> Unit) {
    val message = when {
        failed -> "Не удалось открыть историю" to
            "Произошла ошибка чтения локальных записей. Попробуй повторить."
        state.cleared -> "История очищена" to
            "Новые прослушивания будут появляться здесь, если сохранение истории включено."
        !state.enabled -> "История пока пуста" to
            "Сохранение истории выключено. Включи его в меню, чтобы новые прослушивания появлялись здесь."
        else -> "История пока пуста" to
            "Здесь появятся композиции, которые ты слушал, когда сохранение истории было включено."
    }
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.size(59.dp).background(colors.primarySoft, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center) {
            Icon(painterResource(if (failed) com.soundscape.app.R.drawable.ic_ss08_database else R.drawable.ic_history),
                null, Modifier.size(if (failed) 25.dp else 24.dp), tint = colors.primary)
        }
        Text(message.first, style = MaterialTheme.typography.titleMedium, color = colors.text,
            textAlign = TextAlign.Center)
        Text(message.second, style = MaterialTheme.typography.bodySmall, color = colors.textMuted,
            textAlign = TextAlign.Center)
        if (failed) {
            Button(retry, Modifier.widthIn(max = 225.dp).fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text("Повторить", style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
internal fun HistoryPlaceholderTitle() {
    HistoryPlaceholder(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp).width(145.dp).height(17.dp))
}

@Composable
internal fun HistoryPlaceholderRow() {
    Row(Modifier.fillMaxWidth().height(67.dp).padding(start = 19.dp, end = 83.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            HistoryPlaceholder(Modifier.width(190.dp).height(17.dp))
            HistoryPlaceholder(Modifier.width(116.dp).height(13.dp))
        }
        HistoryPlaceholder(Modifier.width(43.dp).height(14.dp))
    }
}

@Composable
private fun HistoryPlaceholder(modifier: Modifier) {
    Spacer(modifier.background(SoundScapeTheme.colors.outline.copy(alpha = 0.48f), RoundedCornerShape(7.dp)))
}
