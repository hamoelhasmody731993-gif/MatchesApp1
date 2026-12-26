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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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

private val Navy = Color(0xFF0B1422)
private val Panel = Color(0xFF17263A)
private val PanelLight = Color(0xFF20334B)
private val Gold = Color(0xFFD6AD55)
private val GoldSoft = Color(0xFFF0D58D)
private val Muted = Color(0xFF9EACC0)
private val White = Color(0xFFF7F8FA)
private val LiveRed = Color(0xFFE53935)

private data class MatchItem(
    val id: Int,
    val league: String,
    val home: String,
    val away: String,
    val homeGoals: String,
    val awayGoals: String,
    val time: String,
    val kickoffOrder: Long,
    val status: String
)

private object SupabaseApi {
    private const val BASE_URL = "https://mnjcpxwwwhknnnbfvekv.supabase.co"
    // Publishable keys are designed to be included in public client applications.
    // Never put API_FOOTBALL_KEY or a Supabase secret/service_role key in this app.
    private const val PUBLISHABLE_KEY = "sb_publishable_5y7vVWJtJq_rsto5AyKRAg_m7abGI0V"

    fun getFixtures(context: Context, date: String, liveOnly: Boolean = false): List<MatchItem> {
        val prefs = context.getSharedPreferences("koralive_session", Context.MODE_PRIVATE)
        var accessToken = prefs.getString("access_token", null)
        var refreshToken = prefs.getString("refresh_token", null)

        if (accessToken.isNullOrBlank()) {
            val session = requestJson(path = "/auth/v1/signup", method = "POST", body = "{}")
            accessToken = session.optString("access_token").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("لم يرجع تسجيل الدخول رمز جلسة. راجع إعدادات Anonymous Sign-ins.")
            refreshToken = session.optString("refresh_token").takeIf { it.isNotBlank() }
            saveSession(prefs, accessToken, refreshToken)
        }

        var result = request(
            path = if (liveOnly) "/functions/v1/football-fixtures?live=all" else "/functions/v1/football-fixtures?date=$date",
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
                val kickoff = fixture.optString("date", "")

                val rawLeagueName = league.optString("name", "").trim()
                val leagueCountry = league.optString("country", "").trim()
                val leagueId = league.optInt("id", -1)
                if (leagueCountry.equals("England", ignoreCase = true) &&
                    rawLeagueName.equals("Premier League", ignoreCase = true) && leagueId != 39
                ) continue
                val leagueName = arabicLeagueName(rawLeagueName, leagueCountry)
                if (!isFeaturedLeague(leagueName)) continue

                add(
                    MatchItem(
                        id = fixture.optInt("id", index),
                        league = leagueName,
                        home = arabicTeamName(home.optString("name", "الفريق الأول")),
                        away = arabicTeamName(away.optString("name", "الفريق الثاني")),
                        homeGoals = goals.opt("home")?.toString()?.takeUnless { it == "null" } ?: "—",
                        awayGoals = goals.opt("away")?.toString()?.takeUnless { it == "null" } ?: "—",
                        time = formatKickoff(kickoff),
                        kickoffOrder = parseKickoffOrder(kickoff),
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

    private fun parseKickoffOrder(value: String): Long {
        return try {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(value)?.time ?: Long.MAX_VALUE
        } catch (_: Exception) {
            Long.MAX_VALUE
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
    var searchOpen by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var selectedMatch by remember { mutableStateOf<MatchItem?>(null) }
    var showLiveOnly by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val selectedDate = remember(selectedDay) { dateForOffset(selectedDay - 1) }

    LaunchedEffect(selectedDate, retryKey, showLiveOnly) {
        loading = true
        error = null
        try {
            fixtures = withContext(Dispatchers.IO) {
                SupabaseApi.getFixtures(context, selectedDate, showLiveOnly)
            }
        } catch (exception: Exception) {
            error = exception.message ?: "حدث خطأ أثناء تحميل المباريات."
            fixtures = emptyList()
        } finally {
            loading = false
        }
    }

    val filteredFixtures = fixtures.filter { match ->
        (!showLiveOnly || isLiveStatus(match.status)) && (
            searchText.isBlank() ||
                match.home.contains(searchText.trim(), ignoreCase = true) ||
                match.away.contains(searchText.trim(), ignoreCase = true) ||
                match.league.contains(searchText.trim(), ignoreCase = true)
        )
    }
    val leagueGroups = filteredFixtures
        .groupBy { it.league }
        .entries
        .sortedBy { group -> group.value.minOfOrNull { it.kickoffOrder } ?: Long.MAX_VALUE }

    CompositionLocalProviderRtl {
        Surface(modifier = Modifier.fillMaxSize(), color = Navy) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("كورة لايف", color = GoldSoft, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                        Text("كل المباريات.. وكل تفاصيلها", color = Muted, fontSize = 12.sp)
                    }
                    Surface(color = PanelLight, shape = RoundedCornerShape(12.dp)) {
                        Text(
                            "⚽ متابعة المباريات",
                            color = GoldSoft,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) searchText = ""
                        },
                        color = if (searchOpen) Gold else Panel,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            if (searchOpen) "إغلاق البحث" else "⌕ بحث",
                            color = if (searchOpen) Navy else GoldSoft,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp)
                        )
                    }
                    Text(
                        "ترتيب حسب موعد البداية",
                        color = Muted,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (searchOpen) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("ابحث عن فريق أو دوري", color = Muted, fontSize = 13.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = White,
                            unfocusedTextColor = White,
                            focusedBorderColor = Gold,
                            unfocusedBorderColor = PanelLight,
                            cursorColor = Gold
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(onClick = { showLiveOnly = !showLiveOnly }, color = if (showLiveOnly) LiveRed else Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text("●", color = if (showLiveOnly) White else LiveRed, fontSize = 12.sp)
                            Spacer(Modifier.width(7.dp))
                            Text("مباشر", color = if (showLiveOnly) White else LiveRed, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Spacer(Modifier.width(6.dp))
                            Text("(${fixtures.count { isLiveStatus(it.status) }})", color = if (showLiveOnly) White else Muted, fontSize = 11.sp)
                        }
                    }
                    Surface(onClick = { showLiveOnly = false }, color = if (!showLiveOnly) Gold else Panel, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
                        Box(modifier = Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                            Text("كل المباريات", color = if (!showLiveOnly) Navy else GoldSoft, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    (0..6).forEach { index ->
                        val selected = selectedDay == index
                        Surface(
                            onClick = { selectedDay = index },
                            modifier = Modifier.width(68.dp),
                            color = if (selected) Gold else Panel,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    dayLabel(index - 1),
                                    color = if (selected) Navy else White,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "مباريات ${dayLabel(selectedDay - 1)}",
                        color = White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text("${filteredFixtures.size} مباراة", color = GoldSoft, fontSize = 11.sp)
                }
                Spacer(Modifier.height(8.dp))

                when {
                    selectedMatch != null -> MatchDetailsScreen(match = selectedMatch!!, onBack = { selectedMatch = null })

                    loading -> Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Gold)
                            Spacer(Modifier.height(12.dp))
                            Text("جارٍ تحميل المباريات...", color = Muted)
                        }
                    }

                    error != null -> Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("تعذر تحميل المباريات", color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(error ?: "", color = Muted, fontSize = 12.sp)
                            Spacer(Modifier.height(14.dp))
                            Button(onClick = { retryKey++ }) { Text("إعادة المحاولة") }
                        }
                    }

                    filteredFixtures.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().weight(1f).background(Panel, RoundedCornerShape(16.dp)).padding(18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("⚽", fontSize = 38.sp)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                if (searchText.isNotBlank()) "لا توجد نتائج للبحث" else "لا توجد مباريات في هذا اليوم",
                                color = White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(6.dp))
                            Text("جرّب اختيار يوم آخر أو تغيير كلمة البحث.", color = Muted, fontSize = 12.sp)
                        }
                    }

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        leagueGroups.forEach { group ->
                            item(key = "league-${group.key}") {
                                LeagueHeader(name = group.key, count = group.value.size)
                            }
                            items(
                                items = group.value.sortedBy { it.kickoffOrder },
                                key = { "match-${it.id}" }
                            ) { match ->
                                MatchCard(match, onClick = { selectedMatch = match })
                            }
                        }
                    }
                }

                Spacer(Modifier.height(7.dp))
                Text(
                    "كورة لايف  •  النسخة قيد التطوير",
                    color = Muted,
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
        }
    }
}


@Composable
private fun MatchDetailsScreen(match: MatchItem, onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Button(onClick = onBack) { Text("العودة للمباريات") }
        Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(match.league, color = GoldSoft, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(statusLabel(match.status), color = statusColor(match.status), fontSize = 12.sp)
                Text(match.time, color = Gold, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(match.home, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("${match.homeGoals} - ${match.awayGoals}", color = GoldSoft, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Text(match.away, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                }
            }
        }
        Surface(color = PanelLight, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("تفاصيل المباراة", color = GoldSoft, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("رقم المباراة: ${match.id}", color = White, fontSize = 13.sp)
                Text("الحالة: ${statusLabel(match.status)}", color = White, fontSize = 13.sp)
                Text("المسابقة: ${match.league}", color = White, fontSize = 13.sp)
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("الإحصائيات والتحليل", color = GoldSoft, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("نعمل حاليًا على ربط إحصائيات اللقاء والتشكيلات والاحتمالات بمصدر البيانات. لن نعرض أرقامًا تقديرية على أنها بيانات حقيقية.", color = Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun LeagueHeader(name: String, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)
            .background(PanelLight, RoundedCornerShape(9.dp))
            .padding(horizontal = 11.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, color = GoldSoft, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text("$count مباراة", color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun MatchCard(match: MatchItem, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = Panel,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (isLiveStatus(match.status)) "● مباشر • ${statusLabel(match.status)}" else statusLabel(match.status), color = statusColor(match.status), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text("موعد اللقاء", color = Muted, fontSize = 9.sp)
            }
            Spacer(Modifier.height(5.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(match.home, color = White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    Text(match.homeGoals, color = GoldSoft, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                }
                Column(
                    modifier = Modifier.width(66.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(match.time, color = Gold, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                    Text("ضد", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(match.away, color = White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    Text(match.awayGoals, color = GoldSoft, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

private val arabicLeagueNames = mapOf(
    "Premier League" to "الدوري الإنجليزي الممتاز",
    "La Liga" to "الدوري الإسباني",
    "Primera División" to "الدوري الإسباني",
    "Serie A" to "الدوري الإيطالي",
    "Bundesliga" to "الدوري الألماني",
    "Ligue 1" to "الدوري الفرنسي",
    "Egyptian Premier League" to "الدوري المصري الممتاز",
    "Premier League - Egypt" to "الدوري المصري الممتاز",
    "UEFA Champions League" to "دوري أبطال أوروبا",
    "UEFA Europa League" to "الدوري الأوروبي",
    "UEFA Conference League" to "دوري المؤتمر الأوروبي",
    "FIFA World Cup" to "كأس العالم",
    "World Cup" to "كأس العالم",
    "Africa Cup of Nations" to "كأس الأمم الأفريقية",
    "CAF Champions League" to "دوري أبطال أفريقيا",
    "CAF Confederation Cup" to "كأس الكونفدرالية الأفريقية",
    "Friendlies" to "مباريات ودية",

    "Championship" to "دوري البطولة الإنجليزية",
    "League One" to "دوري الدرجة الأولى الإنجليزي",
    "League Two" to "دوري الدرجة الثانية الإنجليزي",
    "Eredivisie" to "الدوري الهولندي",
    "Primeira Liga" to "الدوري البرتغالي",
    "Liga Portugal" to "الدوري البرتغالي",
    "Super Lig" to "الدوري التركي",
    "Süper Lig" to "الدوري التركي",
    "Pro League" to "الدوري السعودي",
    "Saudi Pro League" to "الدوري السعودي",
    "MLS" to "الدوري الأمريكي",
    "Major League Soccer" to "الدوري الأمريكي",
    "Copa del Rey" to "كأس ملك إسبانيا",
    "FA Cup" to "كأس الاتحاد الإنجليزي",
    "EFL Cup" to "كأس الرابطة الإنجليزية",
    "Coppa Italia" to "كأس إيطاليا",
    "DFB Pokal" to "كأس ألمانيا",
    "Coupe de France" to "كأس فرنسا",
    "AFC Champions League" to "دوري أبطال آسيا",
    "AFC Champions League Elite" to "دوري أبطال آسيا للنخبة",
    "Premier League - Russia" to "الدوري الروسي",
    "Russian Premier League" to "الدوري الروسي",
    "Brasileirao" to "الدوري البرازيلي",
    "Serie A - Brazil" to "الدوري البرازيلي",
    "Primera A" to "الدوري الكولومبي",
    "Liga MX" to "الدوري المكسيكي",
    "J1 League" to "الدوري الياباني",
    "K League 1" to "الدوري الكوري الجنوبي",
)

private val arabicTeamNames = mapOf(
    "Manchester City" to "مانشستر سيتي",
    "Manchester United" to "مانشستر يونايتد",
    "Liverpool" to "ليفربول",
    "Arsenal" to "أرسنال",
    "Chelsea" to "تشيلسي",
    "Tottenham" to "توتنهام",
    "Tottenham Hotspur" to "توتنهام",
    "Newcastle" to "نيوكاسل",
    "Newcastle United" to "نيوكاسل",
    "Aston Villa" to "أستون فيلا",
    "Real Madrid" to "ريال مدريد",
    "Barcelona" to "برشلونة",
    "Atletico Madrid" to "أتلتيكو مدريد",
    "Atletico" to "أتلتيكو مدريد",
    "Girona" to "جيرونا",
    "Sevilla" to "إشبيلية",
    "Valencia" to "فالنسيا",
    "Bayern Munich" to "بايرن ميونخ",
    "Borussia Dortmund" to "بوروسيا دورتموند",
    "Bayer Leverkusen" to "باير ليفركوزن",
    "RB Leipzig" to "لايبزيج",
    "Inter" to "إنتر ميلان",
    "Inter Milan" to "إنتر ميلان",
    "AC Milan" to "ميلان",
    "Juventus" to "يوفنتوس",
    "Napoli" to "نابولي",
    "Roma" to "روما",
    "Lazio" to "لاتسيو",
    "Paris Saint Germain" to "باريس سان جيرمان",
    "Paris Saint-Germain" to "باريس سان جيرمان",
    "Marseille" to "مارسيليا",
    "Monaco" to "موناكو",
    "Lyon" to "ليون",
    "Al Ahly" to "الأهلي",
    "Al Ahly SC" to "الأهلي",
    "Zamalek SC" to "الزمالك",
    "Zamalek" to "الزمالك",
    "Pyramids FC" to "بيراميدز",
    "Pyramids" to "بيراميدز",
    "Future FC" to "مودرن سبورت",
    "Modern Sport FC" to "مودرن سبورت",
    "Ismaily SC" to "الإسماعيلي",
    "Al Masry" to "المصري",
    "Ceramica Cleopatra" to "سيراميكا كليوباترا",
    "Enppi" to "إنبي",
    "Smouha SC" to "سموحة",
    "Al Ittihad" to "الاتحاد",
    "Al Hilal" to "الهلال",
    "Al Nassr" to "النصر",
    "Al Ahli" to "الأهلي السعودي",
    "Al-Ittihad" to "الاتحاد",
    "Al-Hilal" to "الهلال",
    "Al-Nassr" to "النصر",

    "West Ham" to "وست هام",
    "West Ham United" to "وست هام يونايتد",
    "Everton" to "إيفرتون",
    "Brighton" to "برايتون",
    "Brighton and Hove Albion" to "برايتون",
    "Wolves" to "وولفرهامبتون",
    "Wolverhampton Wanderers" to "وولفرهامبتون",
    "Fulham" to "فولهام",
    "Brentford" to "برينتفورد",
    "Crystal Palace" to "كريستال بالاس",
    "Nottingham Forest" to "نوتنجهام فورست",
    "Leicester" to "ليستر سيتي",
    "Leicester City" to "ليستر سيتي",
    "Ipswich" to "إيبسويتش تاون",
    "Bournemouth" to "بورنموث",
    "Burnley" to "بيرنلي",
    "Sunderland" to "سندرلاند",
    "Espanyol" to "إسبانيول",
    "Athletic Club" to "أتلتيك بلباو",
    "Athletic Bilbao" to "أتلتيك بلباو",
    "Real Sociedad" to "ريال سوسيداد",
    "Villarreal" to "فياريال",
    "Real Betis" to "ريال بيتيس",
    "Celta Vigo" to "سيلتا فيجو",
    "Getafe" to "خيتافي",
    "Osasuna" to "أوساسونا",
    "Mallorca" to "مايوركا",
    "Las Palmas" to "لاس بالماس",
    "Alaves" to "ألافيس",
    "Alavés" to "ألافيس",
    "Fiorentina" to "فيورنتينا",
    "Atalanta" to "أتالانتا",
    "Bologna" to "بولونيا",
    "Torino" to "تورينو",
    "Udinese" to "أودينيزي",
    "Genoa" to "جنوى",
    "Sassuolo" to "ساسولو",
    "Cagliari" to "كالياري",
    "Frosinone" to "فروسينوني",
    "Werder Bremen" to "فيردر بريمن",
    "Eintracht Frankfurt" to "آينتراخت فرانكفورت",
    "Stuttgart" to "شتوتجارت",
    "VfB Stuttgart" to "شتوتجارت",
    "Wolfsburg" to "فولفسبورج",
    "Freiburg" to "فرايبورج",
    "Hoffenheim" to "هوفنهايم",
    "Mainz" to "ماينز",
    "Borussia Monchengladbach" to "بوروسيا مونشنجلادباخ",
    "Borussia Mönchengladbach" to "بوروسيا مونشنجلادباخ",
    "Schalke 04" to "شالكه",
    "Hamburger SV" to "هامبورج",
    "Lille" to "ليل",
    "Nice" to "نيس",
    "Rennes" to "رين",
    "Lens" to "لانس",
    "Lorient" to "لوريان",
    "Nantes" to "نانت",
    "Strasbourg" to "ستراسبورج",
    "Toulouse" to "تولوز",
    "Montpellier" to "مونبلييه",
    "Reims" to "ريمس",
    "Feyenoord" to "فينورد",
    "Ajax" to "أياكس",
    "PSV Eindhoven" to "آيندهوفن",
    "Benfica" to "بنفيكا",
    "Porto" to "بورتو",
    "Sporting CP" to "سبورتنج لشبونة",
    "Celtic" to "سيلتيك",
    "Rangers" to "رينجرز",
    "Galatasaray" to "غلطة سراي",
    "Fenerbahce" to "فنربخشة",
    "Fenerbahçe" to "فنربخشة",
    "Besiktas" to "بشكتاش",
    "Beşiktaş" to "بشكتاش",
    "Al Shabab" to "الشباب السعودي",
    "Al-Ettifaq" to "الاتفاق",
    "Al-Taawoun" to "التعاون",
    "Al-Fateh" to "الفتح",
    "Al-Riyadh" to "الرياض",
    "Al-Wehda" to "الوحدة",
    "Al-Kholood" to "الخلود",
    "Al-Qadsiah" to "القادسية",
    "Al-Duhail" to "الدحيل",
    "Al Sadd" to "السد",
    "Al Ain" to "العين",
    "Urawa Reds" to "أوراوا ريدز",
    "Yokohama F. Marinos" to "يوكوهاما مارينوس",
    "Inter Miami" to "إنتر ميامي",
    "LA Galaxy" to "لوس أنجلوس جالاكسي",
    "New York City" to "نيويورك سيتي",
    "Flamengo" to "فلامنجو",
    "Palmeiras" to "بالميراس",
    "River Plate" to "ريفر بليت",
    "Boca Juniors" to "بوكا جونيورز",
    "Al Ahly Benghazi" to "الأهلي بنغازي",
    "Wydad AC" to "الوداد",
    "Raja Casablanca" to "الرجاء",
    "Espérance de Tunis" to "الترجي التونسي",
    "Esperance Tunis" to "الترجي التونسي",
    "Mamelodi Sundowns" to "ماميلودي صن داونز",
    "TP Mazembe" to "تي بي مازيمبي",
    "Al Hilal Omdurman" to "الهلال السوداني",
    "Al Merrikh" to "المريخ السوداني"
)

private val featuredLeagues = setOf(
    "الدوري الإنجليزي الممتاز",
    "الدوري الإسباني",
    "الدوري الإيطالي",
    "الدوري الألماني",
    "الدوري الفرنسي",
    "الدوري المصري الممتاز",
    "الدوري السعودي",
    "دوري أبطال أوروبا",
    "الدوري الأوروبي",
    "دوري المؤتمر الأوروبي",
    "كأس العالم",
    "كأس الأمم الأفريقية",
    "دوري أبطال أفريقيا",
    "كأس الكونفدرالية الأفريقية",
    "الدوري الهولندي",
    "الدوري البرتغالي",
    "الدوري التركي",
    "الدوري الأمريكي",
    "كأس ملك إسبانيا",
    "كأس الاتحاد الإنجليزي",
    "كأس الرابطة الإنجليزية",
    "كأس إيطاليا",
    "كأس ألمانيا",
    "كأس فرنسا",
    "دوري أبطال آسيا",
    "دوري أبطال آسيا للنخبة",
    "الدوري البرازيلي"
)

private fun isFeaturedLeague(name: String): Boolean =
    name.trim() in featuredLeagues

private fun arabicLeagueName(name: String, country: String = ""): String {
    val cleanName = name.trim()
    if (cleanName.equals("Serie A", ignoreCase = true) && country.equals("Brazil", ignoreCase = true)) {
        return "الدوري البرازيلي"
    }
    return arabicLeagueNames.entries.firstOrNull { it.key.equals(cleanName, ignoreCase = true) }?.value
        ?: cleanName
}

private fun arabicTeamName(name: String): String {
    val cleanName = name.trim()
    return arabicTeamNames.entries.firstOrNull { it.key.equals(cleanName, ignoreCase = true) }?.value
        ?: cleanName
}

private fun isLiveStatus(status: String): Boolean =
    status in setOf("1H", "2H", "HT", "ET", "BT", "P", "LIVE")

private fun statusColor(status: String): Color =
    if (isLiveStatus(status)) LiveRed else Muted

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
        "TBD", "NS" -> "لم تبدأ"
        "1H" -> "الشوط الأول"
        "HT" -> "استراحة بين الشوطين"
        "2H" -> "الشوط الثاني"
        "ET" -> "وقت إضافي"
        "BT" -> "استراحة الوقت الإضافي"
        "P" -> "ركلات ترجيح"
        "FT", "AET", "PEN" -> "انتهت"
        "LIVE" -> "مباشر"
        "SUSP" -> "معلقة"
        "INT" -> "متوقفة مؤقتًا"
        "PST" -> "مؤجلة"
        "CANC" -> "أُلغيت"
        "ABD" -> "أُوقفت"
        "AWD" -> "فوز اعتباري"
        "WO" -> "انسحاب"
        else -> status
    }
}

@Composable
private fun CompositionLocalProviderRtl(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(content = content)
    }
}
