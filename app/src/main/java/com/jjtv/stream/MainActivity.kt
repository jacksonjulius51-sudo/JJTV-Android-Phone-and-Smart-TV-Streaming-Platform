package com.jjtv.stream

import android.os.Bundle
import android.content.Intent
import android.speech.RecognizerIntent
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.Context
import android.content.ContextWrapper
import android.util.Rational
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// JJTV official brand palette: royal blue + luxury gold.
private val Blue = Color(0xFF062B5B)
private val BlueTop = Color(0xFF0A4A91)
private val Panel = Color(0xFF0B376D)
private val PanelLight = Color(0xFF14518F)
private val ElectricBlue = Color(0xFF1677D2)
private val Gold = Color(0xFFFFC857)
private val GoldDeep = Color(0xFFD99A28)
private val Muted = Color(0xFFAAB9CC)
private val White = Color(0xFFF7F8FC)

data class Channel(val name: String, val category: String, val description: String, val streamUrl: String? = null, val logoUrl: String? = null, val country: String? = null, val sourceName: String? = null, val sourceUrl: String? = null, val quality: String? = null, val channelId: String? = null, val alternateStreamUrls: List<String> = emptyList())

private fun isPlayableHttpUrl(value: String?): Boolean {
    if (value.isNullOrBlank()) return false
    return try {
        val uri = java.net.URI(value.trim())
        val host = uri.host?.lowercase().orEmpty()
        (uri.scheme == "https" || uri.scheme == "http") && host.isNotBlank() &&
            host != "youtube.com" && !host.endsWith(".youtube.com") &&
            host != "youtu.be" && !host.endsWith(".youtu.be") &&
            host != "youtube-nocookie.com" && !host.endsWith(".youtube-nocookie.com")
    } catch (_: Exception) { false }
}
data class Programme(val channelName: String, val title: String, val start: String, val end: String)

private const val JJTV_API_BASE_URL = "https://jjtv-api.jacksonjulius51.workers.dev"

private suspend fun fetchCloudChannels(): List<Channel> = withContext(Dispatchers.IO) {
    val connection = (URL("$JJTV_API_BASE_URL/api/channels").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10000
        readTimeout = 15000
        setRequestProperty("Accept", "application/json")
    }
    try {
        val status = connection.responseCode
        if (status !in 200..299) throw IllegalStateException("Cloud API returned HTTP $status")
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        val array = org.json.JSONObject(body).optJSONArray("channels") ?: org.json.JSONArray()
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optString("name").trim()
            val category = item.optString("category").trim()
            if (name.isBlank() || category.isBlank()) null else Channel(
                name = name,
                category = category,
                description = item.optString("description", "Cloud catalogue"),
                streamUrl = item.optString("streamUrl").takeIf { isPlayableHttpUrl(it) },
                logoUrl = item.optString("logoUrl").takeIf { isPlayableHttpUrl(it) },
                country = item.optString("country").takeIf { it.isNotBlank() },
                sourceName = item.optString("sourceName").takeIf { it.isNotBlank() },
                sourceUrl = item.optString("sourceUrl").takeIf { isPlayableHttpUrl(it) },
                quality = item.optString("quality").takeIf { it.isNotBlank() },
                channelId = item.optString("id").takeIf { it.isNotBlank() },
                alternateStreamUrls = (item.optJSONArray("alternateStreamUrls")?.let { urls -> (0 until urls.length()).map { urls.optString(it) }.filter { isPlayableHttpUrl(it) } } ?: emptyList())
            )
        }
    } finally {
        connection.disconnect()
    }
}

private fun channelKey(value: String): String = value.lowercase().replace(Regex("[^a-z0-9]+"), "")

private fun isTanzaniaChannel(channel: Channel): Boolean {
    val country = channel.country?.trim()?.lowercase().orEmpty()
    if (country in setOf("tz", "tza", "tanzania", "united republic of tanzania")) return true
    val source = channel.sourceUrl?.lowercase().orEmpty()
    if (source.contains("/countries/tz.m3u") || source.contains("/streams/tz.m3u") ||
        source.contains("/channels/tz.m3u") || source.contains("/regions/tz.m3u")) return true
    val identity = listOf(channel.name, channel.description, channel.sourceName).joinToString(" ").lowercase()
    return Regex("\\b(tbc\\s*[12]?|itv\\s*tanzania|azam\\s*tv|clouds\\s*tv|wasafi\\s*tv|star\\s*tv\\s*tanzania|mwananchi\\s*tv|dodoma\\s*tv|ibn\\s*tv(?:\\s*africa)?|mahaasin\\s*tv|tanzania\\s*safari\\s*channel)\\b")
        .containsMatchIn(identity)
}

private fun countryFlag(country: String?): String {
    val value = country?.trim().orEmpty()
    if (value.isBlank()) return "🌍"
    val code = when (value.lowercase()) {
        "tanzania", "tz" -> "TZ"
        "kenya", "ke" -> "KE"
        "uganda", "ug" -> "UG"
        "rwanda", "rw" -> "RW"
        "burundi", "bi" -> "BI"
        "south sudan", "ss" -> "SS"
        "somalia", "so" -> "SO"
        "nigeria", "ng" -> "NG"
        "ghana", "gh" -> "GH"
        "south africa", "za" -> "ZA"
        "united states", "usa", "us" -> "US"
        "united kingdom", "uk", "gb" -> "GB"
        "bolivia", "bo" -> "BO"
        "international", "world" -> "UN"
        else -> value.uppercase().takeIf { it.length == 2 && it.all(Char::isLetter) } ?: ""
    }
    if (code.isBlank()) return "🌍"
    if (code == "UN") return "🌐"
    val first = Character.codePointAt(code, 0) - 65 + 0x1F1E6
    val second = Character.codePointAt(code, 1) - 65 + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

private suspend fun fetchChannelLogos(): Map<String, String> = withContext(Dispatchers.IO) {
    fun readJsonArray(endpoint: String): org.json.JSONArray? {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 25000
            setRequestProperty("User-Agent", "JJTV-Android/1.2")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) null
            else org.json.JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    // IPTV-org removed the old "logo" property from channels.json in 2025.
    // The current API publishes logos.json separately and links each logo by channel ID.
    val channelData = readJsonArray("https://iptv-org.github.io/api/channels.json")
        ?: return@withContext emptyMap()
    val logoData = readJsonArray("https://iptv-org.github.io/api/logos.json")
        ?: return@withContext emptyMap()

    val logoByChannel = mutableMapOf<String, String>()
    val groupedLogos = mutableMapOf<String, MutableList<org.json.JSONObject>>()
    for (i in 0 until logoData.length()) {
        val item = logoData.optJSONObject(i) ?: continue
        val channelId = item.optString("channel").trim()
        val url = item.optString("url").trim()
        if (channelId.isBlank() || !url.startsWith("https://", ignoreCase = true)) continue
        groupedLogos.getOrPut(channelId) { mutableListOf() }.add(item)
    }

    fun formatRank(item: org.json.JSONObject): Int = when (item.optString("format").uppercase()) {
        "PNG" -> 0
        "WEBP" -> 1
        "JPEG" -> 2
        "AVIF" -> 3
        "APNG" -> 4
        "GIF" -> 5
        // SVG is deliberately last: the current Coil image loader has no SVG decoder.
        "SVG" -> 9
        else -> 8
    }

    groupedLogos.forEach { (channelId, candidates) ->
        val selected = candidates
            .filter { formatRank(it) < 9 }
            .sortedWith(
                compareByDescending<org.json.JSONObject> { it.optBoolean("in_use", false) }
                    .thenBy { formatRank(it) }
                    .thenBy {
                        kotlin.math.abs(it.optInt("width", 512) - 512) +
                            kotlin.math.abs(it.optInt("height", 512) - 512)
                    }
            )
            .firstOrNull()
        val url = selected?.optString("url")?.takeIf { it.startsWith("https://", true) }
        if (url != null) logoByChannel[channelId] = url
    }

    val logosByName = mutableMapOf<String, String>()
    for (i in 0 until channelData.length()) {
        val item = channelData.optJSONObject(i) ?: continue
        val channelId = item.optString("id").trim()
        val logo = logoByChannel[channelId] ?: continue
        val names = mutableListOf(item.optString("name"))
        val aliases = item.optJSONArray("alt_names")
        if (aliases != null) {
            for (j in 0 until aliases.length()) names += aliases.optString(j)
        }
        names.filter { it.isNotBlank() }.forEach { name ->
            val key = channelKey(name)
            if (key.isNotBlank() && !logosByName.containsKey(key)) logosByName[key] = logo
        }
    }
    logosByName
}
private fun addMissingChannelLogos(channels: List<Channel>, logos: Map<String, String>): List<Channel> =
    channels.map { channel ->
        if (isPlayableHttpUrl(channel.logoUrl)) channel
        else channel.copy(logoUrl = logos[channelKey(channel.name)])
    }

private val thirdPartyPlaylists = listOf(
    // These are channel-bearing playlists. index.m3u is a directory of relative
    // playlist paths, not a media-channel playlist, so parsing it as streams yields zero.
    // Keep Tanzania excluded per JJTV catalogue rules.
    "https://iptv-org.github.io/iptv/regions/afr.m3u",
    "https://iptv-org.github.io/iptv/categories/news.m3u",
    "https://iptv-org.github.io/iptv/categories/movies.m3u",
    "https://iptv-org.github.io/iptv/categories/sports.m3u",
    "https://iptv-org.github.io/iptv/categories/music.m3u"
)

private fun normaliseChannelCategory(value: String): String {
    val label = value.trim().lowercase()
    return when {
        "football" in label || "soccer" in label -> "Football"
        "sport" in label -> "Sports"
        "news" in label -> "News"
        "movie" in label || "film" in label -> "Movies"
        "music" in label -> "Music"
        "entertainment" in label || "series" in label -> "Entertainment"
        else -> value.trim().ifBlank { "General" }
    }
}

private fun parseM3uChannels(text: String, playlistUrl: String): List<Channel> {
    val result = mutableListOf<Channel>()
    var name = ""
    var category = "General"
    var logo: String? = null
    var country: String? = null
    var quality: String? = null
    var channelId: String? = null
    val attribute = Regex("([\\w-]+)=\"([^\"]*)\"")
    text.lineSequence().forEach { raw ->
        val line = raw.trim()
        when {
            line.startsWith("#EXTINF", ignoreCase = true) -> {
                val info = line.substringAfter("#EXTINF:", "")
                name = info.substringAfterLast(',', "").trim()
                val attrs = attribute.findAll(info.substringBeforeLast(',', "")).associate {
                    it.groupValues[1].lowercase() to it.groupValues[2]
                }
                category = normaliseChannelCategory(attrs["group-title"].orEmpty())
                logo = attrs["tvg-logo"]?.takeIf { isPlayableHttpUrl(it) }
                country = attrs["tvg-country"]?.takeIf { it.isNotBlank() }
                channelId = attrs["tvg-id"]?.takeIf { it.isNotBlank() }
                quality = Regex("(?i)\\b(4k|2160p|1080p|720p|480p|hd|sd)\\b")
                    .find(name)?.value?.uppercase()
            }
            line.isNotBlank() && !line.startsWith("#") -> {
                if (name.isNotBlank() && isPlayableHttpUrl(line)) {
                    result += Channel(
                        name = name.replace(Regex("\\s*\\((?:4K|2160P|1080P|720P|480P|HD|SD)\\)\\s*$", RegexOption.IGNORE_CASE), "").trim(),
                        category = category,
                        description = "Public playlist entry • verify availability in player",
                        streamUrl = line,
                        logoUrl = logo,
                        country = country,
                        sourceName = "iptv-org public playlist",
                        sourceUrl = playlistUrl,
                        quality = quality,
                        channelId = channelId
                    )
                }
                name = ""; category = "General"; logo = null; country = null; quality = null; channelId = null
            }
        }
    }
    return result
}

private suspend fun fetchThirdPartyChannels(): List<Channel> = withContext(Dispatchers.IO) {
    val all = linkedMapOf<String, Channel>()
    val visited = mutableSetOf<String>()

    fun merge(channel: Channel) {
        if (isTanzaniaChannel(channel)) return
        val key = channelKey(channel.name)
        val existing = all[key]
        if (existing == null) {
            all[key] = channel
        } else {
            val sameId = existing.channelId != null && channel.channelId != null &&
                existing.channelId == channel.channelId
            val sameCountry = existing.country != null && channel.country != null &&
                existing.country.equals(channel.country, true)
            val noConflictingId = existing.channelId == null || channel.channelId == null || sameId
            if (noConflictingId && (sameId || sameCountry ||
                    (existing.channelId == null && channel.channelId == null))) {
                all[key] = existing.copy(
                    alternateStreamUrls = (existing.alternateStreamUrls + listOfNotNull(channel.streamUrl) +
                        channel.alternateStreamUrls).filter { isPlayableHttpUrl(it) && it != existing.streamUrl }.distinct()
                )
            }
        }
    }

    suspend fun loadPlaylist(playlist: String, depth: Int = 0) {
        if (depth > 1 || !visited.add(playlist)) return
        try {
            val connection = (URL(playlist).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 25000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "JJTV-Android/1.2")
                setRequestProperty("Accept", "audio/x-mpegurl, application/vnd.apple.mpegurl, */*")
            }
            val body = try {
                if (connection.responseCode !in 200..299) return
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }

            // Resolve nested M3U playlist references against their parent URL.
            // Never pass a playlist index's relative path to ExoPlayer as a stream URL.
            val nested = mutableListOf<String>()
            body.lineSequence().map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .forEach { line ->
                    val resolved = try { URL(URL(playlist), line).toString() } catch (_: Exception) { "" }
                    if (resolved.substringBefore("?").endsWith(".m3u", true) &&
                        isPlayableHttpUrl(resolved)) nested += resolved
                }
            parseM3uChannels(body, playlist).forEach(::merge)
            nested.distinct().forEach { loadPlaylist(it, depth + 1) }
        } catch (_: Exception) {
            // One unavailable provider playlist must not cancel the remaining sources.
        }
    }

    // Publicly listed free-to-air beIN SPORTS XTRA HLS endpoints.
    // These are XTRA only (not beIN SPORTS English 1/2/3); availability and
    // playback from each region must still be verified by the player.
    val beinXtraFeeds = listOf(
        "https://bein-xtra-bein.amagi.tv/playlist.m3u8",
        "https://bein-xtra-xumo.amagi.tv/playlist.m3u8",
        "https://bein-beinxtrasports-firetv.amagi.tv/playlist.m3u8"
    ).filter { isPlayableHttpUrl(it) }
    if (beinXtraFeeds.isNotEmpty()) {
        merge(
            Channel(
                name = "beIN SPORTS XTRA",
                category = "Sports",
                description = "Free-to-air English-language XTRA channel • public HLS sources; regional playback unverified",
                streamUrl = beinXtraFeeds.first(),
                country = "United States",
                sourceName = "Public IPTV / Amagi CDN listings",
                sourceUrl = "https://github.com/iptv-org/iptv",
                quality = "1080P",
                channelId = "beINSPORTSXTRA.us",
                alternateStreamUrls = beinXtraFeeds.drop(1)
            )
        )
    }

    thirdPartyPlaylists.forEach { loadPlaylist(it) }
    val logos = try { fetchChannelLogos() } catch (_: Exception) { emptyMap() }
    addMissingChannelLogos(all.values.toList(), logos)
}

class MainActivity : ComponentActivity() {
    private lateinit var crashFile: java.io.File

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        crashFile = java.io.File(filesDir, "jjtv-last-crash.txt")
        val previousCrash = try {
            crashFile.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) { null }

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                crashFile.writeText(android.util.Log.getStackTraceString(error))
            } catch (_: Exception) { }
            previousHandler?.uncaughtException(thread, error)
        }

        setContent {
            var report by remember { mutableStateOf(previousCrash) }
            if (report != null) {
                CrashReportScreen(
                    report = report.orEmpty(),
                    onRetry = {
                        try { crashFile.delete() } catch (_: Exception) { }
                        report = null
                    }
                )
            } else {
                JJTVApp()
            }
        }
    }
}

@Composable
private fun CrashReportScreen(report: String, onRetry: () -> Unit) {
    val context = LocalContext.current
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Gold, background = Blue, surface = Panel, onBackground = White, onSurface = White
    )) {
        Column(
            Modifier.fillMaxSize().background(Blue).statusBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("JJTV CRASH REPORT", color = Gold, fontSize = 23.sp, fontWeight = FontWeight.Black)
            Text(
                "JJTV saved the technical error from its previous launch. Share this report so the crash can be fixed.",
                color = White
            )
            Surface(color = Panel, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
                Text(
                    report.take(18000),
                    color = Muted,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(12.dp).verticalScroll(rememberScrollState())
                )
            }
            Button(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "JJTV Android crash report")
                        putExtra(Intent.EXTRA_TEXT, report.take(18000))
                    }
                    context.startActivity(Intent.createChooser(send, "Share JJTV crash report"))
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Blue)
            ) { Text("SHARE CRASH REPORT") }
            OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text("RETRY JJTV", color = Gold)
            }
        }
    }
}

@Composable
fun JJTVApp() {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("jjtv_user_data", android.content.Context.MODE_PRIVATE) }
    var selected by remember { mutableStateOf("Home") }
    var showSearchBox by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var menuDialog by remember { mutableStateOf<String?>(null) }
    val voiceSearchLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) query = spoken
        }
    }
    fun startVoiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a channel or category")
        }
        try { voiceSearchLauncher.launch(intent) } catch (_: Exception) { menuDialog = "Voice search unavailable" }
    }
    var activeChannel by remember { mutableStateOf<Channel?>(null) }
    var startupAutoplayHandled by remember { mutableStateOf(false) }
    var showChannelManager by remember { mutableStateOf(false) }
    var showAppSettings by remember { mutableStateOf(false) }
    var showProfiles by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    var programmes by remember {
        mutableStateOf<List<Programme>>(run {
            val raw = preferences.getString("epg_programmes", null)
            if (raw.isNullOrBlank()) emptyList<Programme>() else try {
                val array = org.json.JSONArray(raw)
                (0 until array.length()).map { i ->
                    val item = array.getJSONObject(i)
                    Programme(item.getString("channel"), item.getString("title"), item.getString("start"), item.getString("end"))
                }
            } catch (_: Exception) { emptyList<Programme>() }
        })
    }
    var showAnalytics by remember { mutableStateOf(false) }
    var showParentalSettings by remember { mutableStateOf(false) }
    var showPinPrompt by remember { mutableStateOf(false) }
    var pendingChannel by remember { mutableStateOf<Channel?>(null) }
    var parentalEnabled by remember { mutableStateOf(preferences.getBoolean("parental_enabled", false)) }
    var parentalPinHash by remember { mutableStateOf(preferences.getString("parental_pin_hash", "") ?: "") }
    var restrictedCategories by remember { mutableStateOf(preferences.getStringSet("restricted_categories", setOf("Kids"))?.toSet() ?: setOf("Kids")) }
    var playbackQuality by remember { mutableStateOf(preferences.getString("playback_quality", "Auto") ?: "Auto") }
    var pinEntry by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf("") }
    var profiles by remember { mutableStateOf(preferences.getStringSet("profiles", setOf("Main"))?.toSet() ?: setOf("Main")) }
    var selectedProfile by remember { mutableStateOf(preferences.getString("active_profile", "Main") ?: "Main") }
    var playCount by remember { mutableIntStateOf(preferences.getInt("play_count", 0)) }
    var channels by remember {
        mutableStateOf<List<Channel>>(run {
            val stored = preferences.getString("channels_v1", null)
            if (stored.isNullOrBlank()) emptyList() else try {
                val array = org.json.JSONArray(stored)
                (0 until array.length()).map { index ->
                    val item = array.getJSONObject(index)
                    Channel(item.getString("name"), item.getString("category"),
                        item.optString("description", "Custom channel"),
                        item.optString("streamUrl").takeIf { isPlayableHttpUrl(it) },
                        item.optString("logoUrl").takeIf { isPlayableHttpUrl(it) },
                        item.optString("country").takeIf { it.isNotBlank() },
                        item.optString("sourceName").takeIf { it.isNotBlank() },
                        item.optString("sourceUrl").takeIf { isPlayableHttpUrl(it) },
                        item.optString("quality").takeIf { it.isNotBlank() },
                        item.optString("channelId").takeIf { it.isNotBlank() },
                        (item.optJSONArray("alternateStreamUrls")?.let { urls -> (0 until urls.length()).map { urls.optString(it) }.filter { isPlayableHttpUrl(it) } } ?: emptyList()))
                }
            } catch (_: Exception) { emptyList() }
        })
    }
    var cloudStatus by remember { mutableStateOf("Connecting to JJTV cloud catalogue…") }
    var autoplay by remember { mutableStateOf(preferences.getBoolean("autoplay", false)) }
    var showPlaybackHints by remember { mutableStateOf(preferences.getBoolean("playback_hints", true)) }
    BackHandler(enabled = showChannelManager || showAppSettings || showProfiles || showGuide || showAnalytics || showParentalSettings || showPinPrompt) {
        showChannelManager = false
        showAppSettings = false
        showProfiles = false
        showGuide = false
        showAnalytics = false
        showParentalSettings = false
        showPinPrompt = false
        pinEntry = ""
        pinError = ""
    }
    BackHandler(enabled = activeChannel != null) { activeChannel = null }
    var favourites by remember {
        mutableStateOf(preferences.getStringSet("favourites", emptySet())?.toSet() ?: emptySet())
    }
    var recentNames by remember {
        mutableStateOf<List<String>>(preferences.getString("recent_channels", "").orEmpty().split("|").filter { it.isNotBlank() })
    }
    val categories = (listOf("All", "News", "Sports", "Football", "Movies", "Music", "Entertainment") + channels.map { it.category }).distinct()
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 700

    LaunchedEffect(Unit) {
        cloudStatus = "Checking JJTV catalogue and stream sources…"
        val cloudChannels = try { fetchCloudChannels() } catch (_: Exception) { emptyList() }
        val imported = try { fetchThirdPartyChannels() } catch (_: Exception) { emptyList() }
        val importedByName = imported.groupBy { channelKey(it.name) }
        val cloudNames = cloudChannels.map { channelKey(it.name) }.toSet()

        // Keep the JJTV catalogue as the primary list, but fill missing stream
        // URLs from exact-name matches in the configured public playlists.
        val enrichedCloud = cloudChannels.map { cloud ->
            // Only consider exact normalized channel names, and reject conflicting
            // country metadata so similarly named regional feeds are not mixed.
            val matches = importedByName[channelKey(cloud.name)].orEmpty().filter { candidate ->
                cloud.country == null || candidate.country == null || cloud.country.equals(candidate.country, true)
            }
            val match = matches.firstOrNull()
            val primary = cloud.streamUrl?.takeIf { isPlayableHttpUrl(it) } ?: match?.streamUrl
            cloud.copy(
                streamUrl = primary,
                sourceName = cloud.sourceName ?: match?.sourceName,
                sourceUrl = cloud.sourceUrl ?: match?.sourceUrl,
                quality = cloud.quality ?: match?.quality,
                alternateStreamUrls = (cloud.alternateStreamUrls + matches.flatMap { listOfNotNull(it.streamUrl) + it.alternateStreamUrls })
                    .filter { isPlayableHttpUrl(it) && it != primary }.distinct()
            )
        }
        // Also retain playlist entries not already represented by the cloud catalogue.
        val additional = imported.filterNot { channelKey(it.name) in cloudNames }
        val merged = (enrichedCloud + additional)
            .filterNot { isTanzaniaChannel(it) }
            .distinctBy { channelKey(it.name) }
        val logos = try { fetchChannelLogos() } catch (_: Exception) { emptyMap() }
        // Do not erase a previously cached catalogue when both remote sources fail.
        // Prefer freshly merged data, otherwise retain the last known channel list.
        channels = if (merged.isNotEmpty()) addMissingChannelLogos(merged, logos) else channels

        val configured = channels.count { isPlayableHttpUrl(it.streamUrl) }
        val missing = channels.size - configured
        cloudStatus = "JJTV catalogue • ${channels.size} channels • ${configured} with stream URLs • ${missing} need a verified stream source."
    }

    LaunchedEffect(channels) {
        if (!startupAutoplayHandled && channels.isNotEmpty()) {
            // Prefer the requested English-language feed specifically. Do not let
            // the broader "beIN Sports 1" match select the unrelated base channel.
            val launchChannel = channels.firstOrNull {
                it.name.contains("beIN Sports English 1", ignoreCase = true) &&
                    isPlayableHttpUrl(it.streamUrl)
            } ?: channels.firstOrNull {
                it.name.contains("beIN Sports English 1", ignoreCase = true)
            }

            if (launchChannel != null) {
                startupAutoplayHandled = true
                if (parentalEnabled && launchChannel.category in restrictedCategories && parentalPinHash.isNotBlank()) {
                    pendingChannel = launchChannel
                    pinEntry = ""
                    pinError = ""
                    showPinPrompt = true
                } else {
                    activeChannel = launchChannel
                }
            } else {
                // Keep waiting if catalogue sources have not finished loading;
                // never silently fall back to beIN Sports 1.
                cloudStatus = "beIN Sports English 1 is not in the current catalogue yet; startup autoplay is waiting for that channel."
            }
        }
    }

    LaunchedEffect(favourites) {
        preferences.edit().putStringSet("favourites", favourites.toSet()).apply()
    }
    LaunchedEffect(recentNames) {
        preferences.edit().putString("recent_channels", recentNames.joinToString("|")).apply()
    }

    LaunchedEffect(channels) {
        val array = org.json.JSONArray()
        channels.forEach { channel ->
            array.put(org.json.JSONObject().apply {
                put("name", channel.name); put("category", channel.category)
                put("description", channel.description); put("streamUrl", channel.streamUrl ?: "")
                put("logoUrl", channel.logoUrl ?: ""); put("country", channel.country ?: "")
                put("sourceName", channel.sourceName ?: ""); put("sourceUrl", channel.sourceUrl ?: "")
                put("quality", channel.quality ?: "")
                put("channelId", channel.channelId ?: "")
                put("alternateStreamUrls", org.json.JSONArray(channel.alternateStreamUrls))
            })
        }
        preferences.edit().putString("channels_v1", array.toString()).apply()
    }
    LaunchedEffect(programmes) {
        val array = org.json.JSONArray()
        programmes.forEach { programme ->
            array.put(org.json.JSONObject().apply {
                put("channel", programme.channelName); put("title", programme.title)
                put("start", programme.start); put("end", programme.end)
            })
        }
        preferences.edit().putString("epg_programmes", array.toString()).apply()
    }
    LaunchedEffect(parentalEnabled, parentalPinHash, restrictedCategories, playbackQuality) {
        preferences.edit().putBoolean("parental_enabled", parentalEnabled)
            .putString("parental_pin_hash", parentalPinHash)
            .putStringSet("restricted_categories", restrictedCategories)
            .putString("playback_quality", playbackQuality).apply()
    }
    LaunchedEffect(profiles, selectedProfile, playCount) {
        preferences.edit().putStringSet("profiles", profiles)
            .putString("active_profile", selectedProfile)
            .putInt("play_count", playCount).apply()
    }
    LaunchedEffect(autoplay, showPlaybackHints) {
        preferences.edit().putBoolean("autoplay", autoplay)
            .putBoolean("playback_hints", showPlaybackHints).apply()
    }

    val activeCategory = when (selected) {
        "Movies" -> "Movies"
        "Sports" -> "Sports"
        "News" -> "News"
        "Music" -> "Music"
        else -> category
    }
    val matching = channels.filter {
        (activeCategory == "All" || it.category.equals(activeCategory, ignoreCase = true) ||
            (activeCategory == "Sports" && it.category.equals("Football", ignoreCase = true))) &&
            (query.isBlank() || it.name.contains(query, ignoreCase = true) ||
                it.category.contains(query, ignoreCase = true))
    }
    val recentChannels = recentNames.mapNotNull { name -> channels.find { it.name == name } }
    val visible = when (selected) {
        "Favourites" -> matching.filter { favourites.contains(it.name) }
        "History" -> recentChannels.filter { channel ->
            query.isBlank() || channel.name.contains(query, ignoreCase = true)
        }
        else -> matching
    }

    fun openChannel(channel: Channel) {
        recentNames = (listOf(channel.name) + recentNames.filterNot { it == channel.name }).take(10)
        playCount += 1
        selected = "Live TV"
        activeChannel = channel
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Gold, secondary = GoldDeep, background = Blue, surface = Panel,
        onPrimary = Blue, onBackground = White, onSurface = White
    )) {
        Column(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xFF02060D), Blue, Color(0xFF01040A)))
            ).statusBarsPadding()
        ) {
            Header(wide, onMenuAction = { action ->
                when (action) {
                    "All channels" -> { selected = "Live TV"; category = "All"; query = "" }
                    "Channel settings" -> showChannelManager = true
                    "App settings" -> showAppSettings = true
                    "Profiles" -> showProfiles = true
                    "Programme guide" -> showGuide = true
                    "Admin analytics" -> showAnalytics = true
                    "Parental controls" -> showParentalSettings = true
                    "Sports Centre" -> { selected = "Sports"; category = "Sports"; query = "" }
                    "News", "Sports", "Entertainment", "Movies" -> { selected = "Live TV"; category = action; query = "" }
                    "Favourites" -> { selected = "Favourites"; category = "All"; query = "" }
                    else -> menuDialog = action
                }
            }, onSearch = { showSearchBox = !showSearchBox; if (!showSearchBox) query = "" }, onNotifications = { menuDialog = "Notifications" })
            NavigationBar(selected = selected, onSelect = { tab ->
                query = ""
                when (tab) {
                    "Guide" -> showGuide = true
                    "Movies", "Sports", "News", "Music" -> { selected = tab; category = tab }
                    else -> { selected = tab; category = "All" }
                }
            }, wide = wide)
            if (showSearchBox) SearchBox(query = query, onQuery = { query = it }, onVoice = { startVoiceSearch() })
            // The single primary player is fixed above the scrolling catalogue.
            // Channel browsing scrolls independently; playback never moves off-screen.
            activeChannel?.let { channel ->
                PlayerPlaceholder(
                    channel = channel,
                    wide = wide,
                    autoplay = true,
                    showHints = showPlaybackHints,
                    quality = playbackQuality,
                    onBack = { activeChannel = null }
                )
            }
            LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = if (wide) 34.dp else 20.dp, end = if (wide) 34.dp else 20.dp, top = 12.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (selected == "Home") {
                        item { SectionHeading("", "International Channels") }
                        // Curated international home-screen lineup. Only catalogue
                        // entries with real imported channel records are shown.
                        // International priority order. These names only promote matching
                        // catalogue records; they do not create or certify stream URLs.
                        val internationalPriority = listOf(
                            "Al Jazeera English",
                            "Al Jazeera",
                            "beIN Sports 2",
                            "beIN Sports 3",
                            "beIN Sports English 2",
                            "beIN Sports English 1",
                            "Sony MAX",
                            "Sony Max",
                            "MBC MAX",
                            "WWE Network",
                            "WWE",
                            "BBC News",
                            "BBC World News",
                            "CNN International",
                            "CNN",
                            "Sky News",
                            "Sky Sports",
                            "Eurosport",
                            "ESPN",
                            "SuperSport",
                            "DAZN",
                            "France 24",
                            "DW",
                            "CNBC",
                            "Bloomberg",
                            "Al Arabiya",
                            "Euronews",
                            "Discovery Channel",
                            "National Geographic",
                            "Animal Planet",
                            "History",
                            "HBO",
                            "Star Movies",
                            "Sony Entertainment Television",
                            "MTV",
                            "Trace Urban",
                            "Trace Africa",
                            "Cartoon Network",
                            "Nickelodeon",
                            "Disney Channel"
                        )
                        val popular = visible
                            .distinctBy { it.name.lowercase() }
                            .sortedBy { channel ->
                                val rank = internationalPriority.indexOfFirst {
                                    channel.name.contains(it, ignoreCase = true)
                                }
                                if (rank < 0) Int.MAX_VALUE else rank
                            }
                            .take(12)
                        popular.chunked(3).forEach { rowChannels ->
                            item {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    rowChannels.forEach { channel -> PremiumChannelTile(channel, Modifier.weight(1f), wide) { openChannel(channel) } }
                                    repeat(3 - rowChannels.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Sports Arena", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text("See All  ›", color = Muted, fontSize = 12.sp, modifier = Modifier.clickable { selected = "Sports"; category = "Sports" })
                            }
                        }
                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                SportsLeagueTile("Premier League", "♛", Modifier.weight(1f), wide) { selected = "Sports"; category = "Sports" }
                                SportsLeagueTile("LaLiga", "⚽", Modifier.weight(1f), wide) { selected = "Sports"; category = "Sports" }
                                SportsLeagueTile("Serie A", "A", Modifier.weight(1f), wide) { selected = "Sports"; category = "Sports" }
                            }
                        }
                    } else {
                        item {
                            Text(
                                when (selected) {
                                    "Live TV" -> "LIVE TELEVISION"
                                    "Favourites" -> "YOUR FAVOURITES"
                                    "History" -> "RECENTLY WATCHED"
                                    else -> "EXPLORE $selected"
                                },
                                color = Gold, fontSize = 12.sp, letterSpacing = 2.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                when (selected) {
                                    "Live TV" -> "Find something live."
                                    "Favourites" -> "Your personal lineup."
                                    "History" -> "Continue watching channels you opened recently."
                                    "Movies" -> "Discover movies and cinema channels."
                                    "Sports" -> "Follow the action across sports."
                                    "News" -> "Stay connected to the world."
                                    "Music" -> "Music from Africa and beyond."
                                    else -> "Your personal entertainment lineup."
                                },
                                color = White, fontSize = if (wide) 32.sp else 27.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        item { CategoryRow(categories, category, wide) { category = it } }
                    }

                    if (visible.isEmpty()) {
                        item {
                            EmptyState(
                                when (selected) {
                                    "Favourites" -> "No favourites yet"
                                    "History" -> "Nothing watched yet"
                                    else -> "No matching channels"
                                },
                                when (selected) {
                                    "Favourites" -> "Tap the star on a channel to save it here."
                                    "History" -> "Channels you play will appear here for quick access."
                                    else -> "Try another search or category."
                                }
                            )
                        }
                    } else {
                        items(visible, key = { it.name }) { channel ->
                            ChannelCard(
                                channel = channel,
                                wide = wide,
                                favourite = favourites.contains(channel.name),
                                onFavourite = {
                                    favourites = if (favourites.contains(channel.name))
                                        favourites - channel.name else favourites + channel.name
                                },
                                onPlay = {
                                    if (parentalEnabled && channel.category in restrictedCategories && parentalPinHash.isNotBlank()) {
                                        pendingChannel = channel
                                        pinEntry = ""
                                        pinError = ""
                                        showPinPrompt = true
                                    } else openChannel(channel)
                                }
                            )
                        }
                    }
                    item {
                        StatusNote("Channel availability can vary by broadcaster and region. Favourites and viewing history are saved on this device.")
                    }
                    item {
                        Text(
                            "JJTV  •  YOUR WORLD. ONE SCREEN.  •  BETA",
                            color = Muted.copy(alpha = .75f), fontSize = 10.sp,
                            letterSpacing = 1.sp, modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            BottomDock(selected = selected, wide = wide, onSelect = { tab ->
                when (tab) {
                    "Home" -> { selected = "Home"; category = "All"; query = "" }
                    "History" -> { selected = "History"; category = "All"; query = "" }
                    "Favourites" -> { selected = "Favourites"; category = "All"; query = "" }
                    "Library" -> { selected = "Library"; category = "All"; query = "" }
                    "Profile" -> showProfiles = true
                }
            })
        }
        if (showChannelManager) {
            ChannelManagerDialog(
                channels = channels,
                onDismiss = { showChannelManager = false },
                onSave = { updated -> channels = updated },
                onDelete = { name ->
                    channels = channels.filterNot { it.name == name }
                    favourites = favourites - name
                    recentNames = recentNames.filterNot { it == name }
                    if (activeChannel?.name == name) activeChannel = null
                }
            )
        }
        if (showParentalSettings) {
            ParentalControlsDialog(
                enabled = parentalEnabled,
                pinConfigured = parentalPinHash.isNotBlank(),
                restricted = restrictedCategories,
                onEnabled = { if (parentalPinHash.isNotBlank()) parentalEnabled = it },
                onRestricted = { restrictedCategories = it },
                onSetPin = { parentalPinHash = sha256Pin(it) },
                onDismiss = { showParentalSettings = false }
            )
        }
        if (showPinPrompt) {
            PinVerificationDialog(
                value = pinEntry,
                error = pinError,
                onValue = { pinEntry = it; pinError = "" },
                onDismiss = { showPinPrompt = false; pendingChannel = null },
                onVerify = {
                    if (sha256Pin(pinEntry) == parentalPinHash && pinEntry.isNotBlank()) {
                        val channel = pendingChannel
                        showPinPrompt = false
                        pendingChannel = null
                        pinEntry = ""
                        if (channel != null) openChannel(channel)
                    } else pinError = "Incorrect PIN. Try again."
                }
            )
        }
        if (showProfiles) {
            ProfileManagerDialog(profiles, selectedProfile,
                onSelect = { selectedProfile = it },
                onUpdate = { profiles = it },
                onDismiss = { showProfiles = false })
        }
        if (showGuide) {
            ProgrammeGuideDialog(
                channels = channels,
                programmes = programmes,
                onSave = { programmes = it },
                onDismiss = { showGuide = false }
            )
        }
        if (showAnalytics) {
            AlertDialog(onDismissRequest = { showAnalytics = false }, containerColor = Panel,
                titleContentColor = Gold, textContentColor = White,
                title = { Text("DEVICE ANALYTICS") },
                text = { Text("Channel opens on this device: $playCount\\nSaved channels: ${channels.size}\\nProfiles: ${profiles.size}\\nFavourites: ${favourites.size}", color = White) },
                confirmButton = { TextButton(onClick = { showAnalytics = false }) { Text("DONE", color = Gold) } })
        }
        if (showAppSettings) {
            AppSettingsDialog(
                autoplay = autoplay,
                hints = showPlaybackHints,
                onAutoplay = { autoplay = it },
                onHints = { showPlaybackHints = it },
                quality = playbackQuality,
                onQuality = { playbackQuality = it },
                onDismiss = { showAppSettings = false }
            )
        }
        if (menuDialog != null) {
            AlertDialog(
                onDismissRequest = { menuDialog = null },
                containerColor = Panel,
                titleContentColor = Gold,
                textContentColor = White,
                title = { Text(menuDialog ?: "JJTV") },
                text = {
                    Text(when (menuDialog) {
                        "Channel settings" -> "Open channel manager to add, edit or remove channel entries and configure authorised HTTP(S) streams."
                        "App settings" -> "Open app settings to configure playback preferences."
                        "Programme guide" -> "Browse programme schedules and channel information when guide data is available."
                        else -> "JJTV support and app information."
                    })
                },
                confirmButton = {
                    TextButton(onClick = { menuDialog = null }) {
                        Text("GOT IT", color = Gold, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    }
}

@Composable
private fun Header(wide: Boolean, onMenuAction: (String) -> Unit, onSearch: () -> Unit, onNotifications: () -> Unit) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (wide) 34.dp else 22.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box {
                Surface(
                    color = PanelLight,
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier.size(if (wide) 48.dp else 42.dp)
                        .clickable { menuExpanded = true }.focusable()
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("☰", color = White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    }
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(Panel)
                ) {
                    Text("JJTV MENU", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black,
                        letterSpacing = 1.5.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                    listOf("All channels", "News", "Sports Centre", "Entertainment", "Movies", "Favourites",
                        "Channel settings", "App settings", "Profiles", "Programme guide", "Parental controls", "Help & about").forEach { item ->
                        DropdownMenuItem(
                            text = { Text(item, color = White, fontSize = 14.sp) },
                            onClick = { menuExpanded = false; onMenuAction(item) }
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("JJTV", color = Gold, fontSize = if (wide) 36.sp else 30.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp)
                Text("2.0", color = GoldDeep, fontSize = if (wide) 20.sp else 17.sp, fontWeight = FontWeight.Bold)
                Surface(color = Color.Transparent, contentColor = Gold, shape = RoundedCornerShape(7.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Gold)) {
                    Text("PREMIUM", modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp), fontSize = 8.sp, letterSpacing = .5.sp, fontWeight = FontWeight.Black)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            Text("⌕", color = White, fontSize = 27.sp, modifier = Modifier.clickable { onSearch() }.focusable())
            Text("🔔", color = Gold, fontSize = 18.sp, modifier = Modifier.clickable { onNotifications() }.focusable())
        }
    }
}

@Composable
private fun BottomDock(selected: String, wide: Boolean, onSelect: (String) -> Unit) {
    val tabs = listOf("Home", "History", "Favourites", "Library", "Profile")
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF02060D))
            .padding(horizontal = if (wide) 28.dp else 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { tab ->
            val active = when (tab) {
                "Home" -> selected == "Home"
                "History" -> selected == "History"
                "Favourites" -> selected == "Favourites"
                "Library" -> selected == "Library"
                else -> false
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(tab) }.focusable()
                    .background(if (active) Gold.copy(alpha = .13f) else Color.Transparent)
                    .padding(horizontal = if (wide) 18.dp else 10.dp, vertical = 5.dp)
            ) {
                Text(when (tab) {
                    "Home" -> "⌂"
                    "History" -> "◷"
                    "Favourites" -> "♡"
                    "Library" -> "▣"
                    else -> "♙"
                }, color = if (active) Gold else White, fontSize = 22.sp)
                Text(tab, color = if (active) Gold else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun NavigationBar(selected: String, onSelect: (String) -> Unit, wide: Boolean) {
    val tabs = listOf("Live TV", "Movies", "Sports", "News")
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = if (wide) 26.dp else 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(tabs) { tab ->
            val active = selected == tab
            Surface(
                color = if (active) Gold else Panel.copy(alpha = .42f),
                contentColor = if (active) Blue else White,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.clip(RoundedCornerShape(16.dp))
                    .clickable { onSelect(tab) }.focusable()
            ) {
                Text(
                    text = when (tab) {
                        "Live TV" -> "Live TV"
                        "Movies" -> "Movies"
                        "Sports" -> "Sports"
                        "News" -> "News"
                        else -> tab
                    },
                    modifier = Modifier.padding(horizontal = if (wide) 20.dp else 15.dp, vertical = if (wide) 15.dp else 13.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontSize = if (wide) 14.sp else 12.sp, fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun HeroBanner(wide: Boolean, onWatch: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(if (wide) 270.dp else 220.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF31445A), Color(0xFF172B43), Color(0xFF080F1C))))
            .padding(if (wide) 28.dp else 22.dp)
    ) {
        Column(
            Modifier.align(Alignment.CenterStart).fillMaxWidth(.88f),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Surface(color = Gold.copy(alpha = .18f), shape = RoundedCornerShape(50)) {
                Text("✦  THE JJTV EXPERIENCE", color = Gold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            Text("Your world.\nOne screen.", color = White, fontSize = if (wide) 38.sp else 31.sp, lineHeight = if (wide) 43.sp else 36.sp, fontWeight = FontWeight.Black)
            Text("Live television, entertainment and more — together.", color = Muted, fontSize = if (wide) 14.sp else 12.sp)
            Surface(
                color = Gold, contentColor = Blue, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.padding(top = 5.dp).clickable { onWatch() }.focusable()
            ) {
                Text("EXPLORE LIVE TV   ›", modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp), fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = .5.sp)
            }
        }
        Text("JJ", color = Gold.copy(alpha = .08f), fontSize = if (wide) 150.sp else 120.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun SearchBox(query: String, onQuery: (String) -> Unit, onVoice: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
            .background(Panel).padding(horizontal = 15.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("⌕", color = Gold, fontSize = 23.sp, modifier = Modifier.padding(end = 10.dp))
        BasicTextField(
            value = query, onValueChange = onQuery,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = White, fontSize = 14.sp),
            decorationBox = { inner ->
                if (query.isEmpty()) Text("Search channels and categories", color = Muted, fontSize = 13.sp)
                inner()
            }
        )
        Text("🎙", color = Gold, fontSize = 18.sp, modifier = Modifier.clickable { onVoice() }.focusable().padding(horizontal = 8.dp))
        if (query.isNotEmpty()) {
            Text("CLEAR", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onQuery("") })
        }
    }
}

@Composable
private fun HomePlayerPreview(wide: Boolean, channelName: String, onSelect: () -> Unit, onMini: () -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(if (wide) 290.dp else 190.dp).clip(RoundedCornerShape(16.dp))
        .background(Brush.verticalGradient(listOf(Color(0xFF18395B), Color(0xFF071522), Color(0xFF02060C))))) {
        Text("LIVE", color = White, fontSize = 10.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(7.dp))
                .background(Color(0xFFE51B32)).padding(horizontal = 10.dp, vertical = 5.dp))
        Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Mini", color = White, fontSize = 11.sp, modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(Color(0xCC05080D)).clickable { onMini() }.padding(horizontal = 11.dp, vertical = 7.dp))
            Text("✕ Close", color = White, fontSize = 11.sp, modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(Color(0xCC05080D)).clickable { onClose() }.padding(horizontal = 11.dp, vertical = 7.dp))
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("▶", color = Gold, fontSize = 35.sp, fontWeight = FontWeight.Black)
            Text(channelName, color = White, fontSize = 13.sp, fontWeight = FontWeight.Black)
            Text("LIVE SPORTS • SELECT TO WATCH", color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable { onSelect() }.padding(horizontal = 12.dp, vertical = 7.dp))
        }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Ⅱ", color = White, fontSize = 20.sp)
            Text("◖))", color = White, fontSize = 17.sp)
            Text("⛶", color = White, fontSize = 20.sp)
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp).height(3.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = .4f))) {
            Box(Modifier.fillMaxWidth(.46f).fillMaxHeight().background(Color(0xFFE53935)))
        }
    }
}

@Composable
private fun SportsLeagueTile(name: String, mark: String, modifier: Modifier, wide: Boolean, onClick: () -> Unit) {
    Column(modifier.height(if (wide) 160.dp else 112.dp).clip(RoundedCornerShape(14.dp))
        .background(Brush.verticalGradient(listOf(Color(0xFF152F55), Color(0xFF050B15))))
        .clickable { onClick() }.focusable().padding(7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(mark, color = Gold, fontSize = if (wide) 38.sp else 29.sp, fontWeight = FontWeight.Black)
        Text(name, color = White, fontSize = if (wide) 13.sp else 10.sp, fontWeight = FontWeight.Bold, maxLines = 2)
    }
}

@Composable
private fun SectionHeading(kicker: String, title: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(kicker, color = Gold, fontSize = 9.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
        Text(title, color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ContinueWatching(channels: List<Channel>, wide: Boolean, onOpen: (Channel) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(channels, key = { it.name }) { channel ->
            Column(
                Modifier.width(if (wide) 230.dp else 190.dp).clip(RoundedCornerShape(17.dp))
                    .background(Panel).clickable { onOpen(channel) }.focusable()
            ) {
                Box(
                    Modifier.fillMaxWidth().height(if (wide) 104.dp else 88.dp)
                        .background(Brush.linearGradient(listOf(PanelLight, Color(0xFF15528A)))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("▶", color = Gold, fontSize = 29.sp)
                }
                Text(channel.name, color = White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, top = 10.dp))
                Text("${countryFlag(channel.country)}  ${channel.country ?: "International"}", color = Muted, fontSize = 10.sp,
                    modifier = Modifier.padding(start = 12.dp, bottom = 12.dp))
            }
        }
    }
}

@Composable
private fun CategoryRow(categories: List<String>, category: String, wide: Boolean, onSelect: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        items(categories) { item ->
            val active = category == item
            Surface(
                color = if (active) Gold else Panel,
                contentColor = if (active) Blue else Muted,
                shape = RoundedCornerShape(13.dp),
                modifier = Modifier.clickable { onSelect(item) }.focusable()
            ) {
                Text(item, modifier = Modifier.padding(horizontal = if (wide) 20.dp else 15.dp, vertical = 11.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PremiumChannelTile(channel: Channel, modifier: Modifier, wide: Boolean, onPlay: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(17.dp))
            .background(Brush.linearGradient(listOf(PanelLight, Blue, Color(0xFF020914))))
            .clickable { onPlay() }.focusable()
            .padding(if (wide) 13.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.12f)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(BlueTop, Color(0xFF020914)))),
            contentAlignment = Alignment.Center
        ) {
            Text("▶", color = Gold, fontSize = 27.sp, fontWeight = FontWeight.Black)
            if (isPlayableHttpUrl(channel.logoUrl)) {
                AsyncImage(
                    model = channel.logoUrl,
                    contentDescription = "${channel.name} logo",
                    modifier = Modifier.fillMaxSize().padding(9.dp),
                    contentScale = ContentScale.Fit
                )
            }
            Surface(
                modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp),
                color = Gold, shape = RoundedCornerShape(5.dp)
            ) {
                Text("HD", color = Color(0xFF080B12), fontSize = 9.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
            }
        }
        Text(channel.name, color = White, fontSize = if (wide) 13.sp else 10.sp,
            fontWeight = FontWeight.Bold, maxLines = 2, minLines = 2, lineHeight = 13.sp)
        Text("${countryFlag(channel.country)}  ${channel.country ?: channel.category}",
            color = Muted, fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun ChannelCard(
    channel: Channel,
    wide: Boolean,
    favourite: Boolean,
    onFavourite: () -> Unit,
    onPlay: () -> Unit
) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(PanelLight.copy(alpha = .96f), Panel, Color(0xFF08244A))))
            .clickable { onPlay() }.focusable()
            .padding(if (wide) 20.dp else 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(if (wide) 76.dp else 66.dp).clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF34465A), Color(0xFF17283D)))),
            contentAlignment = Alignment.Center
        ) {
            Text("▶", color = Gold, fontSize = 25.sp)
            if (isPlayableHttpUrl(channel.logoUrl)) {
                AsyncImage(model = channel.logoUrl, contentDescription = "${channel.name} logo",
                    modifier = Modifier.fillMaxSize().padding(5.dp).clip(RoundedCornerShape(13.dp)), contentScale = ContentScale.Fit)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(channel.name, color = White, fontSize = if (wide) 18.sp else 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(countryFlag(channel.country), fontSize = 16.sp)
                Text(channel.country?.takeIf { it.isNotBlank() } ?: "International", color = Muted, fontSize = 11.sp, maxLines = 1)
                channel.quality?.takeIf { it.isNotBlank() }?.let { quality ->
                    Surface(color = Gold.copy(alpha = .14f), shape = RoundedCornerShape(6.dp)) {
                        Text(quality.uppercase(), color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                    }
                }
            }
            Text(channel.category.uppercase(), color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            if (channel.name.contains("beIN", ignoreCase = true) && channel.name.contains("Sports", ignoreCase = true)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("US CONNECT ↗", color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://connect.beinsports.com/us/")))
                        }.focusable().padding(vertical = 5.dp))
                    Text("CANADA CONNECT ↗", color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://connect.beinsports.com/ca/")))
                        }.focusable().padding(vertical = 5.dp))
                    Text("XTRA ↗", color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.beinsportsxtra.com/en/beinsportsxtra")))
                        }.focusable().padding(vertical = 5.dp))
                }
            }
        }
        Text(if (favourite) "★" else "☆", color = Gold, fontSize = 25.sp,
            modifier = Modifier.clickable { onFavourite() }.focusable().padding(5.dp))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun PlayerPlaceholder(channel: Channel, wide: Boolean, autoplay: Boolean, showHints: Boolean, quality: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val streamCandidates = remember(channel) {
        (listOfNotNull(channel.streamUrl?.takeIf { isPlayableHttpUrl(it) }) + channel.alternateStreamUrls)
            .filter { isPlayableHttpUrl(it) }.distinct()
    }
    var failoverIndex by remember(channel) { mutableIntStateOf(0) }
    var currentStreamUrl by remember(channel) { mutableStateOf(streamCandidates.firstOrNull()) }
    val streamUrl = currentStreamUrl
    val recoveryScope = rememberCoroutineScope()
    var compact by remember { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf(false) }
    var manualLandscape by remember { mutableStateOf<Boolean?>(null) }
    var rotationLocked by remember { mutableStateOf(false) }
    val activity = remember(context) { context.findActivity() }
    val isTelevision = remember(context) {
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    }
    val currentOrientation = androidx.compose.ui.platform.LocalConfiguration.current.orientation
    var showSettings by remember { mutableStateOf(false) }

    // Keep the player composable alive while the activity changes orientation.
    // Only the activity's requested orientation changes; the ExoPlayer instance is not recreated.
    LaunchedEffect(fullScreen, manualLandscape, rotationLocked, isTelevision) {
        if (!isTelevision && activity != null) {
            activity.requestedOrientation = when {
                rotationLocked -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
                manualLandscape != null -> if (manualLandscape == true)
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                fullScreen -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }
    DisposableEffect(activity, isTelevision) {
        val previousOrientation = activity?.requestedOrientation
        onDispose {
            if (!isTelevision && activity != null && previousOrientation != null) {
                activity.requestedOrientation = previousOrientation
            }
        }
    }
    var volume by remember { mutableFloatStateOf(1f) }
    var playbackError by remember(streamUrl) { mutableStateOf<String?>(null) }
    var trackStatus by remember(streamUrl) { mutableStateOf("Checking audio and video tracks…") }
    var retryAttempt by remember(streamUrl) { mutableIntStateOf(0) }
    var isRecovering by remember(streamUrl) { mutableStateOf(false) }
    var selectedQuality by remember(quality) { mutableStateOf(quality) }
    var pipPlayerView by remember { mutableStateOf<PlayerView?>(null) }
    val maxAutomaticRetries = 3

    val httpDataSourceFactory = remember(context.applicationContext) {
        DefaultHttpDataSource.Factory()
            .setUserAgent("JJTV-Android/1.2 (Media3)")
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
            .setAllowCrossProtocolRedirects(true)
    }
    val defaultMediaSourceFactory = remember(context.applicationContext, httpDataSourceFactory) {
        DefaultMediaSourceFactory(context.applicationContext)
            .setDataSourceFactory(httpDataSourceFactory)
    }
    val player = remember(streamUrl, defaultMediaSourceFactory) {
        if (streamUrl == null) null else try {
            ExoPlayer.Builder(context.applicationContext)
                .setMediaSourceFactory(defaultMediaSourceFactory)
                .setHandleAudioBecomingNoisy(true)
                .build()
        } catch (error: Throwable) {
            playbackError = "Player initialisation failed: ${error.javaClass.simpleName}: ${error.message.orEmpty()}"
            null
        }
    }

    // Keep the display awake only while the selected broadcast is actively playing.
    DisposableEffect(player) {
        val activity = context.findActivity()
        if (player == null || activity == null) return@DisposableEffect onDispose { }
        val window = activity.window
        fun syncKeepScreenOn() {
            if (player.isPlaying) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncKeepScreenOn()
            }
            override fun onPlaybackStateChanged(state: Int) {
                syncKeepScreenOn()
            }
        }
        player.addListener(listener)
        syncKeepScreenOn()
        onDispose {
            player.removeListener(listener)
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun buildPlayerPipParams(): android.app.PictureInPictureParams {
        val builder = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
        val visibleVideoRect = android.graphics.Rect()
        pipPlayerView?.let { view ->
            if (view.isAttachedToWindow && view.getGlobalVisibleRect(visibleVideoRect)) {
                builder.setSourceRectHint(visibleVideoRect)
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(player?.isPlaying == true)
        }
        return builder.build()
    }

    fun enterPlayerPictureInPicture() {
        if (activity == null || player == null) {
            playbackError = "PiP needs an active video player."
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                activity.enterPictureInPictureMode(buildPlayerPipParams())
            } catch (error: Exception) {
                playbackError = "Picture-in-Picture unavailable: ${error.message.orEmpty()}"
            }
        } else {
            playbackError = "Picture-in-Picture requires Android 8.0 or later."
        }
    }

    // Keep PiP parameters registered with the activity while the live player is active.
    // Android 12+ uses these parameters for automatic PiP when the user leaves the app.
    DisposableEffect(activity, player) {
        if (activity == null || player == null ||
            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) {
            return@DisposableEffect onDispose { }
        }
        fun updatePictureInPictureParams() {
            try {
                activity.setPictureInPictureParams(buildPlayerPipParams())
            } catch (_: Exception) {
                // Explicit PiP entry below still reports actionable errors to the UI.
            }
        }
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePictureInPictureParams()
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                updatePictureInPictureParams()
            }
        }
        player.addListener(listener)
        updatePictureInPictureParams()
        onDispose {
            player.removeListener(listener)
        }
    }

    fun retryCurrentStream(resetAttempts: Boolean = false) {
        if (player == null || streamUrl == null) return
        if (resetAttempts) retryAttempt = 0
        isRecovering = true
        playbackError = "Reconnecting to live broadcast…"
        recoveryScope.launch {
            try {
                player.seekToDefaultPosition()
                player.prepare()
                player.playWhenReady = true
            } catch (error: Throwable) {
                isRecovering = false
                playbackError = "Retry failed: ${error.javaClass.simpleName}: ${error.message.orEmpty()}"
            }
        }
    }

    fun applyQuality(value: String) {
        if (player == null) return
        selectedQuality = value
        val parameters = player.trackSelectionParameters.buildUpon()
        when (value) {
            "Data saver" -> parameters.setMaxVideoSize(854, 480).setMaxVideoBitrate(1_000_000)
            "High quality" -> parameters.setMaxVideoSize(1920, 1080)
            else -> parameters.clearVideoSizeConstraints().clearViewportSizeConstraints()
        }
        player.trackSelectionParameters = parameters.build()
    }

    fun openTrackDialog(trackType: Int, title: String) {
        if (player == null) return
        try {
            TrackSelectionDialogBuilder(context, title, player, trackType)
                .setShowDisableOption(true)
                .build()
                .show()
        } catch (error: Exception) {
            playbackError = "$title settings unavailable: ${error.message.orEmpty()}"
        }
    }

    DisposableEffect(player, streamUrl) {
        if (player == null) return@DisposableEffect onDispose { }
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                playbackError = "${error.errorCodeName}: ${error.message.orEmpty()}"
                if (retryAttempt < maxAutomaticRetries) {
                    retryAttempt += 1
                    val attempt = retryAttempt
                    isRecovering = true
                    playbackError = if (error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        "Live stream expired. Rejoining live broadcast… ($attempt/$maxAutomaticRetries)"
                    } else {
                        "Stream interrupted. Reconnecting… ($attempt/$maxAutomaticRetries)"
                    }
                    recoveryScope.launch {
                        if (error.errorCode != androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                            delay((attempt * 1500L).coerceAtMost(4500L))
                        }
                        try {
                            player.seekToDefaultPosition()
                            player.prepare()
                            player.playWhenReady = true
                        } catch (retryError: Throwable) {
                            isRecovering = false
                            playbackError = "Reconnect failed: ${retryError.javaClass.simpleName}: ${retryError.message.orEmpty()}"
                        }
                    }
                } else if (failoverIndex + 1 < streamCandidates.size) {
                    failoverIndex += 1
                    retryAttempt = 0
                    isRecovering = true
                    playbackError = "Primary feed failed. Switching to backup ${failoverIndex + 1}/${streamCandidates.size - 1}…"
                    currentStreamUrl = streamCandidates[failoverIndex]
                } else {
                    isRecovering = false
                    playbackError = "${error.errorCodeName}: ${error.message.orEmpty()} • ${streamCandidates.size} feed(s) tried"
                }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                val hasVideo = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
                val hasAudio = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }
                val selectedVideo = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
                val selectedAudio = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                trackStatus = when {
                    selectedVideo && selectedAudio -> "Audio + video tracks detected"
                    selectedAudio && !selectedVideo -> "Audio is available, but no playable video track is selected"
                    selectedVideo && !selectedAudio -> "Video track detected; audio track is missing"
                    hasVideo && hasAudio -> "Audio/video tracks available; waiting for selection"
                    else -> "Waiting for audio/video tracks…"
                }
                // Do not treat an empty, not-yet-populated track list as an audio-only feed.
                // A real audio-only stream must expose an audio track and no video track.
                if (player.playbackState == androidx.media3.common.Player.STATE_READY && hasAudio && !hasVideo) {
                    player.pause()
                    if (failoverIndex + 1 < streamCandidates.size) {
                        failoverIndex += 1
                        retryAttempt = 0
                        isRecovering = true
                        playbackError = "Audio-only feed. Switching to video backup ${failoverIndex + 1}/${streamCandidates.size - 1}…"
                        currentStreamUrl = streamCandidates[failoverIndex]
                    } else {
                        isRecovering = false
                        playbackError = "Audio track found but no video track. ${streamCandidates.size} configured feed(s) tried."
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == androidx.media3.common.Player.STATE_READY) {
                    val readyTracks = player.currentTracks.groups
                    val readyHasVideo = readyTracks.any { it.type == C.TRACK_TYPE_VIDEO }
                    val readyHasAudio = readyTracks.any { it.type == C.TRACK_TYPE_AUDIO }
                    retryAttempt = 0
                    isRecovering = false
                    if (readyHasVideo) {
                        playbackError = null
                    } else if (readyHasAudio) {
                        // Some sources publish track groups only when STATE_READY is reached.
                        // Re-check here so audio-only feeds cannot remain stuck with sound/no picture.
                        player.pause()
                        if (failoverIndex + 1 < streamCandidates.size) {
                            failoverIndex += 1
                            retryAttempt = 0
                            isRecovering = true
                            playbackError = "Audio-only feed confirmed. Switching to video backup ${failoverIndex + 1}/${streamCandidates.size - 1}…"
                            currentStreamUrl = streamCandidates[failoverIndex]
                        } else {
                            playbackError = "Audio track found but no video track. ${streamCandidates.size} configured feed(s) tried."
                        }
                    } else {
                        trackStatus = "No audio/video tracks reported by this source yet."
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player, streamUrl, quality, autoplay) {
        if (player != null && streamUrl != null) {
            try {
                applyQuality(quality)
                val parsedPath = try { java.net.URI(streamUrl).path.orEmpty().lowercase() } catch (_: Exception) { "" }
                val mediaItem = MediaItem.Builder()
                    .setUri(streamUrl)
                    .apply {
                        if (parsedPath.endsWith(".m3u8")) setMimeType(MimeTypes.APPLICATION_M3U8)
                    }
                    .build()
                if (parsedPath.endsWith(".m3u8")) {
                    // Some broadcasters publish incomplete HLS master-playlist codec metadata.
                    // Disabling chunkless preparation lets Media3 inspect the media segments.
                    val hlsSource = HlsMediaSource.Factory(httpDataSourceFactory)
                        .setAllowChunklessPreparation(false)
                        .createMediaSource(mediaItem)
                    player.setMediaSource(hlsSource)
                } else {
                    player.setMediaItem(mediaItem)
                }
                player.prepare()
                player.playWhenReady = autoplay

                // Detect a live HLS feed that silently remains in BUFFERING after it has played.
                // Startup buffering is intentionally excluded; recovery is bounded per channel.
                var hasPlayedOnce = false
                var bufferingSinceMs = 0L
                var stallRecoveryCount = 0
                var stallFailureReported = false
                while (true) {
                    delay(1_000L)
                    if (player.isPlaying) hasPlayedOnce = true
                    val nowMs = android.os.SystemClock.elapsedRealtime()
                    val isBufferingLive = hasPlayedOnce &&
                        player.playWhenReady &&
                        player.playbackState == androidx.media3.common.Player.STATE_BUFFERING
                    if (!isBufferingLive) {
                        bufferingSinceMs = 0L
                        stallFailureReported = false
                        continue
                    }
                    if (bufferingSinceMs == 0L) bufferingSinceMs = nowMs
                    if (nowMs - bufferingSinceMs < 15_000L || isRecovering) continue

                    if (stallRecoveryCount < 2) {
                        stallRecoveryCount += 1
                        isRecovering = true
                        playbackError = "Live broadcast stalled. Rejoining the live edge… ($stallRecoveryCount/2)"
                        bufferingSinceMs = 0L
                        try {
                            player.seekToDefaultPosition()
                            player.prepare()
                            player.playWhenReady = true
                        } catch (recoveryError: Throwable) {
                            isRecovering = false
                            playbackError = "Live recovery failed: ${recoveryError.javaClass.simpleName}: ${recoveryError.message.orEmpty()}"
                        }
                    } else if (!stallFailureReported) {
                        stallFailureReported = true
                        isRecovering = false
                        playbackError = "This channel remained stalled after 2 recovery attempts. Try again or check the source feed."
                    }
                }
            } catch (error: Throwable) {
                playbackError = "Unable to start stream: ${error.javaClass.simpleName}: ${error.message.orEmpty()}"
            }
        }
    }

    @Composable
    fun VideoSurface(modifier: Modifier) {
        if (player == null) {
            Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
                Text("STREAM NOT CONFIGURED", color = Gold, fontWeight = FontWeight.Bold)
            }
        } else {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        this.player = player
                        useController = true
                        controllerAutoShow = true
                        controllerHideOnTouch = true
                        setShowSubtitleButton(true)
                        pipPlayerView = this
                    }
                },
                update = { view ->
                    if (view.player !== player) view.player = player
                    pipPlayerView = view
                },
                onRelease = { view ->
                    if (pipPlayerView === view) pipPlayerView = null
                    view.player = null
                },
                modifier = modifier
            )
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = if (wide) 34.dp else 20.dp)
            .padding(top = 8.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("NOW PLAYING", color = Gold, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.6.sp)
                Text(channel.name, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (compact) "EXPAND" else "MINI", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { compact = !compact }.focusable().padding(8.dp))
                Text("FULL", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { fullScreen = true }.focusable().padding(8.dp))
                Text("PiP", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable {
                        enterPlayerPictureInPicture()
                    }.focusable().padding(8.dp))
                Text("CLOSE ✕", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { onBack() }.focusable().padding(8.dp))
            }
        }
        if (!fullScreen) {
            VideoSurface(Modifier.fillMaxWidth().height(if (compact) 64.dp else if (wide) 250.dp else 190.dp)
                .clip(RoundedCornerShape(18.dp)))
            if (player != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (player.isPlaying) "PAUSE" else "PLAY", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { if (player.isPlaying) player.pause() else player.play() }.padding(6.dp))
                    Text("VOL", color = Muted, fontSize = 10.sp)
                    Slider(value = volume, onValueChange = { volume = it; player.volume = it },
                        modifier = Modifier.weight(1f), valueRange = 0f..1f)
                    Text("SETTINGS", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { showSettings = true }.padding(6.dp))
                }
            }
        }
        if (player != null && showHints && !fullScreen) {
            Text(trackStatus, color = if (trackStatus.contains("no playable video", true) || trackStatus.contains("missing", true)) Gold else Muted, fontSize = 10.sp)
        }
        if (isRecovering && showHints) {
            Text("JJTV is trying to restore the live broadcast. Your selected channel will not be changed.", color = Gold, fontSize = 11.sp)
        }
        if (playbackError != null && showHints && !isRecovering) {
            Text("Playback issue: $playbackError", color = Color(0xFFFFB4A9), fontSize = 11.sp)
            if (player != null && streamUrl != null) {
                TextButton(onClick = { retryCurrentStream(resetAttempts = true) }) {
                    Text("RETRY THIS CHANNEL", color = Gold, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (fullScreen && player != null) {
        Dialog(onDismissRequest = { fullScreen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                VideoSurface(Modifier.fillMaxSize())
                Row(Modifier.align(Alignment.TopEnd).padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!isTelevision) {
                        Text(
                            if (currentOrientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) "ROTATE ↻" else "ROTATE ↻",
                            color = Gold, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                manualLandscape = currentOrientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
                            }.padding(8.dp)
                        )
                        Text(
                            if (rotationLocked) "UNLOCK 🔒" else "LOCK 🔓",
                            color = Gold, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { rotationLocked = !rotationLocked }.padding(8.dp)
                        )
                    }
                    Text("SETTINGS", color = Gold, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { showSettings = true }.padding(8.dp))
                    Text("EXIT FULL SCREEN ✕", color = Gold, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { fullScreen = false; manualLandscape = null; rotationLocked = false }.padding(8.dp))
                }
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .65f)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (player.isPlaying) "PAUSE" else "PLAY", color = Gold, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { if (player.isPlaying) player.pause() else player.play() }.padding(8.dp))
                    Text("VOL", color = White, fontSize = 11.sp)
                    Slider(value = volume, onValueChange = { volume = it; player.volume = it }, modifier = Modifier.weight(1f))
                    Text("PiP", color = Gold, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            enterPlayerPictureInPicture()
                            fullScreen = false
                        }.padding(8.dp))
                }
            }
        }
    }

    if (showSettings && player != null) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            containerColor = Panel,
            title = { Text("PLAYER SETTINGS", color = Gold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Video quality", color = White, fontWeight = FontWeight.Bold)
                    listOf("Auto", "Data saver", "High quality").forEach { option ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = selectedQuality == option, onClick = { applyQuality(option) })
                            Text(option, color = White, modifier = Modifier.clickable { applyQuality(option) })
                        }
                    }
                    TextButton(onClick = { showSettings = false; openTrackDialog(C.TRACK_TYPE_AUDIO, "Audio tracks") }) {
                        Text("AUDIO TRACKS", color = Gold)
                    }
                    TextButton(onClick = { showSettings = false; openTrackDialog(C.TRACK_TYPE_TEXT, "Subtitles") }) {
                        Text("SUBTITLES", color = Gold)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("DONE", color = Gold) } }
        )
    }
}

@Composable
private fun EmptyState(title: String, message: String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("✦", color = Gold, fontSize = 28.sp)
        Text(title, color = White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(message, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun StatusNote(message: String) {
    Text(message, color = Muted, fontSize = 11.sp, lineHeight = 17.sp, modifier = Modifier.fillMaxWidth().background(Panel.copy(alpha = .7f), RoundedCornerShape(12.dp)).padding(13.dp))
}


@Composable
private fun ChannelManagerDialog(
    channels: List<Channel>,
    onDismiss: () -> Unit,
    onSave: (List<Channel>) -> Unit,
    onDelete: (String) -> Unit
) {
    var editing by remember { mutableStateOf<Channel?>(null) }
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("News") }
    var url by remember { mutableStateOf("") }
    var logoUrl by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("") }
    var sourceName by remember { mutableStateOf("") }
    var sourceUrl by remember { mutableStateOf("") }
    var quality by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val categories = listOf("News", "Sports", "Football", "Entertainment", "Movies", "Music", "Kids", "Documentary", "Other")
    fun beginEdit(channel: Channel?) {
        editing = channel
        name = channel?.name.orEmpty()
        category = channel?.category ?: "News"
        url = channel?.streamUrl.orEmpty()
        logoUrl = channel?.logoUrl.orEmpty()
        country = channel?.country.orEmpty()
        sourceName = channel?.sourceName.orEmpty()
        sourceUrl = channel?.sourceUrl.orEmpty()
        quality = channel?.quality.orEmpty()
        error = ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        titleContentColor = Gold,
        textContentColor = White,
        title = { Text(if (editing == null) "CHANNEL MANAGER" else "EDIT CHANNEL") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (editing == null) {
                    Text("Manage your local channel catalogue", color = Muted, fontSize = 12.sp)
                    if (channels.isEmpty()) Text("No channels added yet.", color = Muted)
                    channels.take(35).forEach { channel ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(channel.name, color = White, fontWeight = FontWeight.Bold)
                                Text("${channel.category} • ${if (channel.streamUrl.isNullOrBlank()) "No stream URL" else "Stream configured"}",
                                    color = Muted, fontSize = 10.sp)
                            }
                            TextButton(onClick = { beginEdit(channel) }) { Text("EDIT", color = Gold) }
                            TextButton(onClick = { onDelete(channel.name) }) { Text("DELETE", color = Color(0xFFFF7777)) }
                        }
                        HorizontalDivider(color = Muted.copy(alpha = .2f))
                    }
                    if (channels.size > 35) {
                        Text("Showing the first 35 of ${channels.size} channels to keep settings responsive. Use search in Live TV to find channels; editing any item here remains available.", color = Muted, fontSize = 10.sp)
                    }
                    Button(onClick = { beginEdit(null) }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Blue)) {
                        Text("＋ ADD CHANNEL")
                    }
                } else {
                    OutlinedTextField(value = name, onValueChange = { name = it; error = "" },
                        label = { Text("Channel name") }, singleLine = true)
                    Text("Category", color = Muted, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        categories.take(4).forEach { item ->
                            FilterChip(selected = category == item, onClick = { category = item },
                                label = { Text(item, fontSize = 10.sp) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        categories.drop(4).forEach { item ->
                            FilterChip(selected = category == item, onClick = { category = item },
                                label = { Text(item, fontSize = 10.sp) })
                        }
                    }
                    OutlinedTextField(value = url, onValueChange = { url = it.trim(); error = "" }, label = { Text("Authorised HTTP(S) stream URL") }, singleLine = true)
                    OutlinedTextField(value = logoUrl, onValueChange = { logoUrl = it.trim(); error = "" }, label = { Text("Official broadcaster logo URL (HTTPS)") }, singleLine = true)
                    OutlinedTextField(value = country, onValueChange = { country = it; error = "" }, label = { Text("Country / region") }, singleLine = true)
                    OutlinedTextField(value = sourceName, onValueChange = { sourceName = it; error = "" }, label = { Text("Official source / broadcaster name") }, singleLine = true)
                    OutlinedTextField(value = sourceUrl, onValueChange = { sourceUrl = it.trim(); error = "" }, label = { Text("Official source information URL (HTTPS)") }, singleLine = true)
                    OutlinedTextField(value = quality, onValueChange = { quality = it; error = "" }, label = { Text("Verified stream quality (e.g. HD)") }, singleLine = true)
                    Text("Use genuine broadcaster artwork and source details. Only add streams you are authorised to distribute.", color = Muted, fontSize = 10.sp)
                    if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { editing = null; error = "" }) { Text("CANCEL", color = Muted) }
                        Button(onClick = {
                            val cleanName = name.trim()
                            val cleanUrl = url.trim()
                            when {
                                cleanName.isBlank() -> error = "Enter a channel name."
                                cleanUrl.isNotBlank() && !isPlayableHttpUrl(cleanUrl) ->
                                    error = "Use a valid HTTP(S) stream URL. YouTube links are not supported."
                                logoUrl.isNotBlank() && !isPlayableHttpUrl(logoUrl) -> error = "Logo must use a valid HTTP(S) image URL."
                                sourceUrl.isNotBlank() && !isPlayableHttpUrl(sourceUrl) -> error = "Source information URL must be valid HTTP(S)."
                                channels.any { it.name.equals(cleanName, true) && it.name != editing?.name } ->
                                    error = "A channel with this name already exists."
                                else -> {
                                    val channel = Channel(name = cleanName, category = category,
                                        description = listOfNotNull(country.trim().takeIf { it.isNotBlank() }, quality.trim().takeIf { it.isNotBlank() }).joinToString(" • ").ifBlank { "Custom channel" },
                                        streamUrl = cleanUrl.takeIf { it.isNotBlank() }, logoUrl = logoUrl.takeIf { it.isNotBlank() },
                                        country = country.trim().takeIf { it.isNotBlank() }, sourceName = sourceName.trim().takeIf { it.isNotBlank() },
                                        sourceUrl = sourceUrl.takeIf { it.isNotBlank() }, quality = quality.trim().takeIf { it.isNotBlank() })
                                    val updated = if (editing == null) channels + channel
                                        else channels.map { if (it.name == editing?.name) channel else it }
                                    onSave(updated)
                                    editing = null
                                    error = ""
                                }
                            }
                        }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Blue)) {
                            Text("SAVE")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("DONE", color = Gold) } }
    )
}

@Composable
private fun AppSettingsDialog(
    autoplay: Boolean,
    hints: Boolean,
    onAutoplay: (Boolean) -> Unit,
    onHints: (Boolean) -> Unit,
    quality: String,
    onQuality: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        titleContentColor = Gold,
        textContentColor = White,
        title = { Text("APP SETTINGS") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Autoplay selected stream", color = White, fontWeight = FontWeight.Bold)
                        Text("Playback starts automatically when a channel is opened.", color = Muted, fontSize = 11.sp)
                    }
                    Switch(checked = autoplay, onCheckedChange = onAutoplay)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Playback guidance", color = White, fontWeight = FontWeight.Bold)
                        Text("Show helpful playback status messages.", color = Muted, fontSize = 11.sp)
                    }
                    Switch(checked = hints, onCheckedChange = onHints)
                }
                Text("Streaming quality", color = Gold, fontWeight = FontWeight.Bold)
                listOf("Auto", "Data saver", "High quality").forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = quality == option, onClick = { onQuality(option) })
                        Text(option, color = White, modifier = Modifier.clickable { onQuality(option) })
                    }
                }
                Text("Auto uses the stream's available adaptive variants where supported. Preferences are stored on this device; cloud sync requires a backend.", color = Muted, fontSize = 10.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("DONE", color = Gold) } }
    )
}


@Composable
private fun ProfileManagerDialog(
    profiles: Set<String>,
    selected: String,
    onSelect: (String) -> Unit,
    onUpdate: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        titleContentColor = Gold,
        textContentColor = White,
        title = { Text("VIEWING PROFILES") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                profiles.sorted().forEach { profile ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selected == profile, onClick = { onSelect(profile) })
                        Text(profile, color = White, modifier = Modifier.weight(1f).clickable { onSelect(profile) })
                        if (profiles.size > 1) TextButton(onClick = {
                            onUpdate(profiles - profile)
                            if (selected == profile) onSelect((profiles - profile).first())
                        }) { Text("REMOVE", color = Color(0xFFFF7777)) }
                    }
                }
                OutlinedTextField(value = newName, onValueChange = { newName = it; error = "" },
                    label = { Text("Add profile name") }, singleLine = true)
                if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), fontSize = 11.sp)
                Button(onClick = {
                    val clean = newName.trim()
                    if (clean.isBlank()) error = "Enter a profile name."
                    else if (profiles.any { it.equals(clean, true) }) error = "That profile already exists."
                    else { onUpdate(profiles + clean); onSelect(clean); newName = "" }
                }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Blue)) {
                    Text("ADD PROFILE")
                }
                Text("Profiles are stored locally on this device. Separate cloud accounts and per-profile synced history require secure backend services.", color = Muted, fontSize = 10.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("DONE", color = Gold) } }
    )
}


private fun sha256Pin(pin: String): String {
    val bytes = java.security.MessageDigest.getInstance("SHA-256").digest(pin.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}

@Composable
private fun ParentalControlsDialog(
    enabled: Boolean,
    pinConfigured: Boolean,
    restricted: Set<String>,
    onEnabled: (Boolean) -> Unit,
    onRestricted: (Set<String>) -> Unit,
    onSetPin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val options = listOf("Kids", "Movies", "Entertainment", "Other")
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        titleContentColor = Gold,
        textContentColor = White,
        title = { Text("PARENTAL CONTROLS") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Enable PIN protection", color = White, fontWeight = FontWeight.Bold)
                        Text("Require the PIN before opening selected categories.", color = Muted, fontSize = 11.sp)
                    }
                    Switch(checked = enabled, onCheckedChange = { if (pinConfigured) onEnabled(it) })
                }
                if (!pinConfigured) {
                    Text("Create a PIN below before enabling category protection.", color = Gold, fontSize = 11.sp)
                }
                Text("Protected categories", color = Gold, fontWeight = FontWeight.Bold)
                options.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = item in restricted, onCheckedChange = { checked ->
                            onRestricted(if (checked) restricted + item else restricted - item)
                        })
                        Text(item, color = White)
                    }
                }
                HorizontalDivider(color = Muted.copy(alpha = .25f))
                Text(if (pinConfigured) "Change parental PIN" else "Create parental PIN", color = Gold, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(8); error = "" },
                    label = { Text("New PIN (4–8 digits)") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                OutlinedTextField(value = confirm, onValueChange = { confirm = it.filter(Char::isDigit).take(8); error = "" },
                    label = { Text("Confirm PIN") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), fontSize = 11.sp)
                Button(onClick = {
                    when {
                        pin.length !in 4..8 -> error = "PIN must contain 4 to 8 digits."
                        pin != confirm -> error = "PIN entries do not match."
                        else -> { onSetPin(pin); pin = ""; confirm = ""; error = "PIN saved." }
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Blue)) {
                    Text("SAVE PIN")
                }
                Text("PIN hash is stored locally on this device. This is a device-level control, not a substitute for a secure family account system.", color = Muted, fontSize = 10.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("DONE", color = Gold) } }
    )
}

@Composable
private fun PinVerificationDialog(
    value: String,
    error: String,
    onValue: (String) -> Unit,
    onDismiss: () -> Unit,
    onVerify: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        titleContentColor = Gold,
        textContentColor = White,
        title = { Text("PARENTAL PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter the PIN to open this category.", color = Muted)
                OutlinedTextField(value = value, onValueChange = { onValue(it.filter(Char::isDigit).take(8)) },
                    label = { Text("PIN") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), fontSize = 11.sp)
            }
        },
        confirmButton = { TextButton(onClick = onVerify) { Text("UNLOCK", color = Gold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL", color = Muted) } }
    )
}


@Composable
private fun ProgrammeGuideDialog(
    channels: List<Channel>,
    programmes: List<Programme>,
    onSave: (List<Programme>) -> Unit,
    onDismiss: () -> Unit
) {
    var channel by remember { mutableStateOf(channels.firstOrNull()?.name.orEmpty()) }
    var title by remember { mutableStateOf("") }
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var guideMode by remember { mutableStateOf("Modern") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        titleContentColor = Gold,
        textContentColor = White,
        title = { Text("JJTV PROGRAMME GUIDE") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Modern", "Classic grid").forEach { mode ->
                        FilterChip(selected = guideMode == mode, onClick = { guideMode = mode },
                            label = { Text(mode, fontWeight = FontWeight.Bold) })
                    }
                }
                if (guideMode == "Classic grid") {
                    Text("SATELLITE-STYLE TV GUIDE", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                    Row(Modifier.fillMaxWidth().background(PanelLight, RoundedCornerShape(8.dp)).padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("CHANNEL", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text("NOW / NEXT", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    channels.forEachIndexed { index, item ->
                        val listing = programmes.firstOrNull { it.channelName == item.name }
                        Row(Modifier.fillMaxWidth().background(if (index % 2 == 0) Panel.copy(alpha = .75f) else Color.Transparent,
                            RoundedCornerShape(8.dp)).padding(9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(String.format("%03d", index + 1), color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(34.dp))
                            Text(item.name, color = White, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1)
                            Column(horizontalAlignment = Alignment.End) {
                                Text(listing?.title ?: "Schedule unavailable", color = if (listing == null) Muted else White, fontSize = 10.sp, maxLines = 1)
                                if (listing != null) Text(listing.start + "–" + listing.end, color = Gold, fontSize = 9.sp)
                            }
                        }
                    }
                    Text("Programme listings appear when schedule data is supplied by an authorised EPG provider or entered below.", color = Muted, fontSize = 10.sp)
                } else {
                    Text("MODERN PROGRAMME GUIDE", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                    Text("Browse programme listings by channel. Add schedules from your authorised EPG provider.", color = Muted, fontSize = 11.sp)
                    programmes.sortedBy { it.start }.forEach { item ->
                        Column(Modifier.fillMaxWidth().background(PanelLight, RoundedCornerShape(10.dp)).padding(10.dp)) {
                            Text(item.title, color = White, fontWeight = FontWeight.Bold)
                            Text(item.channelName + " • " + item.start + "–" + item.end, color = Gold, fontSize = 11.sp)
                            TextButton(onClick = { onSave(programmes - item) }) { Text("REMOVE", color = Color(0xFFFF7777)) }
                        }
                    }
                }
                Text("Channel", color = Gold, fontWeight = FontWeight.Bold)
                channels.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = channel == item.name, onClick = { channel = item.name })
                        Text(item.name, color = White, modifier = Modifier.clickable { channel = item.name })
                    }
                }
                OutlinedTextField(value = title, onValueChange = { title = it; error = "" },
                    label = { Text("Programme title") }, singleLine = true)
                OutlinedTextField(value = start, onValueChange = { start = it; error = "" },
                    label = { Text("Start time (HH:MM)") }, singleLine = true)
                OutlinedTextField(value = end, onValueChange = { end = it; error = "" },
                    label = { Text("End time (HH:MM)") }, singleLine = true)
                if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), fontSize = 11.sp)
                Button(onClick = {
                    val timePattern = Regex("^([01]?[0-9]|2[0-3]):[0-5][0-9]$")
                    when {
                        channel.isBlank() -> error = "Add a channel first."
                        title.isBlank() -> error = "Enter a programme title."
                        !timePattern.matches(start.trim()) || !timePattern.matches(end.trim()) -> error = "Use 24-hour time, e.g. 19:30."
                        else -> {
                            onSave(programmes + Programme(channel, title.trim(), start.trim(), end.trim()))
                            title = ""; start = ""; end = ""; error = ""
                        }
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Blue)) {
                    Text("ADD LISTING")
                }
                Text("Live programme data is not fetched automatically yet; connect a licensed EPG feed for automatic updates.", color = Muted, fontSize = 10.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("DONE", color = Gold) } }
    )
}