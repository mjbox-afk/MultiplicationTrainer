package ru.umno

import android.app.*
import android.content.*
import android.os.*
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.*
import androidx.room.*
import com.google.gson.Gson
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.*

@androidx.room.Entity data class Snapshot(@PrimaryKey val id: Int, val json: String)

@Dao
interface Saves {
    @Query("SELECT * FROM Snapshot ORDER BY id") suspend fun read(): List<Snapshot>

    @Query("DELETE FROM Snapshot") suspend fun clear()

    @Insert suspend fun put(rows: List<Snapshot>)

    @Transaction
    suspend fun save(json: String) {
        clear()
        put(json.chunked(100000).mapIndexed { i, part -> Snapshot(i, part) })
    }
}

@Database(entities = [Snapshot::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun saves(): Saves
}

val Context.prefs by preferencesDataStore("config")
val gson = Gson()
val configKey = stringPreferencesKey("config")

suspend fun Context.config(): Config {
    val saved = prefs.data.first()[configKey] ?: return Config()
    val cfg = decodeConfig(saved)
    if (!com.google.gson.JsonParser.parseString(saved).asJsonObject.has("reportsPolicyVersion"))
        prefs.edit { if (it[configKey] == saved) it[configKey] = gson.toJson(cfg) }
    return cfg
}

fun Context.flags() = getSharedPreferences("alarm", Context.MODE_PRIVATE)

private const val ALARM_ACTION = "ru.umno.ALARM"
private const val PLANNED_AT = "planned_at"

fun canExact(ctx: Context): Boolean =
    Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

/** Keep a still-valid due alarm on re-opening; consume it only in the receiver. */
@Synchronized
fun schedule(ctx: Context, c: Config, done: Boolean, advance: Boolean = false) {
    val am = ctx.getSystemService(AlarmManager::class.java)
    val store = ctx.flags()
    val now = LocalDateTime.now()
    val zone = ZoneId.systemDefault()
    val previous = store.getLong(PLANNED_AT, 0)
    val due = if (previous > 0) Instant.ofEpochMilli(previous).atZone(zone).toLocalDateTime() else null
    val next = if (!advance && due != null && reminderDue(c, due, now, done)) due
        else nextAlarm(c, now, done)
    val whenMs = next?.atZone(zone)?.toInstant()?.toEpochMilli() ?: 0L
    val intent = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, Reminder::class.java).setAction(ALARM_ACTION).putExtra(PLANNED_AT, whenMs),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    am.cancel(intent)
    store.edit().putLong(PLANNED_AT, whenMs).apply()
    if (done || !c.enabled) ctx.getSystemService(NotificationManager::class.java).cancel(71)
    if (whenMs == 0L) return
    if (canExact(ctx)) {
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, intent)
            return
        } catch (_: SecurityException) {
            // Access may have been revoked between checking and scheduling.
        }
    }
    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, intent)
}

fun postReminder(ctx: Context, c: Config, test: Boolean = false): Boolean {
    val nm = ctx.getSystemService(NotificationManager::class.java)
    if ((Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) || !nm.areNotificationsEnabled()) return false
    val channel = "daily${c.sound}${c.buzz}"
    nm.createNotificationChannel(
        NotificationChannel(channel, "Задание дня", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(c.buzz)
            if (!c.sound) setSound(null, null)
        }
    )
    if (nm.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
    val open = PendingIntent.getActivity(
        ctx, if (test) 3 else 2,
        Intent(ctx, Main::class.java).apply {
            if (!test) action = "train"
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    nm.notify(if (test) 72 else 71, Notification.Builder(ctx, channel)
        .setSmallIcon(R.drawable.notice)
        .setContentTitle(if (test) "Проверка уведомлений" else "Пора повторить таблицу умножения!")
        .setContentText(if (test) "Уведомления работают. Проверьте также точное время." else "Набери ${c.goal} верных ответов подряд")
        .setContentIntent(open)
        .setAutoCancel(true)
        .build())
    return true
}

class Reminder : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val async = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val c = ctx.config()
                val now = LocalDateTime.now()
                val store = ctx.flags()
                val done = store.getString("day", "") == now.toLocalDate().toString()
                val isAlarm = i.action == ALARM_ACTION
                val plannedMs = i.getLongExtra(PLANNED_AT, 0L)
                val planned = if (plannedMs > 0L) Instant.ofEpochMilli(plannedMs)
                    .atZone(ZoneId.systemDefault()).toLocalDateTime() else null
                val current = plannedMs > 0L && plannedMs == store.getLong(PLANNED_AT, 0L)
                if (isAlarm && !current) return@launch
                schedule(ctx, c, done, advance = isAlarm || i.action == Intent.ACTION_TIME_CHANGED ||
                    i.action == Intent.ACTION_TIMEZONE_CHANGED)
                if (isAlarm && planned != null && reminderDue(c, planned, now, done))
                    postReminder(ctx, c)
            } finally {
                async.finish()
            }
        }
    }
}

class Trainer(val app: Application) : AndroidViewModel(app) {
    private val db = Room.databaseBuilder(app, Db::class.java, "training.db").build()
    private val mutex = Mutex()
    var book = Book()
    var c by mutableStateOf(Config())
    var page by mutableStateOf("Загрузка")
    var revision by mutableIntStateOf(0)
    var result by mutableStateOf("")
    var preview by mutableStateOf("")
    var jump = false
    var date by mutableStateOf(LocalDate.now())

    init {
        viewModelScope.launch {
            c = app.config()
            val rows = db.saves().read()
            if (rows.isNotEmpty())
                book = gson.fromJson(rows.joinToString("") { it.json }, Book::class.java)
            // Older versions saved the profile name in the header of each report.
            val scrubbed = book.scrubReports()
            if (scrubbed) save()
            rollover()
            page = if (book.active != null) "Игра" else "Домой"
            if (book.active?.let { !it.waiting && book.finished(c) } == true) finish()
            if (jump) daily()
            alarms()
        }
    }

    fun rollover() {
        date = LocalDate.now()
        if (book.active?.day?.let { it != date.toString() } == true) {
            book.active = null
            page = "Домой"
            save()
        }
    }

    fun alarms() {
        val done = book.done()
        app.flags().edit().putString("day", if (done) LocalDate.now().toString() else "").apply()
        schedule(app, c, done)
    }

    fun save(reschedule: Boolean = false) {
        revision++
        val snapshot = gson.toJson(book)
        val cfg = gson.toJson(c)
        viewModelScope.launch {
            mutex.withLock {
                db.saves().save(snapshot)
                app.prefs.edit { it[configKey] = cfg }
                if (reschedule) alarms()
            }
        }
    }

    fun daily() {
        if (page == "Загрузка") {
            jump = true
            return
        }
        if (!book.done()) start(DAILY)
    }

    fun start(mode: String, param: Int = 0) {
        rollover()
        book.begin(c, mode, param)
        if (book.active != null) {
            page = "Игра"
            save()
        }
    }

    fun respond(r: Round, value: Int) {
        if (book.active !== r || page != "Игра") return
        rollover()
        if (book.answer(c, value, System.currentTimeMillis())) {
            if (c.buzz)
                app.getSystemService(Vibrator::class.java)
                    .vibrate(
                        VibrationEffect.createOneShot(
                            if (r.correct) 25 else 80,
                            VibrationEffect.DEFAULT_AMPLITUDE,
                        )
                    )
            if (c.sound && !(book.finished(c) && r.mode == DAILY))
                tone(
                    if (r.correct) android.media.ToneGenerator.TONE_PROP_BEEP
                    else android.media.ToneGenerator.TONE_PROP_NACK
                )
            if (book.finished(c) && r.mode == DAILY) {
                finish()
            } else save()
        }
    }

    fun tone(id: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val t = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 45)
                try {
                    t.startTone(id, 300)
                    delay(400)
                } finally {
                    t.release()
                }
            }
        }
    }

    fun advance(r: Round) {
        if (book.active !== r || r.waiting) return
        if (book.finished(c)) finish()
        else {
            book.ask(c, System.currentTimeMillis())
            save()
        }
    }

    fun finish() {
        val r = book.close(c)
        result = r.report
        page = "Итог"
        if (c.sound) tone(android.media.ToneGenerator.TONE_PROP_ACK)
        alarms()
        save()
    }

    fun update(cfg: Config, b: Book = book) {
        if (cfg.pool() != c.pool() || cfg.need != c.need) b.scores.clear()
        c = cfg
        book = b
        page = "Домой"
        save(reschedule = true)
    }
}
