package com.game100.app.scan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.game100.app.MainActivity
import com.game100.app.R
import com.game100.app.market.*
import com.game100.app.history.SignalDatabase
import com.game100.app.history.SignalEntity
import com.game100.app.strategy.StrategyEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.currentCoroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class GameScanService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()
    private val pairs = listOf("XAUUSD", "GBPUSD", "EURUSD")
    private val watches = java.util.concurrent.ConcurrentHashMap<String, StrategyEngine.Watch>()
    private val rangeKeys = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val watchCloseTimes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val watchKeys = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val usedRanges = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val signalLimitLock = Any()
    @Volatile private var refreshSeconds = 15L
    @Volatile private var minScore = 60
    @Volatile private var sessionFilter = false
    @Volatile private var enabledPairs = pairs.toSet()
    private var lastStatus = "Connecting to BiQuote"

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Connecting to BiQuote market data"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (intent?.action == ACTION_STOP) {
            prefs.edit().putBoolean("scanner_running", false).apply()
            scope.coroutineContext.cancelChildren()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        refreshSeconds = (intent?.getIntExtra(EXTRA_REFRESH_SECONDS, prefs.getInt("refresh_seconds", 15)) ?: 15).coerceIn(10, 30).toLong()
        minScore = (intent?.getIntExtra(EXTRA_MIN_SCORE, prefs.getInt("min_score", 60)) ?: 60).coerceIn(40, 90)
        sessionFilter = intent?.getBooleanExtra(EXTRA_SESSION_FILTER, prefs.getBoolean("session_filter", false))
            ?: prefs.getBoolean("session_filter", false)
        enabledPairs = intent?.getStringArrayListExtra(EXTRA_ENABLED_PAIRS)?.toSet()?.intersect(pairs.toSet())
            ?: pairs.filter { prefs.getBoolean("enabled_$it", true) }.toSet()
        prefs.edit().putBoolean("scanner_running", true).putInt("refresh_seconds", refreshSeconds.toInt())
            .putInt("min_score", minScore).apply()
        pairs.forEach { prefs.edit().putBoolean("enabled_$it", it in enabledPairs).apply() }
        restoreWatchState()
        if (scope.isActive && scanJob?.isActive != true) scanJob = scope.launch { scanLoop() }
        return START_STICKY
    }

    private var scanJob: Job? = null
    private suspend fun scanLoop() {
        val power = getSystemService(PowerManager::class.java)
        val wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GAME100:MarketScan")
        while (currentCoroutineContext().isActive) {
            try {
                wakeLock.acquire(25_000L)
                val results = coroutineScope { pairs.map { pair -> async(Dispatchers.IO) { if (pair in enabledPairs) scanPair(pair) else "$pair DISABLED" } }.awaitAll() }
                results.forEach { report -> val pair = pairs.firstOrNull { report.startsWith(it) } ?: return@forEach; getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("status_$pair", report).apply() }
                lastStatus = results.joinToString(" · ")
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(lastStatus))
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
            }
            delay(refreshSeconds * 1000)
        }
    }

    private fun persistWatchState(pair: String) {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val watch = watches[pair]
        if (watch == null) {
            prefs.edit().remove("watch_$pair").apply()
            return
        }
        val data = JSONObject().put("direction", watch.direction.name)
            .put("top", watch.range.top).put("bottom", watch.range.bottom)
            .put("middle", watch.range.middle).put("atr", watch.range.atr)
            .put("sweepExtreme", watch.sweepExtreme).put("expiresAt", watch.expiresAtMs)
            .put("closeAt", watchCloseTimes[pair] ?: 0L).put("key", watchKeys[pair] ?: "")
        prefs.edit().putString("watch_$pair", data.toString()).apply()
    }

    private fun restoreWatchState() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        pairs.forEach { pair ->
            if (watches.containsKey(pair)) return@forEach
            val raw = prefs.getString("watch_$pair", null) ?: return@forEach
            try {
                val data = JSONObject(raw)
                val range = RangeBox(data.getDouble("top"), data.getDouble("bottom"),
                    data.getDouble("middle"), data.getDouble("atr"))
                val watch = StrategyEngine.Watch(Direction.valueOf(data.getString("direction")),
                    range, data.getDouble("sweepExtreme"), data.getLong("expiresAt"))
                if (System.currentTimeMillis() < watch.expiresAtMs) {
                    watches[pair] = watch
                    watchCloseTimes[pair] = data.optLong("closeAt")
                    watchKeys[pair] = data.optString("key")
                } else prefs.edit().remove("watch_$pair").apply()
            } catch (_: Exception) {
                prefs.edit().remove("watch_$pair").apply()
            }
        }
    }

    private suspend fun scanPair(pair: String): String = withContext(Dispatchers.IO) {
        try {
            val quote = try {
                getJson("https://biquote.io/api/$pair?allowStale=false")
            } catch (_: Exception) {
                val last = getJson("https://biquote.io/api/$pair")
                if (last.optString("marketState").equals("closed", true)) return@withContext "$pair MARKET CLOSED"
                throw IllegalStateException("Live quote unavailable")
            }
            val price = quote.optDouble("mid", Double.NaN)
            val stamp = parseTime(quote.optString("timestamp"))
            if (!price.isFinite() || price <= 0.0 || stamp <= 0L ||
                stamp > System.currentTimeMillis() + 60_000L ||
                System.currentTimeMillis() - stamp > 5 * 60_000L) return@withContext "$pair DATA OFFLINE"
            val tradeStatus = trackActiveSignal(pair, price)
            if (sessionFilter && !isLondonOrNewYorkSession()) return@withContext "$pair OUTSIDE SESSION"
            val m15 = candles(pair, "15m", 100)
            val m1 = candles(pair, "1m", 100)
            val closed15 = m15.filterNot { it.isOpen }
            val closed1 = m1.filterNot { it.isOpen }
            val nowMs = System.currentTimeMillis()
            if (closed1.isEmpty() || closed15.isEmpty() ||
                parseTime(closed1.last().openTime) <= 0L || parseTime(closed15.last().openTime) <= 0L ||
                parseTime(closed1.last().openTime) > nowMs + 60_000L ||
                parseTime(closed15.last().openTime) > nowMs + 60_000L ||
                nowMs - parseTime(closed1.last().openTime) > 3 * 60_000L ||
                nowMs - parseTime(closed15.last().openTime) > 30 * 60_000L) return@withContext "$pair CANDLES STALE"
            if (closed15.size < 16) return@withContext "$pair WAITING RANGE"
            val atr = StrategyEngine.atr(closed15) ?: return@withContext "$pair WAITING ATR"
            val base = closed15[closed15.lastIndex - 1]
            val sweep = closed15.last()
            val newRange = StrategyEngine.buildRange(listOf(base), atr) ?: return@withContext "$pair RANGE FILTERED"

            var activeWatch = watches[pair]
            if (activeWatch != null) {
                val broken = sweep.close > activeWatch.range.top || sweep.close < activeWatch.range.bottom
                val reachedMid = if (activeWatch.direction == Direction.SELL) price <= activeWatch.range.middle else price >= activeWatch.range.middle
                if (broken || reachedMid || System.currentTimeMillis() > activeWatch.expiresAtMs) {
                    watchKeys[pair]?.let { getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("cancelled_$pair", it).apply() }
                    watches.remove(pair)
                    watchCloseTimes.remove(pair)
                    watchKeys.remove(pair)
                    persistWatchState(pair)
                    activeWatch = null
                }
            }

            var m15Status = PairStatus.IN_RANGE
            if (activeWatch == null) {
                val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                val now = System.currentTimeMillis()
                val lastSignal = prefs.getLong("last_signal_$pair", 0L)
                if (now - lastSignal < 15 * 60_000L) return@withContext "$pair 15-MIN COOLDOWN"
                val day = LocalDate.now(ZoneId.of("Africa/Nairobi")).toString()
                if (prefs.getInt("count_$day", 0) >= 10) return@withContext "$pair DAILY LIMIT"
                val key = "$pair:${base.openTime}"
                rangeKeys[pair] = key
                val sweepResult = StrategyEngine.detectM15Sweep(sweep, newRange, System.currentTimeMillis())
                m15Status = sweepResult.status
                if (sweepResult.watch != null) {
                    val sweepKey = "$key:${sweep.openTime}"
                    val pairPrefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                    val previouslyUsed = pairPrefs.getString("used_$pair", null) == sweepKey
                    val previouslyCancelled = pairPrefs.getString("cancelled_$pair", null) == sweepKey
                    if (!previouslyUsed && !previouslyCancelled && usedRanges.none { it == sweepKey }) {
                        watches[pair] = sweepResult.watch
                        watchCloseTimes[pair] = parseTime(sweep.openTime) + 15 * 60_000L
                        watchKeys[pair] = sweepKey
                        persistWatchState(pair)
                        activeWatch = sweepResult.watch
                    }
                }
            }

            if (activeWatch != null) {
                val startAt = watchCloseTimes[pair] ?: (parseTime(sweep.openTime) + 15 * 60_000L)
                val entryCandle = m1.lastOrNull { !it.isOpen && parseTime(it.openTime) >= startAt }
                if (entryCandle != null) {
                    val r = activeWatch.range
                    val wick = if (activeWatch.direction == Direction.SELL) entryCandle.high - r.top else r.bottom - entryCandle.low
                    val closeInside = if (activeWatch.direction == Direction.SELL) r.top - entryCandle.close else entryCandle.close - r.bottom
                    val body = abs(entryCandle.close - entryCandle.open)
                    val score = StrategyEngine.strengthScore(wick, r.atr, closeInside, body, r.size / r.atr)
                    val refinedWatch = activeWatch.copy(sweepExtreme = if (activeWatch.direction == Direction.SELL)
                        maxOf(activeWatch.sweepExtreme, entryCandle.high) else minOf(activeWatch.sweepExtreme, entryCandle.low))
                    val result = StrategyEngine.detectM1Entry(pair, entryCandle, refinedWatch, System.currentTimeMillis(), score, minScore = minScore)
                    if (result.signal != null) {
                        val signal = result.signal
                        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                        val day = LocalDate.now(ZoneId.of("Africa/Nairobi")).toString()
                        val countKey = "count_$day"
                        val dailySlotReserved = synchronized(signalLimitLock) {
                            val count = prefs.getInt(countKey, 0)
                            if (count >= 10) false else {
                                prefs.edit().putInt(countKey, count + 1).apply()
                                true
                            }
                        }
                        if (!dailySlotReserved) return@withContext "$pair DAILY LIMIT"
                        try {
                            SignalDatabase.get(this@GameScanService).signalDao().insert(
                                SignalEntity(pair = signal.pair, direction = signal.direction.name, entry = signal.entry,
                                    stopLoss = signal.stopLoss, takeProfit1 = signal.takeProfit1, takeProfit2 = signal.takeProfit2,
                                    rangeTop = signal.range.top, rangeBottom = signal.range.bottom, rangeMiddle = signal.range.middle,
                                    sweepWick = signal.sweepWick, score = signal.score, createdAtEpochMs = signal.createdAtEpochMs)
                            )
                        } catch (error: Exception) {
                            synchronized(signalLimitLock) {
                                prefs.edit().putInt(countKey, (prefs.getInt(countKey, 1) - 1).coerceAtLeast(0)).apply()
                            }
                            throw error
                        }
                        val unique = watchKeys[pair] ?: "$pair:${sweep.openTime}"
                        usedRanges.add(unique)
                        watches.remove(pair)
                        watchCloseTimes.remove(pair)
                        watchKeys.remove(pair)
                        persistWatchState(pair)
                        val message = "${signal.pair} ${signal.direction} | Entry ${signal.entry} | SL ${signal.stopLoss} | TP1 ${signal.takeProfit1} | TP2 ${signal.takeProfit2} | Score ${signal.score}"
                        val old = org.json.JSONArray(prefs.getString("history", "[]") ?: "[]")
                        old.put(message)
                        val active = org.json.JSONArray(prefs.getString("active_signals", "[]") ?: "[]")
                        active.put(org.json.JSONObject().put("pair", signal.pair).put("direction", signal.direction.name)
                            .put("entry", signal.entry).put("sl", signal.stopLoss).put("tp1", signal.takeProfit1)
                            .put("tp2", signal.takeProfit2).put("status", "ACTIVE").put("score", signal.score).put("createdAt", signal.createdAtEpochMs))
                        prefs.edit().putString("last_$pair", message).putString("history", old.toString())
                            .putString("active_signals", active.toString()).putString("used_$pair", unique)
                            .putLong("last_signal_$pair", System.currentTimeMillis()).apply()
                        getSystemService(NotificationManager::class.java).notify((pair.hashCode() and 0x7fffffff) % 100000 + 2000, signalNotification(message))
                        return@withContext "$pair SIGNAL ${signal.direction} score ${signal.score}"
                    }
                    if (result.watch == null) {
                        watchKeys[pair]?.let { getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("cancelled_$pair", it).apply() }
                        watches.remove(pair)
                        watchCloseTimes.remove(pair)
                        watchKeys.remove(pair)
                        persistWatchState(pair)
                        activeWatch = null
                    }
                }
            }
            val status = when (activeWatch?.direction) {
                Direction.SELL -> "SWEEP HIGH SELL WATCH"
                Direction.BUY -> "SWEEP LOW BUY WATCH"
                else -> if (m15Status == PairStatus.RANGE_BROKEN) "RANGE BROKEN" else "IN RANGE"
            }
            "$pair $status · ${"%.5f".format(price)}" + (tradeStatus?.let { " · $it" } ?: "")
        } catch (_: Exception) { "$pair DATA OFFLINE" }
    }

    private suspend fun trackActiveSignal(pair: String, price: Double): String? {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val active = org.json.JSONArray(prefs.getString("active_signals", "[]") ?: "[]")
        var changed = false
        var report: String? = null
        for (i in 0 until active.length()) {
            val item = active.optJSONObject(i) ?: continue
            if (item.optString("pair") != pair) continue
            val status = item.optString("status", "ACTIVE")
            if (status != "ACTIVE" && status != "TP1 HIT") continue
            val sell = item.optString("direction") == "SELL"
            val sl = item.optDouble("sl")
            val entry = item.optDouble("entry")
            val tp1 = item.optDouble("tp1")
            val tp2 = item.optDouble("tp2")
            val next = when {
                (sell && price >= sl) || (!sell && price <= sl) -> "SL HIT"
                (sell && price <= tp2) || (!sell && price >= tp2) -> "TP2 HIT"
                status == "ACTIVE" && ((sell && price <= tp1) || (!sell && price >= tp1)) -> "TP1 HIT"
                else -> null
            } ?: continue
            item.put("status", next)
            if (next == "TP1 HIT") item.put("sl", entry)
            SignalDatabase.get(this@GameScanService).signalDao().updateStatus(pair, item.optLong("createdAt"), next, if (next == "TP1 HIT") entry else sl)
            changed = true
            report = "$pair $next"
            val text = if (next == "TP1 HIT") "$pair TP1 HIT — MOVE SL TO ENTRY" else "$pair $next"
            getSystemService(NotificationManager::class.java).notify((pair.hashCode() and 0x7fffffff) % 100000 + 3000, signalNotification(text))
            val history = org.json.JSONArray(prefs.getString("history", "[]") ?: "[]")
            history.put(text)
            prefs.edit().putString("history", history.toString()).apply()
        }
        if (changed) prefs.edit().putString("active_signals", active.toString()).apply()
        return report
    }

    private fun isLondonOrNewYorkSession(): Boolean {
        val now = java.time.Instant.now()
        val london = now.atZone(ZoneId.of("Europe/London")).toLocalTime()
        val newYork = now.atZone(ZoneId.of("America/New_York")).toLocalTime()
        val start = LocalTime.of(8, 0)
        val end = LocalTime.of(17, 0)
        return (!london.isBefore(start) && london.isBefore(end)) ||
            (!newYork.isBefore(start) && newYork.isBefore(end))
    }

    private fun candles(pair: String, interval: String, limit: Int): List<Candle> {
        val root = getJson("https://biquote.io/api/$pair/ohlc?interval=$interval&limit=$limit")
        val bars = root.optJSONArray("bars") ?: return emptyList()
        val list = mutableListOf<Candle>()
        for (i in 0 until bars.length()) {
            val b = bars.optJSONObject(i) ?: continue
            val c = Candle(b.optString("openTime"), b.optDouble("open", Double.NaN), b.optDouble("high", Double.NaN),
                b.optDouble("low", Double.NaN), b.optDouble("close", Double.NaN), b.optBoolean("isOpen", false))
            if (c.open.isFinite() && c.high.isFinite() && c.low.isFinite() && c.close.isFinite() && c.high >= c.low) list.add(c)
        }
        return list.sortedBy { parseTime(it.openTime) }
    }

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            return JSONObject(response.body?.string() ?: throw IllegalStateException("Empty response"))
        }
    }
    private fun parseTime(value: String): Long = try { Instant.parse(value).toEpochMilli() } catch (_: Exception) { 0L }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "GAME100 scanner", NotificationManager.IMPORTANCE_LOW))
            manager.createNotificationChannel(NotificationChannel(SIGNAL_CHANNEL_ID, "GAME100 signals", NotificationManager.IMPORTANCE_HIGH))
        }
    }
    private fun notification(message: String): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_menu_compass).setContentTitle("GAME100 RUNNING")
        .setContentText(message.take(180)).setStyle(NotificationCompat.BigTextStyle().bigText(message))
        .setOngoing(true).setOnlyAlertOnce(true).addAction(0, "STOP", PendingIntent.getService(this, 1, Intent(this, GameScanService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()

    private fun signalNotification(message: String): Notification = NotificationCompat.Builder(this, SIGNAL_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_menu_compass).setContentTitle("GAME100 SIGNAL")
        .setContentText(message.take(180)).setStyle(NotificationCompat.BigTextStyle().bigText(message))
        .setPriority(NotificationCompat.PRIORITY_MAX).setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        const val ACTION_STOP = "com.game100.app.STOP"
        const val EXTRA_REFRESH_SECONDS = "refresh_seconds"
        const val EXTRA_MIN_SCORE = "min_score"
        const val EXTRA_ENABLED_PAIRS = "enabled_pairs"
        const val EXTRA_SESSION_FILTER = "session_filter"
        private const val PREFS = "game100_signals"
        private const val CHANNEL_ID = "game100_scan"
        private const val SIGNAL_CHANNEL_ID = "game100_signals_channel"
        private const val NOTIFICATION_ID = 1001
    }
}
