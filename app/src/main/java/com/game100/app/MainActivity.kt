package com.game100.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import org.json.JSONArray
import com.game100.app.history.SignalDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import com.game100.app.history.SignalEntity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.game100.app.scan.GameScanService

private val Black = Color(0xFF000000)
private val Gold = Color(0xFFFFD700)
private val White = Color(0xFFFFFFFF)
private val Green = Color(0xFF00E676)
private val Red = Color(0xFFFF1744)

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { Game100App() }
    }
}

@Composable
private fun Game100App() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("game100_signals", android.content.Context.MODE_PRIVATE) }
    var tab by remember { mutableStateOf("GAME") }
    var running by remember { mutableStateOf(prefs.getBoolean("scanner_running", false)) }
    var refresh by remember { mutableIntStateOf(prefs.getInt("refresh_seconds", 15)) }
    var minScore by remember { mutableIntStateOf(prefs.getInt("min_score", 60)) }
    var sessionFilter by remember { mutableStateOf(prefs.getBoolean("session_filter", false)) }
    var enabled by remember { mutableStateOf(mapOf(
        "XAUUSD" to prefs.getBoolean("enabled_XAUUSD", true),
        "GBPUSD" to prefs.getBoolean("enabled_GBPUSD", true),
        "EURUSD" to prefs.getBoolean("enabled_EURUSD", true)
    )) }
    var reports by remember { mutableStateOf(mapOf("XAUUSD" to "WAITING", "GBPUSD" to "WAITING", "EURUSD" to "WAITING")) }
    var signalRecords by remember { mutableStateOf(emptyList<SignalEntity>()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(running) {
        while (true) {
            val prefs = context.getSharedPreferences("game100_signals", android.content.Context.MODE_PRIVATE)
            reports = reports.mapValues { (pair, _) -> prefs.getString("status_$pair", "WAITING") ?: "WAITING" }
            running = prefs.getBoolean("scanner_running", false)
            val records = withContext(Dispatchers.IO) { SignalDatabase.get(context).signalDao().all() }
            signalRecords = records
            delay(if (running) 2000 else 5000)
        }
    }

    LaunchedEffect(refresh, minScore, enabled, sessionFilter) {
        prefs.edit().putInt("refresh_seconds", refresh).putInt("min_score", minScore)
            .putBoolean("session_filter", sessionFilter)
            .putBoolean("enabled_XAUUSD", enabled["XAUUSD"] == true)
            .putBoolean("enabled_GBPUSD", enabled["GBPUSD"] == true)
            .putBoolean("enabled_EURUSD", enabled["EURUSD"] == true).apply()
        if (running) {
            val update = Intent(context, GameScanService::class.java).apply {
                putExtra(GameScanService.EXTRA_REFRESH_SECONDS, refresh)
                putExtra(GameScanService.EXTRA_MIN_SCORE, minScore)
                putExtra(GameScanService.EXTRA_SESSION_FILTER, sessionFilter)
                putStringArrayListExtra(GameScanService.EXTRA_ENABLED_PAIRS, ArrayList(enabled.filterValues { it }.keys))
            }
            ContextCompat.startForegroundService(context, update)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Black, surface = Color(0xFF121212), primary = Gold, onBackground = White, onSurface = White)) {
        Scaffold(containerColor = Black, bottomBar = {
            NavigationBar(containerColor = Color(0xFF101010)) {
                listOf("GAME", "HISTORY", "SETTINGS").forEach { item ->
                    NavigationBarItem(selected = tab == item, onClick = { tab = item }, icon = {}, label = { Text(item, color = if (tab == item) Gold else White) })
                }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().background(Black).padding(padding).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.game100_icon), contentDescription = "GAME100 logo", modifier = Modifier.size(58.dp))
                    Column { Text("GAME100", color = Gold, fontSize = 30.sp, fontWeight = FontWeight.Black)
                        Text("SWEEP THE RANGE. TAKE THE TURN.", color = White, fontSize = 11.sp) }
                }
                Spacer(Modifier.height(18.dp))
                when (tab) {
                    "GAME" -> {
                        Button(onClick = {
                            running = !running
                            prefs.edit().putBoolean("scanner_running", running).apply()
                            val intent = Intent(context, GameScanService::class.java)
                            if (running) {
                                intent.putExtra(GameScanService.EXTRA_REFRESH_SECONDS, refresh)
                                intent.putExtra(GameScanService.EXTRA_MIN_SCORE, minScore)
                                intent.putExtra(GameScanService.EXTRA_SESSION_FILTER, sessionFilter)
                                intent.putStringArrayListExtra(GameScanService.EXTRA_ENABLED_PAIRS, ArrayList(enabled.filterValues { it }.keys))
                                ContextCompat.startForegroundService(context, intent)
                            } else {
                                intent.action = GameScanService.ACTION_STOP
                                context.startService(intent)
                            }
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (running) Red else Gold), shape = RoundedCornerShape(12.dp)) {
                            Text(if (running) "STOP GAME100" else "START GAME100", color = Black, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(if (running) "SCANNER RUNNING · SIGNALS ONLY" else "SCANNER STOPPED", color = if (running) Green else Gold)
                        val today = signalRecords.filter {
                            java.time.Instant.ofEpochMilli(it.createdAtEpochMs).atZone(java.time.ZoneId.of("Africa/Nairobi")).toLocalDate() ==
                                java.time.LocalDate.now(java.time.ZoneId.of("Africa/Nairobi"))
                        }
                        Text("TODAY · ${today.size} SIGNALS · ${today.count { it.status == "WIN" }} WINS · ${today.count { it.status == "LOSS" }} LOSSES",
                            color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        LazyColumn(Modifier.weight(1f)) {
                            items(listOf("XAUUSD", "GBPUSD", "EURUSD")) { pair ->
                                Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF151515))) {
                                    Column(Modifier.padding(14.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(pair, color = Gold, fontWeight = FontWeight.Bold)
                                            Spacer(Modifier.weight(1f))
                                            Text(if (enabled[pair] == true) "ON" else "OFF", color = if (enabled[pair] == true) Green else Red)
                                        }
                                        Text(reports[pair] ?: "WAITING", color = White, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                    "HISTORY" -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("SIGNAL HISTORY", color = Gold, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                val csv = buildString {
                                    append("Pair,Direction,Entry,StopLoss,TP1,TP2,Score,Status,CreatedAt\n")
                                    signalRecords.forEach { r ->
                                        append(r.pair + "," + r.direction + "," + r.entry + "," + r.stopLoss + "," + r.takeProfit1 + "," + r.takeProfit2 + "," + r.score + "," + r.status + "," + r.createdAtEpochMs + "\n")
                                    }
                                }
                                val share = Intent(Intent.ACTION_SEND).apply { type = "text/csv"; putExtra(Intent.EXTRA_TEXT, csv) }
                                context.startActivity(Intent.createChooser(share, "Share GAME100 history"))
                            }) { Text("EXPORT CSV", color = Gold) }
                        }
                        if (signalRecords.isEmpty()) Text("No saved signals yet.", color = White)
                        LazyColumn(Modifier.weight(1f)) {
                            items(signalRecords, key = { it.id }) { record ->
                                Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF151515))) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(record.pair + " " + record.direction + " · " + record.status, color = Gold, fontWeight = FontWeight.Bold)
                                        Text("Entry " + record.entry + " | SL " + record.stopLoss, color = White, fontSize = 12.sp)
                                        Text("TP1 " + record.takeProfit1 + " | TP2 " + record.takeProfit2 + " | Score " + record.score, color = White, fontSize = 12.sp)
                                        Row {
                                            listOf("WIN", "LOSS", "SKIP").forEach { result ->
                                                TextButton(enabled = record.status == "TP2 HIT" || record.status == "SL HIT", onClick = { scope.launch { withContext(Dispatchers.IO) { SignalDatabase.get(context).signalDao().setResult(record.id, result) } } }) { Text(result, color = Gold) }
                                            }
                                            TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { SignalDatabase.get(context).signalDao().delete(record.id) } } }) { Text("DELETE", color = Red) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        Text("PAIR MONITORING", color = Gold, fontWeight = FontWeight.Bold)
                        Text("Each pair can be switched independently. Changes are saved automatically.", color = White, fontSize = 11.sp)
                        listOf("XAUUSD", "GBPUSD", "EURUSD").forEach { pair ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(pair, color = White, modifier = Modifier.weight(1f))
                                Switch(checked = enabled[pair] == true, onCheckedChange = { enabled = enabled + (pair to it) })
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Refresh interval: ${refresh}s", color = White)
                        Row { listOf(10, 15, 30).forEach { v -> FilterChip(selected = refresh == v, onClick = { refresh = v }, label = { Text("${v}s") }) } }
                        Text("Minimum signal score: $minScore", color = White)
                        Slider(value = minScore.toFloat(), onValueChange = { minScore = it.toInt() }, valueRange = 40f..90f, steps = 9)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("London + New York sessions only", color = White, modifier = Modifier.weight(1f))
                            Switch(checked = sessionFilter, onCheckedChange = { sessionFilter = it })
                        }
                        Text("When enabled, new signals are limited to 08:00–17:00 local time in London or New York. Active TP/SL tracking continues outside sessions.", color = White, fontSize = 11.sp)
                        Text("Signal limit: 10 per Nairobi day · 15-minute cooldown per pair", color = White, fontSize = 12.sp)
                        Text("Settings are saved on this device and applied automatically while scanning.", color = White, fontSize = 11.sp)
                        Text("Trading is manual on MT5. GAME100 never places orders.", color = Gold, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("SIGNALS ONLY · MANUAL MT5 · NO PROFIT GUARANTEE", color = Gold, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}
