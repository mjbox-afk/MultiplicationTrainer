package ru.umno

import java.time.*
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlin.math.*
import kotlin.random.Random

const val DAILY = "Задание дня"
const val ERR = "Работа над ошибками"
const val FREE = "Свободная тренировка"
const val CALM = "Без таймера"
const val ALL = "Проверка знаний"
const val RECORD = "На рекорд"
const val SINGLE = "Один пример"
const val TIMES = "На множитель"
const val FACTORS = "Найди множители"

data class Config(
    val name: String = "",
    val goal: Int = 10,
    val seconds: Int = 5,
    val choices: Int = 6,
    val low: Int = 2,
    val high: Int = 9,
    val factors: List<Int> = emptyList(),
    val threshold: Int = 10,
    val need: Int = 3,
    val chance: Int = 70,
    val pause: Int = 2,
    val enabled: Boolean = true,
    val start: Int = 1080,
    val stop: Int = 1260,
    val interval: Int = 30,
    val days: List<Int> = (1..7).toList(),
    val sound: Boolean = true,
    val buzz: Boolean = true,
    val motion: Boolean = true,
    val theme: Int = 0,
    val pin: String = "",
    val allowReports: Boolean = true,
    val reportsPolicyVersion: Int = 1,
) {
    fun canShare() = allowReports

    fun pool() =
        (low..high).flatMap { a ->
            (a..high)
                .filter { factors.isEmpty() || a in factors || it in factors }
                .map { a * 100 + it }
        }

    fun scheduled(date: LocalDate) = date.dayOfWeek.value in days
}

/** Legacy installs without a PIN used a disabled default. Keep a protected opt-out. */
fun decodeConfig(json: String): Config {
    val raw = JsonParser.parseString(json).asJsonObject
    val c = Gson().fromJson(raw, Config::class.java)
    return if (!raw.has("reportsPolicyVersion"))
        c.copy(allowReports = c.allowReports || c.pin.isBlank(), reportsPolicyVersion = 1)
    else c
}

fun clock(m: Int) = "%02d:%02d".format(m / 60, m % 60)

fun nextAlarm(c: Config, now: LocalDateTime, done: Boolean): LocalDateTime? {
    if (!c.enabled) return null
    for (i in 0L..7L) {
        val d = now.toLocalDate().plusDays(i)
        if (!c.scheduled(d) || i == 0L && done) continue
        for (m in c.start..c.stop step c.interval) {
            val t = d.atStartOfDay().plusMinutes(m.toLong())
            if (t > now) return t
        }
    }
    return null
}

/** A delayed alarm still belongs to its original scheduled day and slot. */
fun reminderDue(c: Config, planned: LocalDateTime, now: LocalDateTime, done: Boolean): Boolean {
    if (!c.enabled || done || planned.toLocalDate() != now.toLocalDate() ||
        planned > now || !c.scheduled(planned.toLocalDate()) || c.interval <= 0) return false
    val minute = planned.hour * 60 + planned.minute
    return minute in c.start..c.stop && (minute - c.start) % c.interval == 0
}

fun Int.product() = this / 100 * (this % 100)

fun Int.factorPair() = "${this/100} × ${this%100}"

fun Int.equation() = "${factorPair()} = ${product()}"

fun options(k: Int, count: Int): List<Int> {
    val a = k / 100
    val b = k % 100
    val n = k.product()
    val near =
        listOf(a, b, 1, 2, a + b, abs(a - b), 2 * a, 2 * b, 10).flatMap { listOf(n + it, n - it) }
    return ((near.filter { it in 1..144 }.shuffled() + (1..144).sortedBy { abs(it - n) })
            .distinct()
            .filter { it != n }
            .take(count - 1) + n)
        .shuffled()
}

/** Four different unordered pairs, exactly one with the requested product. */
fun factorOptions(k: Int, c: Config): List<Int> {
    val target = k.product()
    val nearby = c.pool().filter { it.product() != target }.shuffled()
        .sortedBy { abs(it.product() - target) }
    // A very narrow training range might not contain three incorrect pairs.
    val fallback = (1..12).flatMap { a -> (a..12).map { b -> a * 100 + b } }
        .filter { it.product() != target }.shuffled().sortedBy { abs(it.product() - target) }
    return ((nearby + fallback).distinct().take(3) + k).shuffled()
}

data class Skill(
    var hits: Int = 0,
    var errors: Int = 0,
    var late: Int = 0,
    var run: Int = 0,
    var time: Long = 0,
    var last: Long = 0,
) {
    val total
        get() = hits + errors

    val avg
        get() = time.toDouble() / max(1, total)

    fun known(c: Config) = run >= c.need

    fun weak(c: Config) = errors > 0 && !known(c)

    fun weight(now: Long, c: Config) =
        (if (weak(c)) 1.0 + min(10, errors) else if (known(c)) 0.4 else 2.0) *
            (1 +
                min(2.0, avg / (c.seconds * 1000.0)) +
                (if (last == 0L) 1.0 else ((now - last) / 604800000.0).coerceIn(0.0, 2.0)))
}

data class Round(
    val mode: String = DAILY,
    val day: String = LocalDate.now().toString(),
    val param: Int = 0,
    var k: Int = 0,
    var reverse: Boolean = false,
    var answers: List<Int> = emptyList(),
    var since: Long = 0,
    var chosen: Int = -1,
    var resumeAt: Long = 0,
    var n: Int = 0,
    var good: Int = 0,
    var late: Int = 0,
    var streak: Int = 0,
    var best: Int = 0,
    var fast: Int = 0,
    var ms: Long = 0,
    var duration: Long = 0,
    var todo: List<Int> = emptyList(),
    var report: String = "",
    var before: Int = 0,
) {
    val waiting
        get() = chosen < 0

    val correctAnswer
        get() = if (mode == FACTORS) k else k.product()

    val correct
        get() = chosen == correctAnswer

    fun limit(c: Config) = if (mode == CALM) 0L else c.seconds * 1000L

    fun summary() =
        "Вопросов — $n   •   Верно — $good\nОшибок — ${n-good}, из них по времени — $late\nТочность — ${percent(good,n)}%\nСреднее время — ${secs(ms/max(1,n))} с\nДлительность — ${duration/60000} мин ${duration/1000%60} с\nЛучшая серия — $best"
}

fun percent(a: Int, b: Int) = (100.0 * a / max(b, 1)).roundToInt()

fun secs(t: Long) = "%.1f".format(java.util.Locale.forLanguageTag("ru"), t / 1000.0)

fun level(p: Int) =
    when {
        p == 100 -> "Мастер умножения"
        p >= 95 -> "Эксперт"
        p >= 80 -> "Отличник"
        p >= 60 -> "Уверенный"
        p >= 40 -> "Знаток"
        p >= 20 -> "Ученик"
        else -> "Начинающий"
    }

data class Book(
    val skills: MutableMap<Int, Skill> = mutableMapOf(),
    val history: MutableList<Round> = mutableListOf(),
    val scores: MutableMap<String, Int> = sortedMapOf(),
    var active: Round? = null,
    var intensive: Boolean = false,
    var record: Int = 0,
    var lightning: Boolean = false,
    var peak: Int = 0,
) {
    fun stat(k: Int) = skills[k] ?: Skill()

    fun weak(c: Config) = c.pool().filter { stat(it).weak(c) }

    fun known(c: Config) = c.pool().count { stat(it).known(c) }

    fun score(c: Config) = percent(known(c), c.pool().size)

    fun done(d: String = LocalDate.now().toString()) =
        history.any { it.day == d && it.mode == DAILY }

    fun days() =
        history.filter { it.mode == DAILY }.map { LocalDate.parse(it.day) }.distinct().sorted()

    fun series(c: Config, today: LocalDate = LocalDate.now()): Pair<Int, Int> {
        var last: LocalDate? = null
        var run = 0
        var best = 0
        fun missed(from: LocalDate, to: LocalDate) =
            (1L..7L).any { from.plusDays(it) < to && c.scheduled(from.plusDays(it)) }
        for (d in days()) {
            run = if (last == null || missed(last, d)) 1 else run + 1
            last = d
            best = max(best, run)
        }
        return (if (last != null && missed(last, today)) 0 else run) to best
    }

    fun badges(c: Config): List<String> {
        val b = series(c).second
        return listOf(
                "🌱 Первые шаги" to history.isNotEmpty(),
                "🔥 Хорошее начало" to (b >= 3),
                "🏆 Неделя побед" to (b >= 7),
                "👑 Чемпион месяца" to (b >= 30),
                "⚡ Молния" to lightning,
                "🎯 Снайпер" to history.any { it.mode == DAILY && it.good == it.n },
                "🧠 Знаток" to (peak >= 50),
                "🌟 Отличник" to (peak >= 90),
                "💎 Мастер умножения" to (peak == 100),
            )
            .filter { it.second }
            .map { it.first }
    }

    fun begin(c: Config, mode: String, param: Int = 0, now: Long = System.currentTimeMillis()) {
        if (active != null || mode == DAILY && done() || mode == ERR && weak(c).isEmpty()) return
        active =
            Round(
                mode,
                param = param,
                todo = if (mode == ALL) c.pool().shuffled() else emptyList(),
                before = score(c),
            )
        ask(c, now)
    }

    fun ask(c: Config, now: Long) {
        val r = active ?: return
        val bad = weak(c)
        if (bad.isEmpty()) intensive = false else if (bad.size >= c.threshold) intensive = true
        val pool = c.pool()
        val candidates =
            when (r.mode) {
                ALL -> r.todo.take(1)
                SINGLE -> listOf(r.param)
                TIMES -> pool.filter { it / 100 == r.param || it % 100 == r.param }
                ERR -> bad
                else ->
                    if (intensive || bad.isNotEmpty() && Random.nextInt(100) < c.chance) bad
                    else pool.filter { it !in bad }.ifEmpty { bad }
            }
        val available =
            candidates
                .filter { it != r.k }
                .ifEmpty {
                    if (r.mode in listOf(DAILY, FREE, RECORD, CALM, FACTORS) && !intensive)
                        pool.filter { it != r.k }.ifEmpty { candidates }
                    else candidates
                }
        r.k = available.maxBy { ln(Random.nextDouble()) / stat(it).weight(now, c) }
        r.reverse = if (r.mode == TIMES) r.k % 100 == r.param else Random.nextBoolean()
        r.answers = if (r.mode == FACTORS) factorOptions(r.k, c) else options(r.k, c.choices)
        r.chosen = -1
        r.since = now
    }

    fun answer(c: Config, v: Int, now: Long): Boolean {
        val r = active ?: return false
        if (!r.waiting) return false
        val limit = r.limit(c)
        val elapsed = max(0L, now - r.since)
        val timeout = limit > 0 && elapsed >= limit
        if (!timeout && v !in r.answers) return false
        val t = if (timeout) limit else elapsed
        r.chosen = if (timeout) 0 else v
        val s = skills.getOrPut(r.k) { Skill() }
        s.time += t
        s.last = now
        r.ms += t
        r.n++
        if (timeout) {
            s.late++
            r.late++
        }
        if (r.correct) {
            s.hits++
            s.run++
            r.good++
            r.streak++
            r.fast = if (t < 2000) r.fast + 1 else 0
            if (r.fast >= 10) lightning = true
            r.best = max(r.best, r.streak)
            record = max(record, r.best)
        } else {
            s.errors++
            s.run = 0
            r.streak = 0
            r.fast = 0
        }
        if (r.mode == ALL) r.todo = r.todo.drop(1)
        val pause = if (r.correct) 350L else c.pause * 1000L
        r.duration += t + pause
        r.resumeAt = now + pause
        scores[r.day] = score(c)
        peak = max(peak, score(c))
        if (weak(c).size >= c.threshold) intensive = true
        if (weak(c).isEmpty()) intensive = false
        return true
    }

    fun finished(c: Config): Boolean {
        val r = active ?: return false
        return when (r.mode) {
            DAILY,
            TIMES,
            FACTORS -> r.streak >= c.goal
            ERR -> weak(c).isEmpty()
            ALL -> r.todo.isEmpty()
            RECORD -> !r.correct
            SINGLE -> r.streak >= c.need
            else -> false
        }
    }

    fun close(c: Config): Round {
        val r = requireNotNull(active)
        require(r.n > 0 && (r.mode != DAILY || finished(c)))
        active = null
        history.add(r)
        r.report = report(c, r)
        return r
    }

    fun delta(days: Long, c: Config): String {
        val date = LocalDate.now().minusDays(days).toString()
        val old =
            scores.keys.filter { it <= date }.maxOrNull()?.let { scores[it] }
                ?: return "мало данных"
        return "%+d п. п.".format(score(c) - old)
    }

    fun report(c: Config, r: Round? = null, span: Int = 0): String = buildString {
        val today = LocalDate.now()
        appendLine(
            if (r?.mode == DAILY) "🏆 Задание выполнено!"
            else
                r?.mode
                    ?: when (span) {
                        1 -> "За сегодня"
                        7 -> "За 7 дней"
                        else -> "Общая статистика"
                    }
        )
        appendLine((r?.day ?: today.toString()))
        if (r != null) {
            if (r.mode == DAILY || r.mode == FACTORS) appendLine("✅ Подряд — ${r.streak} из ${c.goal}")
            appendLine(r.summary())
            appendLine("Изменение за занятие — ${score(c)-r.before} п. п.")
        } else {
            val rounds =
                history.filter { span == 0 || it.day >= today.minusDays(span - 1L).toString() }
            appendLine("Завершено тренировок — ${rounds.size}")
            appendLine(
                Round(
                        n = rounds.sumOf { it.n },
                        good = rounds.sumOf { it.good },
                        late = rounds.sumOf { it.late },
                        ms = rounds.sumOf { it.ms },
                        duration = rounds.sumOf { it.duration },
                        best = rounds.maxOfOrNull { it.best } ?: 0,
                    )
                    .summary()
            )
        }
        appendLine("\n📚 Знание таблицы — ${score(c)}%")
        appendLine("${level(score(c))} • Усвоено ${known(c)} из ${c.pool().size}")
        appendLine(
            "За день — ${delta(1,c)}\nЗа неделю — ${delta(7,c)}\nЗа 30 дней — ${delta(30,c)}"
        )
        appendLine("🔥 Дней подряд — ${series(c).first}\n🏅 Рекорд — $record")
        if (weak(c).isNotEmpty())
            appendLine(
                "\nНужно повторить\n" +
                    weak(c)
                        .sortedByDescending { stat(it).errors }
                        .take(10)
                        .joinToString("\n") { it.equation() }
            )
    }
}

/** Keep the date, remove legacy profile headers before display, sharing or backup. */
fun Book.scrubReports(): Boolean {
    var changed = false
    for (r in history) {
        val lines = r.report.lines()
        if (lines.size > 1 && lines[1] != r.day) {
            val end = lines.indexOfFirst { it.endsWith(" • " + r.day) }
            r.report = if (end > 0) {
                (listOf(lines.first(), r.day) + lines.drop(end + 1)).joinToString("\n")
            } else {
                listOf(r.mode, r.day, r.summary()).joinToString("\n")
            }
            changed = true
        }
    }
    return changed
}
