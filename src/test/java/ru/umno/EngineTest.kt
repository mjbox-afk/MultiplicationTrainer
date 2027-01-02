package ru.umno

import com.google.gson.Gson
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    val c = Config()
    val b = Book()

    fun play(ok: Boolean = true, ms: Long = 900, cfg: Config = c) {
        val r = b.active!!
        assertTrue(
            b.answer(
                cfg,
                if (ok) r.correctAnswer else r.answers.first { it != r.correctAnswer },
                r.since + ms,
            )
        )
        if (!b.finished(cfg)) b.ask(cfg, r.resumeAt)
    }

    @Test
    fun pool() {
        assertEquals(36, c.pool().size)
        assertEquals(8, c.copy(factors = listOf(7)).pool().size)
        assertFalse(807 in c.pool())
    }

    @Test
    fun choices() {
        for (k in c.copy(low = 1, high = 12).pool()) for (n in 2..8 step 2) repeat(10) {
            val a = options(k, n)
            assertEquals(n, a.distinct().size)
            assertEquals(1, a.count { it == k.product() })
            assertTrue(a.all { it in 1..144 })
        }
    }

    @Test
    fun reverseChoicesAlwaysHaveOneCorrectPair() {
        val full = c.copy(low = 1, high = 12)
        for (k in full.pool()) repeat(20) {
            for (cfg in listOf(full, c.copy(low = k / 100, high = k % 100), c.copy(low = 1, high = 1))) {
                val choices = factorOptions(k, cfg)
                assertEquals(4, choices.distinct().size)
                assertEquals(1, choices.count { it.product() == k.product() })
                assertTrue(k in choices)
                assertTrue(choices.all { it / 100 in 1..12 && it % 100 in (it / 100)..12 })
            }
        }
        // 2 × 6, 3 × 4 and 1 × 12 all give 12.
        assertFalse(304 in factorOptions(206, full))
        assertFalse(112 in factorOptions(206, full))
    }

    @Test
    fun reverseTrainingUsesErrorsAndStatistics() {
        b.begin(c, FACTORS)
        repeat(3) { play() }
        val wrongKey = b.active!!.k
        play(false)
        assertTrue(wrongKey in b.weak(c))
        assertEquals(0, b.active!!.streak)
        repeat(10) { play() }
        assertTrue(b.finished(c))
        val r = b.close(c)
        assertEquals(13, r.good)
        assertEquals(14, r.n)
        assertTrue(r.report.contains(FACTORS))
        assertTrue(r.report.contains("10 из 10"))
        assertFalse(b.done())
    }

    @Test
    fun reverseTimeoutAndRestore() {
        val cfg = c.copy(low = 8, high = 8, choices = 8)
        b.begin(cfg, FACTORS)
        val g = Gson()
        val restored = g.fromJson(g.toJson(b), Book::class.java)
        val r = restored.active!!
        assertEquals(4, r.answers.size)
        assertEquals(808, r.correctAnswer)
        assertFalse(restored.answer(cfg, 64, r.since + 100))
        assertTrue(restored.answer(cfg, 808, r.since + 5000))
        assertFalse(r.correct)
        assertEquals(1, r.late)
        assertEquals(listOf(808), restored.weak(cfg))
        restored.ask(cfg, r.resumeAt)
        assertTrue(restored.answer(cfg, 808, r.since + 4999))
        assertTrue(r.correct)
        assertEquals(1, r.streak)
    }

    @Test
    fun ten() {
        b.begin(c, DAILY)
        repeat(9) { play() }
        val k = b.active!!.k
        play(false)
        assertEquals(0, b.active!!.streak)
        assertTrue(k in b.weak(c))
        repeat(9) { play() }
        assertFalse(b.finished(c))
        play()
        assertTrue(b.finished(c))
        assertFalse(b.done())
        val r = b.close(c)
        assertTrue(b.done())
        assertTrue(r.report.contains("10 из 10"))
        assertTrue(r.report.contains("Вопросов — 20"))
        assertTrue(r.report.contains("95%"))
        b.begin(c, DAILY)
        assertNull(b.active)
    }

    @Test
    fun fiveSecondDefaultKeepsSavedLimit() {
        assertEquals(5, c.seconds)
        val saved = Gson().fromJson("""{"seconds":4}""", Config::class.java)
        assertEquals(4000L, Round().limit(saved))
        b.begin(c, DAILY)
        play(ms = 4999)
        assertEquals(1, b.active!!.good)
    }

    @Test
    fun privateReports() {
        val named = c.copy(name = "Лисёнок")
        assertTrue(named.canShare())
        assertTrue(named.copy(pin = "hash").canShare())
        assertFalse(named.copy(allowReports = false).canShare())
        assertFalse(named.copy(pin = "hash", allowReports = false).canShare())
        assertFalse(b.report(named).contains(named.name))
        val r = Round()
        r.report = "Итог\nЛисёнок • " + r.day + "\nВерно 10"
        b.history.add(r)
        assertTrue(b.scrubReports())
        assertEquals("Итог\n" + r.day + "\nВерно 10", r.report)
        assertFalse(b.scrubReports())
    }

    @Test
    fun sharingDefaultsAndMigration() {
        assertTrue(Config().canShare())
        assertTrue(decodeConfig("""{"allowReports":false,"pin":"","seconds":7}""").canShare())
        assertEquals(7, decodeConfig("""{"allowReports":false,"pin":"","seconds":7}""").seconds)
        assertFalse(decodeConfig("""{"allowReports":false,"pin":"hash"}""").canShare())
        assertTrue(decodeConfig("""{"allowReports":true,"pin":"hash"}""").canShare())
        val disabled = Config(allowReports = false)
        assertFalse(decodeConfig(Gson().toJson(disabled)).canShare())
        assertTrue(decodeConfig(Gson().toJson(Config())).canShare())
        assertTrue(decodeConfig("{}").canShare())
    }

    @Test
    fun timeoutAndDuplicate() {
        b.begin(c, DAILY)
        val r = b.active!!
        assertTrue(b.answer(c, r.k.product(), r.since + 5000))
        assertFalse(b.answer(c, r.k.product(), r.since + 5010))
        assertEquals(1, r.n)
        assertEquals(1, r.late)
        assertFalse(r.correct)
    }

    @Test
    fun intensive() {
        val bad = c.pool().take(10)
        bad.forEach { b.skills[it] = Skill(errors = 1) }
        b.begin(c, FREE)
        var last = 0
        repeat(30) {
            val k = b.active!!.k
            assertTrue(k in bad)
            if (b.weak(c).size > 1) assertNotEquals(last, k)
            last = k
            play()
        }
        assertFalse(b.intensive)
        assertEquals(10, b.known(c))
        assertEquals(28, b.score(c))
        b.close(c)
        assertFalse(b.done())
    }

    @Test
    fun relearn() {
        b.begin(c, SINGLE, 708)
        repeat(3) { play() }
        assertTrue(b.stat(708).known(c))
        b.close(c)
        b.begin(c, SINGLE, 708)
        play(false)
        assertEquals(listOf(708), b.weak(c))
    }

    @Test
    fun restore() {
        b.begin(c, DAILY)
        play(false)
        play()
        val g = Gson()
        val copy = g.fromJson(g.toJson(b), Book::class.java)
        assertEquals(b, copy)
        assertEquals(c, g.fromJson(g.toJson(c), Config::class.java))
        play(ms = 5100)
        assertEquals(1, b.active!!.late)
    }

    @Test
    fun calm() {
        b.begin(c, CALM)
        play(ms = 30000)
        assertEquals(1, b.active!!.good)
    }

    @Test
    fun notifications() {
        val t = LocalDateTime.of(2026, 12, 29, 18, 0)
        assertEquals(t.plusMinutes(30), nextAlarm(c, t, false))
        assertEquals(t.plusDays(1), nextAlarm(c, t, true))
        assertEquals(t.plusDays(1), nextAlarm(c, t.plusHours(3), false))
        assertNull(nextAlarm(c.copy(enabled = false), t, false))
        assertNull(nextAlarm(c.copy(days = emptyList()), t, false))
    }

    @Test
    fun delayedReminderStillDeliveredWithinItsDay() {
        val planned = LocalDateTime.of(2026, 12, 31, 18, 0)
        val fixed = c.copy(start = 1080, stop = 1080)
        assertTrue(reminderDue(fixed, planned, planned.plusMinutes(40), false))
        assertTrue(reminderDue(fixed, planned, planned, false))
        assertFalse(reminderDue(fixed, planned, planned.minusSeconds(1), false))
        assertFalse(reminderDue(fixed, planned, planned.plusDays(1), false))
        assertFalse(reminderDue(fixed, planned, planned.plusMinutes(1), true))
        assertFalse(reminderDue(fixed.copy(enabled = false), planned, planned, false))
        assertFalse(reminderDue(fixed.copy(days = emptyList()), planned, planned, false))
        assertFalse(reminderDue(fixed.copy(start = 1090, stop = 1090), planned, planned, false))
        assertFalse(reminderDue(c, planned.plusMinutes(1), planned.plusMinutes(2), false))
    }

    @Test
    fun progress() {
        b.scores[LocalDate.now().minusDays(7).toString()] = 50
        b.scores[LocalDate.now().minusDays(1).toString()] = 75
        c.pool().forEach { b.skills[it] = Skill(hits = 3, run = 3) }
        assertEquals(100, b.score(c))
        assertEquals("+25 п. п.", b.delta(1, c))
        assertEquals("+50 п. п.", b.delta(7, c))
    }

    @Test
    fun assessment() {
        b.begin(c, ALL)
        val asked = mutableSetOf<Int>()
        repeat(36) {
            asked.add(b.active!!.k)
            play()
        }
        assertEquals(36, asked.size)
        assertTrue(b.finished(c))
    }

    @Test
    fun scheduledDaysSkipWeekend() {
        val school = c.copy(days = (1..5).toList())
        val fri = LocalDate.of(2026, 12, 25)
        b.history.add(Round(day = fri.toString()))
        b.history.add(Round(day = fri.plusDays(3).toString()))
        assertEquals(2 to 2, b.series(school, fri.plusDays(4)))
        assertEquals(0 to 2, b.series(school, fri.plusDays(5)))
        assertEquals(
            fri.plusDays(3).atTime(18, 0),
            nextAlarm(school, fri.atTime(19, 0), true),
        )
    }

    @Test
    fun previousReportDoesNotChange() {
        b.begin(c, DAILY)
        repeat(10) { play() }
        val completed = b.close(c)
        val original = completed.report
        b.begin(c, FREE)
        play(false)
        b.close(c)
        assertEquals(original, b.history.first().report)
        assertTrue(b.report(c, span = 1).contains("Вопросов — 11"))
        assertTrue(b.report(c, span = 7).contains("Ошибок — 1"))
    }

    @Test
    fun lastAnswerAfterRestartStillExpires() {
        b.begin(c, DAILY)
        val json = Gson().toJson(b)
        val restored = Gson().fromJson(json, Book::class.java)
        val r = restored.active!!
        restored.answer(c, r.k.product(), r.since + 12000)
        assertFalse(r.correct)
        assertEquals(5000L, r.ms)
        assertEquals(1, restored.stat(r.k).late)
    }

    @Test
    fun singlePairCanRepeat() {
        val only = c.copy(low = 8, high = 8, threshold = 1)
        b.begin(only, DAILY)
        play(false, cfg = only)
        assertTrue(b.intensive)
        repeat(10) { play(cfg = only) }
        assertTrue(b.finished(only))
        assertEquals(100, b.score(only))
        assertFalse(b.intensive)
    }
}
