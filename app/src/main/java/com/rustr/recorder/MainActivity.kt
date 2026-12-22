package com.rustr.recorder

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF0B0D12)
private val Panel = Color(0xFF151922)
private val Accent = Color(0xFFFF6B35)
private val Muted = Color(0xFF9299A8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val engine = runCatching { NativeBridge.engineVersion() }
            .getOrElse { "Rust core not loaded" }
        setContent { RustRApp(engine) }
    }
}

@Composable
private fun RustRApp(engine: String) {
    var fps by remember { mutableIntStateOf(60) }
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Panel)) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            Column(
                Modifier.fillMaxSize().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).background(Accent, RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                        Text("R.", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("RustR", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                        Text("ANDROID SCREEN RECORDER", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                    }
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Muted)
                }

                Column(
                    Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(26.dp)).padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("READY TO CAPTURE", color = Muted, fontSize = 10.sp, letterSpacing = 1.7.sp)
                    Spacer(Modifier.height(18.dp))
                    Text("00:00:00", color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.Light)
                    Spacer(Modifier.height(18.dp))
                    Box(Modifier.size(82.dp).background(Accent.copy(alpha = .13f), CircleShape), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(56.dp).background(Accent, CircleShape))
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Screen capture engine is the next milestone", color = Muted, fontSize = 12.sp)
                }

                Text("RECORDING SETTINGS", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
                Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Frame rate", color = Color.White, fontWeight = FontWeight.Medium)
                        Text("$fps FPS", color = Accent, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(30, 60).forEach { value ->
                            FilterChip(selected = fps == value, onClick = { fps = value }, label = { Text("$value FPS") })
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(engine, color = Muted, fontSize = 10.sp)
                Text("RustR 0.1.0 · ARM64", color = Muted, fontSize = 10.sp)
            }
        }
    }
}
