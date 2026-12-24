package com.matchesapp

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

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

private data class MatchItem(
    val id: Int,
    val league: String,
    val home: String,
    val away: String,
    val homeGoals: String,
    val awayGoals: String,
    val time: String,
    val status: String
)

private object SupabaseApi {
    private const val BASE_URL = "https://mnjcpxwwwhknnnbfvekv.supabase.co"
    // Publishable keys are designed to be included in public client applications.
    // Never put API_FOOTBALL_KEY or a Supabase secret/service_role key in this app.
    private const val PUBLISHABLE_KEY = "sb_publishable_5y7vVWJtJq_rsto5AyKRAg_m7abGI0V"

    fun getFixtures(context: Context, date: String): List<MatchItem> {
        val prefs = context.getSharedPreferences("koralive_session", Context.MODE_PRIVATE)
        var accessToken = prefs.getString("access_token", null)
        var refreshToken = prefs.getString("refresh_token", null)

        if (accessToken.isNullOrBlank()) {
            val session = requestJson(
                path = "/auth/v1/signup",
                method = "POST",
                body = "{}"
            )
            accessToken = session.optString("access_token").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("لم يرجع تسجيل الدخول رمز جلسة. راجع إعدادات Anonymous Sign-ins.")
            refreshToken = session.optString("refresh_token").takeIf { it.isNotBlank() }
            saveSession(prefs, accessToken, refreshToken)
        }

        var result = request(
            path = "/functions/v1/football-fixtures?date=$date",
            method = "GET",
            bearer = accessToken
        )

        if (result.first == 401 && !refreshToken.isNullOrBlank()) {
            val refreshed = requestJson(
                path = "/auth/v1/token?grant_type=refresh_token",
                method = "POST",
                body = JSONObject().put("refresh_token", refreshToken).toString()
            )
            accessToken = refreshed.optString("access_token").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("انتهت جلسة التطبيق ولم نستطع تجديدها.")
            refreshToken = refreshed.optString("refresh_token").takeIf { it.isNotBlank() } ?: refreshToken
            saveSession(prefs, accessToken, refreshToken)
            result = request(
                path = "/functions/v1/football-fixtures?date=$date",
                method = "GET",
                bearer = accessToken
            )
        }

        if (result.first !in 200..299) {
            throw IllegalStateException("تعذر تحميل المباريات (HTTP ${result.first}): ${readApiError(result.second)}")
        }

        val payload = JSONObject(result.second)
        val apiErrors = payload.optJSONObject("errors")
        if (apiErrors != null && apiErrors.length() > 0) {
            throw IllegalStateException("مصدر المباريات أرجع خطأ: $apiErrors")
        }

        val response = payload.optJSONArray("response") ?: JSONArray()
        return buildList {
            for (index in 0 until response.length()) {
                val item = response.optJSONObject(index) ?: continue
                val fixture = item.optJSONObject("fixture") ?: JSONObject()
                val teams = item.optJSONObject("teams") ?: JSONObject()
                val goals = item.optJSONObject("goals") ?: JSONObject()
                val league = item.optJSONObject("league") ?: JSONObject()
                val home = teams.optJSONObject("home") ?: JSONObject()
                val away = teams.optJSONObject("away") ?: JSONObject()
                val status = fixture.optJSONObject("status") ?: JSONObject()

                add(
                    MatchItem(
                        id = fixture.optInt("id", index),
                        league = league.optString("name", "بطولة غير محددة"),
                        home = home.optString("name", "الفريق الأول"),
                        away = away.optString("name", "الفريق الثاني"),
                        homeGoals = goals.opt("home")?.toString()?.takeUnless { it == "null" } ?: "—",
                        awayGoals = goals.opt("away")?.toString()?.takeUnless { it == "null" } ?: "—",
                        time = formatKickoff(fixture.optString("date", "")),
                        status = status.optString("short", "NS")
                    )
                )
            }
        }
    }

    private fun saveSession(
        prefs: android.content.SharedPreferences,
        accessToken: String,
        refreshToken: String?
    ) {
        prefs.edit()
            .putString("access_token", accessToken)
            .putString("refresh_token", refreshToken)
            .apply()
    }

    private fun requestJson(path: String, method: String, body: String): JSONObject {
        val result = request(path, method, body, null)
        if (result.first !in 200..299) {
            throw IllegalStateException("فشل تسجيل الدخول المجهول (HTTP ${result.first}): ${readApiError(result.second)}")
        }
        return JSONObject(result.second)
    }

    private fun request(
        path: String,
        method: String,
        body: String? = null,
        bearer: String? = null
    ): Pair<Int, String> {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("apikey", PUBLISHABLE_KEY)
            setRequestProperty("Accept", "application/json")
            if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }

        return try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            code to text
        } finally {
            connection.disconnect()
        }
    }

    private fun readApiError(body: String): String {
        return try {
            val json = JSONObject(body)
            json.optString("message").ifBlank {
                json.optString("error_description").ifBlank { body.take(220) }
            }
        } catch (_: Exception) {
            body.take(220).ifBlank { "خطأ غير معروف" }
        }
    }

    private fun formatKickoff(value: String): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
            val date = parser.parse(value) ?: return value
            SimpleDateFormat("HH:mm", Locale("ar")).format(date)
        } catch (_: Exception) {
            value.substringAfter("T", value).take(5)
        }
    }
}

@Composable
fun MatchesApp() {
    var selectedDay by remember { mutableIntStateOf(1) }
    var fixtures by remember { mutableStateOf<List<MatchItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryKey by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val selectedDate = remember(selectedDay) { dateForOffset(selectedDay - 1) }

    LaunchedEffect(selectedDate, retryKey) {
        loading = true
        error = null
        try {
            fixtures = withContext(Dispatchers.IO) {
                SupabaseApi.getFixtures(context, selectedDate)
            }
        } catch (exception: Exception) {
            error = exception.message ?: "حدث خطأ أثناء تحميل المباريات."
            fixtures = emptyList()
        } finally {
            loading = false
        }
    }

    CompositionLocalProviderRtl {
        Surface(modifier = Modifier.fillMaxSize(), color = Navy) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Text("كورة لايف", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("مباريات كرة القدم لحظة بلحظة", color = Muted, fontSize = 14.sp)
                Spacer(Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    (0..6).forEach { index ->
                        val selected = selectedDay == index
                        Surface(
                            onClick = { selectedDay = index },
                            modifier = Modifier.width(72.dp),
                            color = if (selected) Green else Panel,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 13.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    dayLabel(index - 1),
                                    color = if (selected) Navy else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
                Text(
                    "مباريات ${dayLabel(selectedDay - 1)}",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(12.dp))

                when {
                    loading -> Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Green)
                            Spacer(Modifier.height(12.dp))
                            Text("جارٍ تحميل المباريات...", color = Muted)
                        }
                    }

                    error != null -> Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("تعذر تحميل المباريات", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(error ?: "", color = Muted, fontSize = 12.sp)
                            Spacer(Modifier.height(14.dp))
                            Button(onClick = { retryKey++ }) {
                                Text("إعادة المحاولة")
                            }
                        }
                    }

                    fixtures.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().weight(1f).background(Panel, RoundedCornerShape(18.dp)).padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("⚽", fontSize = 42.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("لا توجد مباريات في هذا اليوم", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            Text("جرّب اختيار يوم آخر من شريط التواريخ.", color = Muted, fontSize = 13.sp)
                        }
                    }

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(fixtures, key = { it.id }) { match ->
                            MatchCard(match)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    if (error == null && !loading) "عدد المباريات: ${fixtures.size}" else "كورة لايف • الإصدار الأول",
                    color = Muted,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun MatchCard(match: MatchItem) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Panel,
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(match.league, color = Muted, fontSize = 11.sp, maxLines = 1)
                Text(statusLabel(match.status), color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(match.home, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(match.homeGoals, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("  -  ", color = Muted, fontSize = 16.sp)
                Text(match.awayGoals, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(match.away, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Text("موعد المباراة: ${match.time}", color = Muted, fontSize = 11.sp)
        }
    }
}

private fun dateForOffset(offset: Int): String {
    val calendar = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(calendar.time)
}

private fun dayLabel(offset: Int): String {
    return when (offset) {
        -1 -> "أمس"
        0 -> "اليوم"
        1 -> "غدًا"
        else -> {
            val calendar = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
            SimpleDateFormat("EEEE", Locale("ar")).format(calendar.time)
        }
    }
}

private fun statusLabel(status: String): String {
    return when (status) {
        "NS" -> "لم تبدأ"
        "1H" -> "الشوط الأول"
        "HT" -> "استراحة"
        "2H" -> "الشوط الثاني"
        "ET" -> "وقت إضافي"
        "P" -> "ركلات ترجيح"
        "FT", "AET", "PEN" -> "انتهت"
        "LIVE" -> "مباشر"
        "PST" -> "مؤجلة"
        "CANC" -> "أُلغيت"
        "ABD" -> "متوقفة"
        else -> status
    }
}

@Composable
private fun CompositionLocalProviderRtl(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(content = content)
    }
}
