package com.game100.app

import android.os.Bundle
import android.content.Intent
import androidx.core.content.ContextCompat
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp\nimport androidx.compose.ui.platform.LocalContext

private val Black = Color(0xFF000000)
private val Gold = Color(0xFFFFD700)
private val White = Color(0xFFFFFFFF)
private val Green = Color(0xFF00E676)
private val Red = Color(0xFFFF1744)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Game100App() }
    }
}

@Composable
private fun Game100App() {
    val context = LocalContext.current
    var tab by remember { mutableStateOf("GAME") }
    var running by remember { mutableStateOf(false) }
    MaterialTheme(colorScheme = darkColorScheme(background = Black, surface = Color(0xFF101010), primary = Gold, onBackground = White, onSurface = White)) {
        Scaffold(containerColor = Black, bottomBar = {
            NavigationBar(containerColor = Color(0xFF101010)) {
                listOf("GAME", "HISTORY", "SETTINGS").forEach { item ->
                    NavigationBarItem(selected = tab == item, onClick = { tab = item }, icon = {},
                        label = { Text(item, color = if (tab == item) Gold else White) })
                }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().background(Black).padding(padding).padding(18.dp)) {
                Text("GAME100", color = Gold, fontSize = 30.sp, fontWeight = FontWeight.Black)
                Text("SWEEP THE RANGE. TAKE THE TURN.", color = White, fontSize = 11.sp)
                Spacer(Modifier.height(20.dp))
                when (tab) {
                    "GAME" -> {
                        Button(onClick = {\n                                running = !running\n                                val intent = Intent(LocalContext.current, com.game100.app.scan.GameScanService::class.java)\n                                if (running) ContextCompat.startForegroundService(LocalContext.current, intent)\n                                else LocalContext.current.stopService(intent)\n                            }, modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = if (running) Red else Gold),
                            shape = RoundedCornerShape(12.dp)) {
                            Text(if (running) "STOP GAME100" else "START GAME100", color = Black, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(if (running) "SCANNER SERVICE STARTED · DATA CHECK ONLY" else "SCANNER STOPPED", color = if (running) Green else Gold)
                        Spacer(Modifier.height(14.dp))
                        listOf("XAUUSD", "GBPUSD", "EURUSD").forEach { pair ->
                            Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF151515))) {
                                Column(Modifier.padding(15.dp)) {
                                    Text(pair, color = Gold, fontWeight = FontWeight.Bold)
                                    Text("DATA OFFLINE · Strategy integration pending", color = White, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    "HISTORY" -> Text("No saved signals yet.", color = White)
                    else -> Text("Pair switches · Refresh 15s · Minimum score 60 · Session filters", color = White)
                }
                Spacer(Modifier.weight(1f))
                Text("SIGNALS ONLY · MANUAL MT5 · NO PROFIT GUARANTEE", color = Gold, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}
