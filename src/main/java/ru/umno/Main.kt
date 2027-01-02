package ru.umno

import android.content.*
import android.os.*
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.delay

class Main : ComponentActivity() {
    private val vm: Trainer by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == "train") vm.daily()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.action == "train" && savedInstanceState == null) vm.daily()
        setContent {
            val v = vm
            val dark =
                when (v.c.theme) {
                    1 -> false
                    2 -> true
                    else -> isSystemInDarkTheme()
                }
            MaterialTheme(
                colorScheme =
                    if (dark)
                        darkColorScheme(
                            primary = Color(0xFFCEC5FF),
                            background = Color(0xFF17162A),
                            surfaceContainer = Color(0xFF26233D),
                        )
                    else
                        lightColorScheme(
                            primary = purple,
                            background = Color(0xFFF4F4FE),
                            surfaceContainer = Color.White,
                        )
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val rev = v.revision
                    LaunchedEffect(v.page) {
                        while (true) {
                            delay(1000)
                            if (v.date != LocalDate.now()) {
                                v.rollover()
                                v.alarms()
                            }
                        }
                    }
                    BackHandler(v.page != "Домой" && v.page != "Загрузка") { v.page = "Домой" }
                    Box(
                        Modifier.fillMaxSize().safeDrawingPadding(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        key(v.page) {
                            Column(
                                Modifier.widthIn(max = 560.dp)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (v.page != "Домой" && v.page != "Загрузка")
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton({ v.page = "Домой" }) {
                                            Text("‹  Домой", fontSize = 17.sp)
                                        }
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            if (v.page == "Игра") v.book.active?.mode ?: ""
                                            else v.page,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                when (v.page) {
                                    "Загрузка" -> CircularProgressIndicator()
                                    "Домой" -> Home(v, rev, v.date)
                                    "Игра" -> v.book.active?.let { Game(v, it, rev) }
                                    "Режимы" -> Modes(v)
                                    "Статистика" -> Stats(v)
                                    "Настройки" -> Settings(v)
                                    "Конфиденциальность" -> {
                                        val policy = remember {
                                            assets.open("privacy.txt").bufferedReader().use { it.readText() }
                                        }
                                        Panel { Text(policy, lineHeight = 24.sp) }
                                    }
                                    "Итог" -> {
                                        Title(
                                            if (v.book.history.lastOrNull()?.mode == DAILY)
                                                "🏆 Отличная работа!"
                                            else "⭐ Тренировка завершена"
                                        )
                                        Action("Поделиться результатом") { v.preview = v.result }
                                        Panel {
                                            Text(v.result, lineHeight = 24.sp)
                                            Text(v.book.badges(v.c).joinToString("  "))
                                        }
                                        Action("Тренироваться ещё", false) { v.page = "Режимы" }
                                        Action("На главный экран", false) { v.page = "Домой" }
                                    }
                                }
                            }
                            if (v.page == "Итог" && v.c.motion) Confetti()
                        }
                        if (v.preview.isNotEmpty()) Preview(v)
                    }
                }
            }
        }
    }
}

val purple = Color(0xFF5842D9)
val mint = Color(0xFF087B62)
val red = Color(0xFFBD3556)
val yellow = Color(0xFFFFC349)

@Composable
fun Title(s: String) =
    Text(
        s,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 25.sp,
        lineHeight = 31.sp,
        textAlign = TextAlign.Center,
    )

@Composable
fun Action(label: String, main: Boolean = true, enabled: Boolean = true, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Button(
        click,
        Modifier.fillMaxWidth().heightIn(min = 54.dp),
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = if (main) purple else colors.surfaceContainer,
                contentColor = if (main) Color.White else colors.primary,
            ),
    ) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
fun Panel(
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = color,
        contentColor = if (color == purple) Color.White else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            content = content,
        )
    }
}

@Composable
fun Bar(p: Float, tint: Color) {
    Box(
        Modifier.fillMaxWidth()
            .height(12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Gray.copy(alpha = .28f))
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0f, 1f)).background(tint))
    }
}

@Composable
fun Home(v: Trainer, rev: Int, date: LocalDate) {
    val c = v.c
    val b = v.book
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(c.enabled) {
        if (Build.VERSION.SDK_INT >= 33 && c.enabled)
            permission.launch("android.permission.POST_NOTIFICATIONS")
    }
    val done = b.done()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "ТАБЛИЦА УМНОЖЕНИЯ",
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                letterSpacing = 1.5.sp,
                color = MaterialTheme.colorScheme.primary,
            )
            Title(if (c.name.isBlank()) "Привет!" else "Привет, ${c.name}!")
        }
        TextButton({ v.page = "Настройки" }, enabled = b.active == null) { Text("Настройки") }
    }
    Panel(purple) {
        Text("ЗНАНИЕ ТАБЛИЦЫ", fontSize = 12.sp, letterSpacing = 1.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${b.score(c)}%", fontSize = 44.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            Text(level(b.score(c)), fontWeight = FontWeight.Bold)
        }
        Bar(b.score(c) / 100f, yellow)
        Text("Усвоено ${b.known(c)} из ${c.pool().size}   •   Повторить ${b.weak(c).size}")
    }
    Panel {
        Text(
            if (done) "✅ Сегодня всё выполнено!"
            else if (!c.scheduled(date)) "Сегодня выходной" else "Задание дня",
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
        )
        val r = b.active
        Text(
            if (r != null) "${r.mode}   •   Подряд ${r.streak}"
            else if (done) "Можно потренироваться ещё"
            else "${c.goal} верных подряд  •  ${c.seconds} с на ответ"
        )
        Action(
            if (r != null) "Продолжить" else if (done) "Тренироваться ещё" else "Начать тренировку"
        ) {
            if (r != null) v.page = "Игра" else if (done) v.page = "Режимы" else v.daily()
        }
        if (r != null) {
            var abandon by remember { mutableStateOf(false) }
            TextButton({ abandon = true }) { Text("Прервать тренировку") }
            if (abandon)
                AlertDialog(
                    { abandon = false },
                    title = { Text("Сбросить текущую серию?") },
                    text = { Text("Ошибки сохранятся. Задание останется невыполненным.") },
                    dismissButton = { TextButton({ abandon = false }) { Text("Отмена") } },
                    confirmButton = {
                        TextButton({
                            if (
                                r.waiting &&
                                    r.limit(c) > 0 &&
                                    System.currentTimeMillis() - r.since >= r.limit(c)
                            )
                                b.answer(c, 0, System.currentTimeMillis())
                            b.active = null
                            v.save()
                            abandon = false
                        }) {
                            Text("Прервать")
                        }
                    },
                )
        }
        val next = nextAlarm(c, LocalDateTime.now(), done)
        Text(
            if (next == null) "Напоминания выключены"
            else "Напоминание  •  " + next.format(DateTimeFormatter.ofPattern("dd.MM 'в' HH:mm")),
            fontSize = 14.sp,
        )
    }
    Text(
        "🔥 Дней подряд  ${b.series(c).first}     ⭐ Звёзд  ${b.history.size}",
        fontWeight = FontWeight.Bold,
    )
    if (b.active == null) Action("Другие режимы", false) { v.page = "Режимы" }
    Action("Статистика", false) { v.page = "Статистика" }
    Action("Поделиться результатом", false) {
        v.preview =
            b.history.lastOrNull { it.day == date.toString() && it.mode == DAILY }?.report
                ?: b.report(c)
    }
    TextButton({ v.page = "Конфиденциальность" }) { Text("Политика конфиденциальности") }
}

@Composable
fun Modes(v: Trainer) {
    val c = v.c
    for (m in listOf(FACTORS, ERR, FREE, CALM, ALL, RECORD)) Action(
        m,
        false,
        m != ERR || v.book.weak(c).isNotEmpty(),
    ) {
        v.start(m)
    }
    Panel {
        Title("Умножение на число")
        Grid((c.low..c.high).toList(), emptyList()) { v.start(TIMES, it) }
    }
}

@Composable
fun Grid(values: List<Int>, selected: List<Int>, click: (Int) -> Unit) {
    values.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { n ->
                FilterChip(n in selected, { click(n) }, { Text("$n") }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun Game(v: Trainer, r: Round, rev: Int) {
    val c = v.c
    val limit = r.limit(c)
    var now by remember(r.since) { mutableLongStateOf(System.currentTimeMillis()) }
    val left = (limit - (now - r.since)).coerceIn(0, limit)
    LaunchedEffect(rev, r.since) {
        if (!r.waiting) {
            delay(max(0L, r.resumeAt - System.currentTimeMillis()))
            v.advance(r)
        } else if (limit > 0) {
            while (System.currentTimeMillis() - r.since < limit) {
                now = System.currentTimeMillis()
                delay(35)
            }
            v.respond(r, 0)
        }
    }
    val goal =
        when (r.mode) {
            DAILY,
            TIMES,
            FACTORS -> c.goal
            SINGLE -> c.need
            else -> 0
        }
    Text(
        if (goal > 0) "Подряд   ${r.streak} из $goal"
        else if (r.mode == ALL) "Осталось  ${r.todo.size}"
        else "Подряд  ${r.streak}   •   Всего  ${r.n}",
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
    )
    if (goal > 0)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(goal) {
                Box(
                    Modifier.weight(1f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (it < r.streak) mint else Color.Gray.copy(alpha = .25f))
                )
            }
        }
    if (limit > 0) {
        val p = left.toFloat() / limit
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Bar(p, if (p > .5) mint else if (p > .25) yellow else red) }
            Text("  ${(left+999)/1000} с")
        }
    }
    val a = if (r.reverse) r.k % 100 else r.k / 100
    val b = if (r.reverse) r.k / 100 else r.k % 100
    Text(
        if (r.mode == FACTORS) {
            if (r.waiting) "? × ? = ${r.k.product()}" else r.k.equation()
        } else "$a × $b = " + if (r.waiting) "?" else "${a*b}",
        fontSize = if (a * b >= 100) 34.sp else 41.sp,
        fontWeight = FontWeight.Black,
        modifier = Modifier.padding(vertical = 12.dp),
    )
    Text(
        when {
            r.waiting -> if (r.mode == FACTORS) "Какие числа нужно умножить?" else "Выбери ответ"
            r.correct -> "Верно!"
            r.chosen == 0 -> "Время вышло. Запомни ответ"
            else -> "Давай запомним!"
        }
    )
    r.answers.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { n ->
                val color =
                    when {
                        r.waiting -> purple
                        n == r.correctAnswer -> mint
                        n == r.chosen -> red
                        else -> Color.Gray
                    }
                Surface(
                    { if (r.waiting) v.respond(r, n) },
                    Modifier.weight(1f).height(74.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = color,
                    contentColor = Color.White,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            if (r.mode == FACTORS) n.factorPair() else "$n",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = if (r.mode == FACTORS) 25.sp else 29.sp,
                        )
                    }
                }
            }
        }
    }
    if (r.mode != DAILY)
        TextButton({
            if (r.n == 0) {
                v.book.active = null
                v.save()
                v.page = "Домой"
            } else v.finish()
        }) {
            Text(if (r.n == 0) "Отменить" else "Завершить тренировку")
        }
}

@Composable
fun Preview(v: Trainer) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = { v.preview = "" },
        title = { Text("Отчёт для родителей") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!v.c.canShare()) {
                    Text("Отправка и копирование отключены в настройках «Родителям».", color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                }
                Text(v.preview)
                if (v.c.canShare()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Проверь, что выбрал нужного получателя.", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            if (!v.c.canShare()) TextButton({ v.preview = "" }) { Text("Закрыть") }
            else TextButton({
                ctx.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, v.preview)
                        },
                        "Отправить отчёт",
                    )
                )
            }) {
                Text("Отправить")
            }
        },
        dismissButton = {
            if (v.c.canShare()) TextButton({
                ctx.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Отчёт", v.preview))
            }) {
                Text("Копировать")
            }
        },
    )
}

@Composable
fun Confetti() {
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, androidx.compose.animation.core.tween(2100)) }
    Canvas(Modifier.fillMaxSize()) {
        repeat(56) {
            val t = progress.value * 1.6f - (it % 9) * .055f
            drawCircle(
                listOf(yellow, mint, purple, red)[it % 4],
                (3 + it % 4).dp.toPx(),
                Offset(
                    size.width * ((it * 73) % 101) / 100f + sin(t * 12 + it) * 26,
                    size.height * t * t,
                ),
            )
        }
    }
}
