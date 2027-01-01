package ru.plastinka.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.plastinka.PlastinkaApp
import ru.plastinka.R
import ru.plastinka.data.Prefs
import ru.plastinka.sync.LinkState
import ru.plastinka.sync.PairedDevice
import ru.plastinka.sync.SyncService
import ru.plastinka.sync.SyncUi
import ru.plastinka.sync.VisibleDevice

// «Слушать вместе»: нижняя панель в плеере, диалог сопряжения и раздел в настройках.
// Вид — из общих компонентов (шторка, карточки настроек, кнопки, поля).

private const val EXPLAIN = "Одна музыка на двух устройствах сразу. Звук каждое устройство берёт у Яндекса само, " +
    "для связи нужна одна сеть Wi-Fi."

/** Служба связи приложения. */
@Composable
internal fun rememberSyncService(): SyncService {
    val context = LocalContext.current
    return remember(context) { (context.applicationContext as PlastinkaApp).sync.service }
}

private fun osTitle(os: String): String = when (os) {
    "windows" -> "Windows"
    "linux" -> "Linux"
    "macos" -> "macOS"
    "android" -> "Android"
    else -> "Устройство"
}

/** Связь готова: значок «Устройства» в плеере горит акцентом. */
@Composable
internal fun syncLinked(): Boolean {
    val service = rememberSyncService()
    val ui by service.ui.collectAsStateWithLifecycle()
    return ui.link is LinkState.Linked
}

/** Нижняя панель «Слушать вместе» из плеера. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SyncSheet(onDismiss: () -> Unit, onOpenSettings: () -> Unit) {
    val service = rememberSyncService()
    val ui by service.ui.collectAsStateWithLifecycle()
    // Сопряжение началось: панель закрывается, чтобы не оставаться под диалогом (как на ПК).
    val pairing = ui.link is LinkState.Pairing
    LaunchedEffect(pairing) { if (pairing) onDismiss() }
    PlBottomSheet(onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlText("Слушать вместе", PlType.title)
            if (!Prefs.syncEnabled) {
                PlText(EXPLAIN, PlType.secondary, Pl.text2)
                PlButton("Включить", fillWidth = true, onClick = { Prefs.changeSyncEnabled(true) })
            } else {
                LinkStatus(ui, service)
                ui.problem?.let { problem ->
                    PlText(
                        problem,
                        PlType.secondary,
                        Pl.error,
                        Modifier.fillMaxWidth().island(Pl.errorSoft, Radius.control)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                DeviceList(ui, service)
            }
            PlButton(
                "Настройки",
                kind = ButtonKind.OnCard,
                fillWidth = true,
                onClick = {
                    onDismiss()
                    onOpenSettings()
                },
            )
        }
    }
}

@Composable
private fun LinkStatus(ui: SyncUi, service: SyncService) {
    when (val link = ui.link) {
        LinkState.Idle -> Unit
        is LinkState.Connecting -> StatusLine("Подключаемся к ${link.peerName ?: "устройству"}…", "Отменить") {
            service.disconnect()
        }
        is LinkState.Pairing -> StatusLine("Подтвердите код на ${link.request.peer.name}…", "Отменить") {
            service.decide(false)
        }
        is LinkState.Linked -> StatusLine("Вместе с ${link.peer.name}", "Отключить") { service.disconnect() }
        is LinkState.Reconnecting -> StatusLine("Восстанавливаем связь с ${link.peerName}…", "Отключить") {
            service.disconnect()
        }
    }
}

@Composable
private fun StatusLine(text: String, action: String, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PlText(text, PlType.bodyStrong, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        PlButton(action, kind = ButtonKind.OnCard, height = 36.dp, onClick = onAction)
    }
}

@Composable
private fun DeviceList(ui: SyncUi, service: SyncService) {
    if (ui.visible.isEmpty()) {
        PlText(
            if (ui.running) "Ищем устройства в сети…" else "Запускаем поиск…",
            PlType.secondary,
            Pl.text3,
        )
        PlText(
            "На втором устройстве должна быть открыта Plastinka с включённым «Слушать вместе» " +
                "и тем же аккаунтом. Устройство можно подключить и по адресу, в настройках.",
            PlType.caption,
            Pl.text3,
        )
        return
    }
    PlText("Устройства рядом", PlType.captionStrong, Pl.text3)
    val idle = ui.link == LinkState.Idle
    for (device in ui.visible) DeviceRow(device, idle) { service.connect(device.id) }
}

@Composable
private fun DeviceRow(device: VisibleDevice, enabled: Boolean, onConnect: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PlText(device.name, PlType.bodyStrong, maxLines = 1)
            PlText(
                osTitle(device.os) + if (device.paired) " · сопряжено" else "",
                PlType.caption,
                Pl.text3,
            )
        }
        Spacer(Modifier.width(12.dp))
        PlButton("Подключить", height = 36.dp, enabled = enabled, onClick = onConnect)
    }
}

/**
 * Диалог сопряжения: имя и ОС собеседника, код, кнопки. Показывается поверх любого экрана и для
 * исходящего, и для входящего подключения. Вид как у окна на ПК: карточка до 460 dp с рамкой,
 * заголовок слева и крестик справа, текст, код крупно в плашке, кнопки «Коды совпадают»
 * и «Отмена» (в ряд, а если не помещаются — друг под другом на всю ширину).
 */
@Composable
internal fun SyncPairingDialog() {
    val service = rememberSyncService()
    val ui by service.ui.collectAsStateWithLifecycle()
    val request = (ui.link as? LinkState.Pairing)?.request ?: return
    // После «Коды совпадают» ждём подтверждения на втором устройстве; новый запрос — заново.
    var waiting by remember(request.code, request.peer.id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(Radius.island)
    val cancel = { service.decide(false) }
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(Pl.popover)
                .border(1.dp, Pl.border, shape)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlText("Сопряжение", PlType.title, modifier = Modifier.weight(1f), maxLines = 1)
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(Radius.control))
                        .clickable(onClick = cancel)
                        .semantics { contentDescription = "Закрыть" },
                    Alignment.Center,
                ) { PlIcon(R.drawable.ic_close, 18.dp, Pl.text2) }
            }
            PlText(
                if (waiting) "Ждём подтверждения на ${request.peer.name}…"
                else "Проверьте, что на ${request.peer.name} (${osTitle(request.peer.os)}) тот же код.",
                PlType.body,
                Pl.text2,
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .island(Pl.surface2, Radius.card)
                    .padding(vertical = 16.dp),
                Alignment.Center,
            ) {
                PlText(request.displayCode, PlType.code, maxLines = 1)
            }
            EqualButtons(gap = 8.dp) {
                if (!waiting) {
                    PlButton("Коды совпадают", onClick = {
                        waiting = true
                        service.decide(true)
                    })
                }
                PlButton("Отмена", kind = ButtonKind.OnCard, onClick = cancel)
            }
        }
    }
}

/**
 * Кнопки одинаковой ширины на всю ширину карточки, поровну (как на ПК). Если подпись
 * какой-то кнопки не помещается в свою долю (узкий экран, крупный шрифт), кнопки встают друг под
 * другом, каждая во всю ширину. Одна кнопка — во всю ширину.
 */
@Composable
internal fun EqualButtons(gap: Dp, content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val count = measurables.size
        val width = constraints.maxWidth
        if (count == 0) return@Layout layout(width, 0) {}
        val gapPx = gap.roundToPx()
        val cell = (width - gapPx * (count - 1)) / count
        val widest = measurables.maxOf { it.maxIntrinsicWidth(constraints.maxHeight) }
        if (widest <= cell) {
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(cell)) }
            val height = placeables.maxOf { it.height }
            layout(width, height) {
                placeables.forEachIndexed { i, p -> p.placeRelative(i * (cell + gapPx), (height - p.height) / 2) }
            }
        } else {
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(width)) }
            val height = placeables.sumOf { it.height } + gapPx * (count - 1)
            layout(width, height) {
                var y = 0
                for (p in placeables) {
                    p.placeRelative(0, y)
                    y += p.height + gapPx
                }
            }
        }
    }
}

// ----------------------------------------------------------------- настройки

/** Раздел «Слушать вместе» в настройках. */
@Composable
fun SyncSettingsScreen(onBack: () -> Unit) {
    val service = rememberSyncService()
    val ui by service.ui.collectAsStateWithLifecycle()
    SettingsPageScaffold("Слушать вместе", onBack) {
        SettingCards {
            ToggleCard(
                title = "Слушать вместе",
                hint = "$EXPLAIN Выключено по умолчанию.",
                checked = Prefs.syncEnabled,
                onChange = Prefs::changeSyncEnabled,
                icon = R.drawable.ic_devices,
            )
        }
        SectionTitle("Это устройство")
        SettingCards {
            SettingCard {
                SettingHead("Имя", "Так это устройство видят другие.")
                Spacer(Modifier.height(12.dp))
                NameField()
            }
            SettingCard {
                SettingHead(
                    "Задержка звука на этом устройстве",
                    "Для Bluetooth-наушников: от −500 до +500 мс. Если звук опережает или отстаёт, подвиньте.",
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlButton("−10", kind = ButtonKind.OnCard, height = 40.dp, onClick = {
                        Prefs.changeSyncDelay(Prefs.syncDelayMs - 10)
                    })
                    PlText(
                        "${if (Prefs.syncDelayMs > 0) "+" else ""}${Prefs.syncDelayMs} мс",
                        PlType.bodyStrong,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                    )
                    PlButton("+10", kind = ButtonKind.OnCard, height = 40.dp, onClick = {
                        Prefs.changeSyncDelay(Prefs.syncDelayMs + 10)
                    })
                }
            }
        }
        if (Prefs.syncEnabled) {
            SectionTitle("Сопряжённые устройства")
            SettingCards {
                if (ui.paired.isEmpty()) {
                    SettingCard {
                        PlText(
                            "Пока нет. При первой связи на обоих устройствах показывается одинаковый код.",
                            PlType.secondary,
                            Pl.text2,
                        )
                    }
                }
                for (device in ui.paired) PairedCard(device) { service.forget(device.id) }
            }
            ui.storageWarning?.let { SettingsNote(it) }
            SectionTitle("Подключение по адресу")
            SettingCards {
                SettingCard {
                    SettingHead(
                        "Адреса этого устройства",
                        ui.addresses.joinToString("\n").ifEmpty { "Нет подключения к сети" },
                    )
                    Spacer(Modifier.height(12.dp))
                    AddressConnect(service, ui)
                    Spacer(Modifier.height(12.dp))
                    PlText(
                        "Если устройства не видят друг друга, введите адрес вручную как 192.168.1.5:47800. " +
                            "На компьютере проверьте, что брандмауэр пропускает Plastinka.",
                        PlType.secondary,
                        Pl.text2,
                    )
                }
            }
            ui.problem?.let { SettingsNote(it) }
        }
    }
}

@Composable
private fun PairedCard(device: PairedDevice, onForget: () -> Unit) {
    SettingCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SettingHead(device.name.ifEmpty { "Устройство" }, osTitle(device.os))
            }
            Spacer(Modifier.width(12.dp))
            PlButton("Забыть", kind = ButtonKind.Danger, height = 36.dp, onClick = onForget)
        }
    }
}

@Composable
private fun AddressConnect(service: SyncService, ui: SyncUi) {
    var text by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val connect = {
        focus.clearFocus()
        service.connectAddress(text)
    }
    PlField(
        value = text,
        onValueChange = { text = it.take(FIELD_LIMIT) },
        placeholder = "192.168.1.5:47800",
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { connect() }),
    )
    Spacer(Modifier.height(8.dp))
    PlButton(
        "Подключить",
        fillWidth = true,
        enabled = text.isNotBlank() && ui.link == LinkState.Idle,
        onClick = connect,
    )
}

@Composable
private fun NameField() {
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf(Prefs.syncDeviceName) }
    PlField(
        value = text,
        onValueChange = { text = it.take(FIELD_LIMIT) },
        placeholder = android.os.Build.MODEL.orEmpty(),
        modifier = Modifier.onFocusChanged { state ->
            // Имя сохраняется, когда поле теряет фокус; пустое возвращает имя по умолчанию.
            if (!state.isFocused && text != Prefs.syncDeviceName) {
                Prefs.changeSyncDeviceName(text)
                text = Prefs.syncDeviceName
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    )
}

/** Предел длины имени и адреса. */
private const val FIELD_LIMIT = 64
