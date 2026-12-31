package com.game100.app.scan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.game100.app.R
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GameScanService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()
    private val pairs = listOf("XAUUSD", "GBPUSD", "EURUSD")
    @Volatile private var lastStatus = "Starting market checks"
    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Connecting to market data"))
        scope.launch {
            while (isActive) {
                val reports = pairs.map { pair -> async { checkPair(pair) } }.awaitAll()
                lastStatus = reports.joinToString(" | ")
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, notification(lastStatus))
                delay(15_000)
            }
        }
    }
    private fun checkPair(pair: String): String {
        return try {
            val url = "https://biquote.io/api/$pair/ohlc?interval=1m&limit=3"
            val request = Request.Builder().url(url).header("Accept", "application/json").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return "$pair DATA OFFLINE"
                val body = response.body?.string() ?: return "$pair DATA OFFLINE"
                val root = JSONObject(body)
                val bars = root.optJSONArray("bars") ?: return "$pair DATA OFFLINE"
                if (bars.length() == 0) return "$pair DATA OFFLINE"
                val newest = bars.getJSONObject(0)
                val close = newest.optDouble("close", Double.NaN)
                if (!close.isFinite() || close <= 0.0) "$pair DATA OFFLINE" else "$pair feed OK"
            }
        } catch (_: Exception) { "$pair DATA OFFLINE" }
    }
    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "GAME100 scanner", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    private fun notification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("GAME100 RUNNING")
            .setContentText(message.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setOngoing(true).setOnlyAlertOnce(true).build()
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        const val ACTION_STOP = "com.game100.app.STOP"
        private const val CHANNEL_ID = "game100_scan"
        private const val NOTIFICATION_ID = 1001
    }
}
