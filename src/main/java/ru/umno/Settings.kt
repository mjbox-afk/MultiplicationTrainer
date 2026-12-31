package ru.umno

import android.app.TimePickerDialog
import android.content.*
import android.os.*
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.*
import java.security.SecureRandom
import java.time.*
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.*

fun pinHash(
    input: String,
    salt: String =
        Base64.getEncoder().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }),
): String {
    val spec = PBEKeySpec(input.toCharArray(), Base64.getDecoder().decode(salt), 60000, 256)
    return salt +
        "." +
        Base64.getEncoder()
            .encodeToString(
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            )
}

@Composable
fun Step(label: String, value: Int, min: Int, max: Int, step: Int = 1, set: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        IconButton({ set(value - step) }, enabled = value - step >= min) {
            Text("−", fontSize = 22.sp)
        }
        Text("$value", fontWeight = FontWeight.Bold)
        IconButton({ set(value + step) }, enabled = value + step <= max) {
            Text("+", fontSize = 22.sp)
        }
    }
}

@Composable
fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(on, set)
    }
}

fun List<Int>.toggle(i: Int) = if (i in this) this - i else this + i

data class Backup(val version: Int, val book: Book)

@Composable
fun Settings(v: Trainer) {
    val ctx = LocalContext.current
    fun msg(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
    var c by remember { mutableStateOf(v.c) }
    var unlocked by remember { mutableStateOf(c.pin.isBlank()) }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var reset by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf<Book?>(null) }
    var exact by remember { mutableStateOf(canExact(ctx)) }
    val currentConfig by rememberUpdatedState(c)
    val exactSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        exact = canExact(ctx)
        v.alarms()
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && postReminder(ctx, currentConfig, test = true)) msg("Проверочное уведомление отправлено")
        else msg("Разрешите уведомления в настройках Android")
    }
    val write =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null)
                runCatching {
                        requireNotNull(ctx.contentResolver.openOutputStream(uri))
                            .bufferedWriter()
                            .use { it.write(gson.toJson(Backup(1, v.book))) }
                    }
                    .onSuccess { msg("Копия сохранена") }
                    .onFailure { msg("Не удалось записать файл") }
        }
    val read =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                runCatching {
                        val src =
                            requireNotNull(ctx.contentResolver.openInputStream(uri))
                                .bufferedReader()
                                .use { it.readText() }
                        val data = gson.fromJson(src, Backup::class.java)
                        require(data.version == 1 && data.book.active == null)
                        data.book.scrubReports()
                        data.book.days()
                        data.book.report(v.c)
                        require(
                            data.book.history.all {
                                it.n > 0 && it.good in 0..it.n && it.report.isNotEmpty()
                            }
                        )
                        restore = data.book
                    }
                    .onFailure { msg("Не удалось прочитать копию") }
        }
    if (!unlocked) {
        OutlinedTextField(
            pin,
            { pin = it.filter(Char::isDigit).take(8) },
            label = { Text("PIN родителей") },
            visualTransformation = PasswordVisualTransformation(),
        )
        Action("Войти") {
            if (pinHash(pin, c.pin.substringBefore(".")) == c.pin) {
                unlocked = true
                pin = ""
            } else msg("Неверный PIN")
        }
        return
    }
    @Composable
    fun Save() {
        Action("Сохранить настройки") {
            when {
                c.allowReports && c.pin.isEmpty() && pin.isEmpty() ->
                    msg("Задайте PIN в разделе «Родителям»")
                c.stop < c.start -> msg("Проверь время окончания напоминаний")
                pin.isNotEmpty() && (pin.length < 4 || pin != confirm) ->
                    msg("Дважды введи одинаковый PIN из 4–8 цифр")
                else -> v.update(if (pin.isEmpty()) c else c.copy(pin = pinHash(pin)))
            }
        }
    }
    Save()
    Panel {
        OutlinedTextField(
            c.name,
            { c = c.copy(name = it.take(24)) },
            label = { Text("Псевдоним (необязательно)") },
            singleLine = true,
        )
        Title("Тренировка")
        Step("Правильных подряд", c.goal, 1, 30) { c = c.copy(goal = it) }
        Step("Секунд на ответ", c.seconds, 1, 30) { c = c.copy(seconds = it) }
        Step("Вариантов ответа", c.choices, 2, 8, 2) { c = c.copy(choices = it) }
        Step("Показ решения, с", c.pause, 1, 10) { c = c.copy(pause = it) }
        Step("Порог отработки", c.threshold, 1, 30) { c = c.copy(threshold = it) }
        Step("Ответов для усвоения", c.need, 1, 10) { c = c.copy(need = it) }
        Step("Доля повторений, %", c.chance, 0, 100, 5) { c = c.copy(chance = it) }
    }
    Panel {
        Title("Множители")
        Step("От", c.low, 1, c.high) { c = c.copy(low = it, factors = emptyList()) }
        Step("До", c.high, c.low, 12) { c = c.copy(high = it, factors = emptyList()) }
        Text("Выбери отдельные числа или оставь все без выделения.")
        Grid((c.low..c.high).toList(), c.factors) { c = c.copy(factors = c.factors.toggle(it)) }
        Text("Вопросов в таблице — ${c.pool().size}")
    }
    Panel {
        Toggle("Напоминания", c.enabled) { c = c.copy(enabled = it) }
        if (c.enabled) {
            fun pick(t: Int, set: (Int) -> Unit) =
                TimePickerDialog(ctx, { _, h, m -> set(60 * h + m) }, t / 60, t % 60, true).show()
            Row {
                TextButton({ pick(c.start) { c = c.copy(start = it) } }) {
                    Text("С ${clock(c.start)}")
                }
                TextButton({ pick(c.stop) { c = c.copy(stop = it) } }) {
                    Text("До ${clock(c.stop)}")
                }
            }
            Step("Интервал, мин", c.interval, 10, 180, 5) { c = c.copy(interval = it) }
            listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").chunked(4).forEachIndexed { i, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    row.forEachIndexed { j, s ->
                        val d = i * 4 + j + 1
                        FilterChip(
                            d in c.days,
                            { c = c.copy(days = c.days.toggle(d)) },
                            { Text(s) },
                        )
                    }
                }
            }
            Text(if (exact) "Точное время: разрешено" else "Точное время: не разрешено. Android может задерживать напоминания.", fontSize = 14.sp)
            if (Build.VERSION.SDK_INT >= 31 && !exact) Action("Разрешить точное время", false) {
                runCatching {
                    exactSettings.launch(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        android.net.Uri.parse("package:${ctx.packageName}")))
                }.onFailure { msg("Откройте настройки Android → Будильники и напоминания") }
            }
            Action("Проверить уведомление", false) {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else if (postReminder(ctx, c, test = true)) msg("Проверочное уведомление отправлено")
                else msg("Разрешите уведомления в настройках Android")
            }
            Text("Если напоминания не приходят после закрытия, разрешите работу в фоне в настройках батареи. После принудительной остановки откройте приложение снова.", fontSize = 13.sp)
            TextButton({
                ctx.startActivity(
                    Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                )
            }) {
                Text("Уведомления Android")
            }
            TextButton({
                ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${ctx.packageName}")))
            }) { Text("Настройки батареи приложения") }
        }
        Toggle("Звук", c.sound) { c = c.copy(sound = it) }
        Toggle("Вибрация", c.buzz) { c = c.copy(buzz = it) }
        Toggle("Анимации", c.motion) { c = c.copy(motion = it) }
        TextButton({ c = c.copy(theme = (c.theme + 1) % 3) }) {
            Text("Тема • " + listOf("Системная", "Светлая", "Тёмная")[c.theme])
        }
    }
    Panel {
        Title("Родителям")
        Text("Для отправки и копирования отчётов задайте PIN. В отчёте нет псевдонима. Покажите ребёнку, как выбрать получателя.")
        Toggle("Разрешаю делиться отчётами", c.allowReports) {
            c = c.copy(allowReports = it)
        }
        OutlinedTextField(
            pin,
            { pin = it.filter(Char::isDigit).take(8) },
            label = { Text("Новый PIN, 4–8 цифр") },
            visualTransformation = PasswordVisualTransformation(),
        )
        if (pin.isNotEmpty())
            OutlinedTextField(
                confirm,
                { confirm = it.filter(Char::isDigit).take(8) },
                label = { Text("Повторите PIN") },
                visualTransformation = PasswordVisualTransformation(),
            )
        if (c.pin.isNotBlank())
            TextButton({
                c = c.copy(pin = "", allowReports = false)
                pin = ""
            }) {
                Text("Убрать PIN")
            }
    }
    Save()
    Text("Файл содержит историю занятий. Сохраните его в личной папке.")
    Action("Сохранить копию статистики", false) { write.launch("training-${LocalDate.now()}.json") }
    Action("Восстановить статистику", false) {
        read.launch(arrayOf("application/json", "text/plain"))
    }
    TextButton({ reset = true }) { Text("Сбросить статистику", color = red) }
    if (reset || restore != null)
        AlertDialog(
            {
                reset = false
                restore = null
            },
            title = { Text(if (reset) "Удалить статистику?" else "Заменить статистику копией?") },
            text = { Text("Текущая история будет потеряна.") },
            confirmButton = {
                TextButton({ v.update(v.c, restore ?: Book()) }) { Text("Подтвердить") }
            },
            dismissButton = {
                TextButton({
                    reset = false
                    restore = null
                }) {
                    Text("Отмена")
                }
            },
        )
}
