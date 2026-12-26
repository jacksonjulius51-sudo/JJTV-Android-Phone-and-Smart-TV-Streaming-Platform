package com.jjtv.stream

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Navy = Color(0xFF071426)
private val Panel = Color(0xFF10243D)
private val Gold = Color(0xFFFFC857)
private val Muted = Color(0xFF9FB0C5)

data class Channel(val name: String, val category: String, val description: String)

private val sampleChannels = listOf(
    Channel("World News Demo", "News", "Catalogue placeholder • stream not configured"),
    Channel("Sports Demo", "Sports", "Catalogue placeholder • stream not configured"),
    Channel("Entertainment Demo", "Entertainment", "Catalogue placeholder • stream not configured"),
    Channel("Movies Demo", "Movies", "Catalogue placeholder • stream not configured")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { JJTVApp() }
    }
}

@Composable
fun JJTVApp() {
    var selected by remember { mutableStateOf("Home") }
    var category by remember { mutableStateOf("All") }
    val categories = listOf("All", "News", "Sports", "Entertainment", "Movies")
    val visible = sampleChannels.filter { category == "All" || it.category == category }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Gold, background = Navy, surface = Panel,
        onPrimary = Navy, onBackground = Color.White, onSurface = Color.White
    )) {
        Column(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xFF102A49), Navy, Color(0xFF050D18)))
            ).statusBarsPadding()
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("JJTV", color = Gold, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Text("YOUR WORLD. ONE SCREEN.", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                }
                Surface(color = Gold.copy(alpha = .13f), shape = RoundedCornerShape(50)) {
                    Text("BETA", color = Gold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Home", "Live TV", "Favourites").forEach { tab ->
                    Surface(
                        color = if (selected == tab) Gold else Panel,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.clickable { selected = tab }
                    ) {
                        Text(tab, color = if (selected == tab) Navy else Color.White,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }

            Column(Modifier.padding(horizontal = 20.dp, vertical = 22.dp)) {
                Text("STREAM WITHOUT LIMITS", color = Gold, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                Text("Entertainment,\nbeautifully connected.", color = Color.White, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                Text("Built for Android phones and the big screen.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }

            Text("EXPLORE CHANNELS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                modifier = Modifier.padding(start = 20.dp, bottom = 10.dp))
            androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categories) { item ->
                    FilterChip(selected = category == item, onClick = { category = item }, label = { Text(item) })
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(visible) { channel ->
                    Surface(color = Panel.copy(alpha = .92f), shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(46.dp).background(Gold.copy(alpha = .14f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                Text("▶", color = Gold, fontSize = 18.sp)
                            }
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(channel.name, color = Color.White, fontWeight = FontWeight.Bold)
                                Text(channel.description, color = Muted, fontSize = 11.sp)
                            }
                            Text(channel.category.uppercase(), color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Text("JJTV • Initial build • Live streams will appear after authorised sources are configured",
                color = Muted, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(12.dp))
        }
    }
}
