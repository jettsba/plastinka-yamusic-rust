package ru.plastinka.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.plastinka.data.Prefs
import ru.plastinka.data.UpdateHolder
import ru.plastinka.data.UpdateState
import ru.plastinka.data.status
import ru.plastinka.data.updateLatestPage

/** «Обновления»: версия, автопроверка, проверка и установка. Логика — в `data/UpdateHolder.kt`. */
@Composable
fun UpdatesScreen(onBack: () -> Unit) {
    val state by UpdateHolder.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    SettingsPageScaffold("Обновления", onBack) {
        SettingCards {
            SettingCard { SettingHead("Установленная версия", "Установлена версия ${UpdateHolder.installedVersion}") }
            ToggleCard(
                title = "Проверять обновления автоматически",
                hint = "При запуске, не чаще раза в 6 часов. Файл — только из релиза проекта, " +
                    "SHA-256 проверяется",
                checked = Prefs.autoUpdate,
                onChange = Prefs::changeAutoUpdate,
            )
            SettingCard {
                SettingHead("Проверка обновлений", state.status())
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (val s = state) {
                        is UpdateState.Checking -> CheckPill(false)
                        is UpdateState.Downloading -> PlButton(
                            "Отмена",
                            kind = ButtonKind.OnCard,
                            height = 40.dp,
                            fillWidth = true,
                            onClick = UpdateHolder::cancel,
                        )
                        is UpdateState.Ready -> {
                            PlButton(
                                "Установить",
                                height = 40.dp,
                                fillWidth = true,
                                onClick = { UpdateHolder.install(context) },
                            )
                            CheckPill(true)
                        }
                        is UpdateState.Available -> {
                            if (s.found.apk != null) {
                                PlButton(
                                    "Скачать и установить",
                                    height = 40.dp,
                                    fillWidth = true,
                                    onClick = UpdateHolder::download,
                                )
                            } else {
                                PlButton(
                                    "Открыть страницу релиза",
                                    height = 40.dp,
                                    fillWidth = true,
                                    onClick = { openUrl(context, s.found.pageUrl) },
                                )
                            }
                            CheckPill(true)
                        }
                        is UpdateState.Failed -> {
                            // GitHub у части провайдеров не отвечает: страницу релиза можно открыть в браузере.
                            PlButton(
                                "Открыть страницу релиза",
                                kind = ButtonKind.OnCard,
                                height = 40.dp,
                                fillWidth = true,
                                onClick = { openUrl(context, updateLatestPage()) },
                            )
                            CheckPill(true)
                        }
                        else -> CheckPill(true)
                    }
                }
            }
        }
        SettingsNote(
            "Обновление ставится только поверх сборки из релиза GitHub: у других сборок другая подпись, " +
                "и система не даст их заменить. Файл скачивается во внутренний кэш приложения, сверяется " +
                "по SHA-256 и открывается системным установщиком; установку подтверждаете вы.",
        )
    }
}

@Composable
private fun CheckPill(enabled: Boolean) {
    PlButton(
        "Проверить обновления",
        kind = ButtonKind.OnCard,
        height = 40.dp,
        fillWidth = true,
        enabled = enabled,
        onClick = UpdateHolder::checkManual,
    )
}
