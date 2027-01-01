package ru.plastinka.ui

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.ColumnScope
import androidx.annotation.DrawableRes
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ru.plastinka.R
import ru.plastinka.data.AccountInfo

private val SCREEN_PADDING = 16.dp

/** Ширина острова входа: на планшете и в альбомной ориентации кнопки не растягиваются на весь экран. */
private val LOGIN_MAX_WIDTH = 440.dp

/** Ниже этой высоты экран входа сжимается: отступы меньше, подпись уходит в прокрутку. */
private val LOGIN_COMPACT_HEIGHT = 640.dp

/** Шире этого и шире, чем высота, — альбомная раскладка в две колонки. */
private val LOGIN_LANDSCAPE_WIDTH = 560.dp

/** Индикатор акцентом. */
@Composable
private fun Spinner(size: Int = 18) {
    CircularProgressIndicator(
        modifier = Modifier.size(size.dp),
        color = Pl.accent,
        strokeWidth = 2.dp,
    )
}

/** Остров ворот: ровная поверхность с полем 24 dp, содержимое по центру. */
@Composable
private fun GateIsland(maxWidth: Dp = LOGIN_MAX_WIDTH, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .widthIn(max = maxWidth)
            .fillMaxWidth()
            .island(Pl.surface1)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

/** Экран подписки: один остров по центру базы; на низком экране прокручивается. */
@Composable
private fun GatePage(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Pl.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(SCREEN_PADDING),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GateIsland(content = content)
    }
}

/** Плашка ошибки: значок и текст на мягком красном. */
@Composable
private fun ErrorNotice(text: String, title: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .island(Pl.errorSoft, Radius.control)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PlIcon(R.drawable.ic_about, 18.dp, Pl.error)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (title != null) PlText(title, PlType.bodyStrong, Pl.error)
            PlText(text, PlType.secondary, if (title != null) Pl.text2 else Pl.error)
        }
    }
}

// ------------------------------------------------------------------ вход

/**
 * Экран входа. В альбомной ориентации — две колонки (пластинка с заголовком и код с кнопками),
 * на низком экране или с крупным шрифтом всё компактнее, а затемнение у нижнего края
 * показывает, что ниже есть ещё (код и кнопки не теряются за краем).
 */
@Composable
fun LoginScreen(login: LoginUi, onLogin: () -> Unit, onRetrySave: () -> Unit) {
    // Отсчёт живёт над раскладкой: поворот экрана переносит код в другую ветку, а срок идёт дальше.
    val left = login.code?.let { rememberCodeLeft(it.userCode, it.expiresInSeconds) } ?: 0L
    BoxWithConstraints(Modifier.fillMaxSize().background(Pl.bg).statusBarsPadding().navigationBarsPadding()) {
        val landscape = maxWidth > maxHeight && maxWidth >= LOGIN_LANDSCAPE_WIDTH
        val compact = landscape || maxHeight < LOGIN_COMPACT_HEIGHT
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(SCREEN_PADDING),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (landscape) {
                        GateIsland(LOGIN_MAX_WIDTH * 2) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    LoginHeader(login)
                                }
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    LoginBody(login, left, onLogin, onRetrySave)
                                }
                            }
                        }
                    } else {
                        GateIsland {
                            LoginHeader(login)
                            Spacer(Modifier.height(20.dp))
                            LoginBody(login, left, onLogin, onRetrySave)
                        }
                    }
                    if (compact) LoginFooter(Modifier.padding(top = 12.dp))
                }
                if (scroll.canScrollForward) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(40.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Pl.bg))),
                    )
                }
            }
            if (!compact) {
                LoginFooter(Modifier.padding(SCREEN_PADDING))
            }
        }
    }
}

/** Пластинка, заголовок и пометка над кодом. */
@Composable
private fun LoginHeader(login: LoginUi) {
    Vinyl(56.dp)
    Spacer(Modifier.height(16.dp))
    PlText("Вход в Plastinka", PlType.title, textAlign = TextAlign.Center)
    login.notice?.let {
        Spacer(Modifier.height(10.dp))
        PlText(it, PlType.secondary, Pl.text2, textAlign = TextAlign.Center)
    }
}

/** Подпись внизу экрана входа. */
@Composable
private fun LoginFooter(modifier: Modifier) {
    PlText(
        "Пароль вводится только на странице Яндекса.\n" +
            "Неофициальный клиент, не связан с ООО «Яндекс».",
        PlType.caption,
        Pl.text3,
        modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun LoginBody(login: LoginUi, left: Long, onLogin: () -> Unit, onRetrySave: () -> Unit) {
    val context = LocalContext.current
    when (login.phase) {
        LoginPhase.Idle -> {
            if (login.retrySave) {
                // Токен получен, но хранилище ключей его не приняло: повторяем только сохранение.
                ErrorNotice(login.error.orEmpty(), title = "Не удалось сохранить вход")
                Spacer(Modifier.height(16.dp))
                PlButton("Повторить", fillWidth = true, onClick = onRetrySave)
                return
            }
            PlText(
                "Войдите по коду устройства: пароль вы введёте на странице Яндекса.",
                PlType.body,
                Pl.text2,
                textAlign = TextAlign.Center,
            )
            login.error?.let {
                Spacer(Modifier.height(16.dp))
                ErrorNotice(it)
            }
            Spacer(Modifier.height(20.dp))
            PlButton(
                if (login.error != null) "Получить новый код" else "Войти по коду устройства",
                fillWidth = true,
                onClick = onLogin,
            )
        }

        LoginPhase.Requesting -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Spinner()
                PlText("Получаем код…", PlType.secondary, Pl.text2)
            }
        }

        LoginPhase.Waiting, LoginPhase.Done -> {
            val code = login.code
            if (code == null) {
                // Состояние без кода не должно возникать; даём выйти из тупика.
                PlButton("Получить новый код", fillWidth = true, onClick = onLogin)
                return
            }
            val host = code.verificationUrl.removePrefix("https://").removePrefix("http://")
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Step("1", "Откройте $host на любом устройстве")
                Step("2", "Введите код:")
                Box(
                    Modifier
                        .fillMaxWidth()
                        .island(Pl.surface2, Radius.card)
                        .padding(horizontal = 12.dp, vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    PlText(code.userCode, PlType.code, textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.height(16.dp))
            EqualButtons(gap = 8.dp) {
                PlButton(
                    "Открыть страницу",
                    icon = R.drawable.ic_external_link,
                    onClick = { openUrl(context, code.verificationUrl) },
                )
                CopyCodeButton(code.userCode)
            }
            Spacer(Modifier.height(20.dp))
            if (login.error != null) {
                ErrorNotice(login.error)
                Spacer(Modifier.height(16.dp))
                PlButton("Получить новый код", fillWidth = true, onClick = onLogin)
            } else {
                WaitingLine(left)
            }
        }
    }
}

/** Шаг инструкции: номер в кружке и текст. */
@Composable
private fun Step(number: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(24.dp).background(Pl.surface3, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            PlText(number, PlType.caption, Pl.text2)
        }
        PlText(text, PlType.body, Pl.text2, Modifier.weight(1f))
    }
}

/** «Ждём подтверждения…» и справа срок кода; не помещаются в ряд — срок переносится ниже. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaitingLine(left: Long) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Spinner()
            PlText("Ждём подтверждения…", PlType.secondary, Pl.text2)
        }
        if (left > 0) {
            PlText(
                "Код действует ${left / 60}:${(left % 60).toString().padStart(2, '0')}",
                PlType.secondary.copy(fontFeatureSettings = "tnum"),
                Pl.text3,
            )
        }
    }
}

/** Сколько секунд ещё действует код. */
@Composable
private fun rememberCodeLeft(userCode: String, expiresInSeconds: Long): Long {
    // Отсчёт от момента получения кода, по монотонным часам. Момент переживает
    // пересоздание экрана, иначе срок начинался бы заново.
    val startedAt = rememberSaveable(userCode) { SystemClock.elapsedRealtime() }
    var left by remember(userCode) { mutableLongStateOf(expiresInSeconds) }
    LaunchedEffect(userCode) {
        while (left > 0) {
            val elapsed = (SystemClock.elapsedRealtime() - startedAt) / 1000
            left = (expiresInSeconds - elapsed).coerceAtLeast(0)
            delay(1000)
        }
    }
    return left
}

@Composable
private fun CopyCodeButton(userCode: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(userCode) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }
    PlButton(
        if (copied) "Скопировано" else "Скопировать код",
        kind = ButtonKind.Secondary,
        icon = if (copied) R.drawable.ic_check else R.drawable.ic_copy,
        onClick = {
            clipboard.setText(AnnotatedString(userCode))
            copied = true
        },
    )
}

// ------------------------------------------------------- проверка подписки

/** Круг 64 dp со значком над заголовком экрана подписки. */
@Composable
private fun GateBadge(@DrawableRes icon: Int, fill: Color, tint: Color) {
    Box(Modifier.size(64.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
        PlIcon(icon, 28.dp, tint)
    }
}

/** Идёт проверка подписки: музыки и плеера ещё нет. */
@Composable
fun SubscriptionCheckingScreen() {
    GatePage {
        Spinner(32)
        Spacer(Modifier.height(16.dp))
        PlText("Проверяем подписку…", PlType.body, Pl.text2)
    }
}

/** Проверить подписку не удалось: ошибка не считается подпиской. */
@Composable
fun SubscriptionErrorScreen(error: String, onRetry: () -> Unit, onLogout: () -> Unit) {
    GatePage {
        GateBadge(R.drawable.ic_about, Pl.errorSoft, Pl.error)
        Spacer(Modifier.height(20.dp))
        PlText("Не удалось проверить подписку", PlType.title, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        PlText(error, PlType.body, Pl.text2, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        PlButton("Повторить", icon = R.drawable.ic_retry, fillWidth = true, onClick = onRetry)
        Spacer(Modifier.height(8.dp))
        PlButton(
            "Выйти",
            kind = ButtonKind.Ghost,
            ghostColor = Pl.error,
            icon = R.drawable.ic_logout,
            fillWidth = true,
            onClick = onLogout,
        )
    }
}

/** Экран «Нужна подписка Плюс»: плеер не создаётся, пока Плюса нет. */
@Composable
fun SubscriptionRequiredScreen(
    account: AccountInfo,
    checking: Boolean,
    onRecheck: () -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    GatePage {
        GateBadge(R.drawable.ic_lock, Pl.accentSoft, Pl.accent)
        Spacer(Modifier.height(20.dp))
        PlText("Нужна подписка Плюс", PlType.title, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        PlText(
            "Plastinka играет музыку только при активной подписке. " +
                "Только что оформили? Подождите минуту и проверьте снова.",
            PlType.body,
            Pl.text2,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .island(Pl.surface2, Radius.card)
                .padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                PlText(account.displayName, PlType.bodyStrong, maxLines = 1)
                PlText("Подписка Плюс не подтверждена", PlType.caption, Pl.error, maxLines = 1)
            }
        }
        Spacer(Modifier.height(20.dp))
        PlButton(
            if (checking) "Проверяем…" else "Проверить снова",
            icon = R.drawable.ic_retry,
            fillWidth = true,
            enabled = !checking,
            onClick = onRecheck,
        )
        Spacer(Modifier.height(8.dp))
        PlButton(
            "Оформить подписку",
            kind = ButtonKind.Secondary,
            icon = R.drawable.ic_external_link,
            fillWidth = true,
            onClick = { openUrl(context, "https://plus.yandex.ru") },
        )
        Spacer(Modifier.height(8.dp))
        PlButton(
            "Выйти",
            kind = ButtonKind.Ghost,
            ghostColor = Pl.error,
            icon = R.drawable.ic_logout,
            fillWidth = true,
            onClick = onLogout,
        )
    }
}
