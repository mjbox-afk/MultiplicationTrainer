package ru.umno

import android.content.*
import android.os.*
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

@Composable
fun Stats(v: Trainer) {
    val b = v.book
    val c = v.c
    var sel by remember { mutableIntStateOf(0) }
    Panel {
        Title("Карта знаний")
        Text("🟢 Знаю   🟡 Учу   🔴 Повторить\nСерые клетки ещё не открыты", fontSize = 14.sp)
        val pool = c.pool()
        val nums = listOf(0) + (c.low..c.high)
        nums.forEach { a ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                nums.forEach { d ->
                    val k = min(a, d) * 100 + max(a, d)
                    val s = b.stat(k)
                    val label =
                        when {
                            a + d == 0 -> "×"
                            a * d == 0 -> "${a+d}"
                            k !in pool -> ""
                            else -> "${a*d}"
                        }
                    val color =
                        when {
                            a * d == 0 || k !in pool -> Color.Transparent
                            s.known(c) -> mint
                            s.weak(c) -> red
                            s.total > 0 -> yellow
                            else -> Color.Gray.copy(alpha = .19f)
                        }
                    Box(
                        Modifier.weight(1f)
                            .height(30.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(color)
                            .clickable(k in pool) { sel = k },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            fontSize = if (nums.size > 10) 9.sp else 12.sp,
                            maxLines = 1,
                            color =
                                when (color) {
                                    mint,
                                    red -> Color.White
                                    yellow -> Color.Black
                                    else -> Color.Unspecified
                                },
                        )
                    }
                }
            }
        }
    }
    if (sel > 0) {
        val s = b.stat(sel)
        AlertDialog(
            { sel = 0 },
            title = { Title(sel.equation()) },
            text = {
                Text(
                    "Показов — ${s.total}\nВерно — ${s.hits} (${percent(s.hits,s.total)}%)\nОшибок — ${s.errors}, по времени — ${s.late}\nПодряд — ${s.run}\nСреднее время — ${secs(s.avg.toLong())} с\nПоследний ответ — " +
                        if (s.last == 0L) "—"
                        else
                            Instant.ofEpochMilli(s.last)
                                .atZone(ZoneId.systemDefault())
                                .toLocalDate()
                )
            },
            confirmButton = {
                TextButton({ v.start(SINGLE, sel) }, enabled = b.active == null) {
                    Text("Повторить")
                }
            },
            dismissButton = { TextButton({ sel = 0 }) { Text("Закрыть") } },
        )
    }
    Panel {
        Text(b.report(c))
        Text("Максимум дней подряд — ${b.series(c).second}")
        val studied = c.pool().filter { b.stat(it).total > 0 }
        if (studied.isNotEmpty()) {
            Text("Медленнее всего", fontWeight = FontWeight.Bold)
            studied
                .sortedByDescending { b.stat(it).avg }
                .take(3)
                .forEach { Text(it.equation() + "   •   " + secs(b.stat(it).avg.toLong()) + " с") }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("День" to 1, "Неделя" to 7, "Всё" to 0).forEach { (label, n) ->
            Button(
                { v.preview = b.report(c, span = n) },
                Modifier.weight(1f),
                contentPadding = PaddingValues(3.dp),
            ) {
                Text("↗ $label")
            }
        }
    }
    Panel {
        Title("Прогресс")
        val groups = b.history.groupBy { it.day }.toSortedMap().values.toList().takeLast(14)
        if (groups.isEmpty()) Text("Здесь появятся графики после занятия.")
        else {
            Text("Последние ${groups.size} дн. занятий")
            Chart("Знания, %", b.scores.toSortedMap().values.toList().takeLast(14), mint)
            Chart(
                "Время ответа, мс",
                groups.map { g -> (g.sumOf { it.ms } / max(1, g.sumOf { it.n })).toInt() },
                purple,
            )
            Chart("Ошибки", groups.map { g -> g.sumOf { it.n - it.good } }, red)
        }
    }
    Panel {
        Title("Календарь заданий")
        var month by remember { mutableStateOf(YearMonth.now()) }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton({ month = month.minusMonths(1) }) { Text("‹") }
            Text(
                month.format(
                    DateTimeFormatter.ofPattern("LLLL yyyy", java.util.Locale.forLanguageTag("ru"))
                )
            )
            TextButton({ month = month.plusMonths(1) }, enabled = month < YearMonth.now()) {
                Text("›")
            }
        }
        Row {
            listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEach {
                Text(it, Modifier.weight(1f), textAlign = TextAlign.Center)
            }
        }
        val offset = month.atDay(1).dayOfWeek.value - 1
        val days = b.days()
        (1 - offset..month.lengthOfMonth()).chunked(7).forEach { week ->
            Row {
                repeat(7) { i ->
                    val d = week.getOrNull(i) ?: 0
                    val yes = d > 0 && month.atDay(d) in days
                    Text(
                        if (d > 0) "$d" else "",
                        Modifier.weight(1f)
                            .background(
                                if (yes) mint else Color.Transparent,
                                RoundedCornerShape(20.dp),
                            )
                            .padding(4.dp),
                        color = if (yes) Color.White else Color.Unspecified,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
    Panel {
        Title("Награды")
        Text("⭐ ${b.history.size}")
        b.badges(c).forEach { Text(it) }
    }
    Title("История занятий")
    var count by remember { mutableIntStateOf(15) }
    b.history.asReversed().take(count).forEach { r ->
        Action("${r.day}  •  ${r.mode}\nВерно ${r.good} из ${r.n}   ↗", false) {
            v.preview = r.report
        }
    }
    if (count < b.history.size) TextButton({ count += 20 }) { Text("Показать ещё") }
}

@Composable
fun Chart(name: String, data: List<Int>, color: Color) {
    if (data.isEmpty()) return
    Text("$name   •   ${data.first()} → ${data.last()}")
    Canvas(Modifier.fillMaxWidth().height(54.dp)) {
        val w = size.width / data.size
        data.forEachIndexed { i, y ->
            val h = max(2f, size.height * y / max(1, data.max()))
            drawRoundRect(
                color,
                Offset(w * i, size.height - h),
                Size(w * .82f, h),
                CornerRadius(5f),
            )
        }
    }
}
