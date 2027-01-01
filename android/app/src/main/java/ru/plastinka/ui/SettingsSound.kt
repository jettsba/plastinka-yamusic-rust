package ru.plastinka.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.plastinka.data.AudioQuality
import ru.plastinka.data.Prefs

/** «Звук»: качество потока и нормализация громкости. */
@Composable
fun SoundScreen(onBack: () -> Unit) {
    SettingsPageScaffold("Звук", onBack) {
        SoundSettingsContent()
    }
}

/**
 * Содержимое страницы «Звук»: его же показывает нижний лист «Настройки звука»
 * в плеере, поэтому в одном месте.
 */
@Composable
fun SoundSettingsContent() {
    SettingCards {
        CardSurface {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
                SettingHead(
                    "Качество звука",
                    "Смена качества перезапускает играющий трек с той же позиции; пауза сохраняется.",
                )
            }
            for (quality in AudioQuality.entries) {
                ChoiceRow(
                    title = quality.title,
                    hint = quality.hint,
                    selected = Prefs.quality == quality,
                    onSelect = { Prefs.changeQuality(quality) },
                )
            }
            Spacer(Modifier.height(4.dp))
        }
        ToggleCard(
            title = "Нормализация громкости",
            hint = "Выравнивает громкость треков. Действует, когда сервис сообщил громкость трека; " +
                "для остальных звук не меняется.",
            checked = Prefs.normalize,
            onChange = Prefs::changeNormalize,
        )
    }
}

/** «Текст песни»: запасные источники LRCLib и Genius. */
@Composable
fun LyricsSettingsScreen(onBack: () -> Unit) {
    SettingsPageScaffold("Текст песни", onBack) {
        SettingCards {
            ToggleCard(
                title = "Искать текст в LRCLib",
                hint = "Если у Яндекса текста нет или он без меток времени. " +
                    "В lrclib.net уходят название и исполнитель трека",
                checked = Prefs.lyricsLrclib,
                onChange = Prefs::changeLyricsLrclib,
            )
            ToggleCard(
                title = "Искать текст в Genius",
                hint = "Если ни у Яндекса, ни в LRCLib текста нет. Обычный текст без меток времени. " +
                    "В genius.com уходят название и исполнитель трека",
                checked = Prefs.lyricsGenius,
                onChange = Prefs::changeLyricsGenius,
            )
        }
    }
}
