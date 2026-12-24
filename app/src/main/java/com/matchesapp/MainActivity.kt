package com.matchesapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MatchesApp() }
    }
}

private val Navy = Color(0xFF101B2D)
private val Panel = Color(0xFF1B2A40)
private val Green = Color(0xFF20C997)
private val Muted = Color(0xFF9EACC0)

@Composable
fun MatchesApp() {
    var selectedDay by remember { mutableIntStateOf(1) }
    val days = listOf("أمس", "اليوم", "غدًا", "الجمعة", "السبت", "الأحد", "الاثنين")

    CompositionLocalProviderRtl {
        Surface(modifier = Modifier.fillMaxSize(), color = Navy) {
            Column(modifier = Modifier.fillMaxSize().padding(18.dp)) {
                Text("كورة لايف", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("تابع أهم مباريات كرة القدم", color = Muted, fontSize = 14.sp)
                Spacer(Modifier.height(24.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    days.forEachIndexed { index, day ->
                        val selected = selectedDay == index
                        Box(
                            modifier = Modifier.weight(1f).background(
                                if (selected) Green else Panel,
                                RoundedCornerShape(12.dp)
                            ).clickable { selectedDay = index }.padding(vertical = 13.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(day, color = if (selected) Navy else Color.White, fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("مباريات ${days[selectedDay]}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f).background(Panel, RoundedCornerShape(18.dp)).padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("⚽", fontSize = 42.sp)
                        Spacer(Modifier.height(12.dp))
                        Text("لا توجد مباريات معروضة حاليًا", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Text("سيتم عرض جدول المباريات هنا بعد ربط مصدر بيانات مباشر.", color = Muted, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("الإصدار 1.0 • قريبًا: النتائج المباشرة والترتيب", color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun CompositionLocalProviderRtl(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(content = content)
    }
}
