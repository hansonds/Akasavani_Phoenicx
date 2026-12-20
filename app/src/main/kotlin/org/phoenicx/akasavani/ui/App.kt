package org.phoenicx.akasavani.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.phoenicx.akasavani.Leveler
import org.phoenicx.akasavani.PlayerState
import org.phoenicx.akasavani.PlayerUi
import org.phoenicx.akasavani.Prefs
import org.phoenicx.akasavani.RadioService
import org.phoenicx.akasavani.Station
import org.phoenicx.akasavani.StationRepo
import org.phoenicx.akasavani.Status
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private val TABS = listOf("★ Favourites", "Malayalam", "FM", "National", "All")

private fun inTab(tab: Int, s: Station, favs: Set<String>): Boolean = when (tab) {
    0 -> s.key in favs
    1 -> s.isMalayalam
    2 -> s.isFm
    3 -> s.isNational
    else -> true
}

private fun matches(s: Station, q: String): Boolean =
    q.isEmpty() || "${s.name} ${s.state} ${s.lang}".lowercase(Locale.ROOT).contains(q)

private fun toast(c: Context, msg: String) = Toast.makeText(c, msg, Toast.LENGTH_SHORT).show()

@Composable
fun AkasavaniApp() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var stations by remember { mutableStateOf(StationRepo.get(ctx)) }
    var favs by remember { mutableStateOf(Prefs.favourites(ctx)) }
    var tab by rememberSaveable { mutableIntStateOf(if (Prefs.favourites(ctx).isEmpty()) 1 else 0) }
    var query by rememberSaveable { mutableStateOf("") }
    var showAbout by remember { mutableStateOf(false) }
    val player by PlayerState.ui.collectAsState()

    fun refresh(manual: Boolean) {
        scope.launch {
            if (manual) toast(ctx, "Updating station list…")
            val n = withContext(Dispatchers.IO) { StationRepo.refresh(ctx.applicationContext) }
            if (n > 0) stations = StationRepo.get(ctx)
            if (manual) {
                toast(ctx, if (n > 0) "Station list updated: $n stations" else "Could not update now. Using the saved list.")
            }
        }
    }
    LaunchedEffect(Unit) { refresh(false) }

    val byKey = remember(stations) { stations.associateBy { it.key } }
    val favSet = remember(favs) { favs.toSet() }
    val q = query.trim().lowercase(Locale.ROOT)
    val counts = remember(stations, favSet) {
        IntArray(TABS.size) { t -> if (t == 0) favs.count { it in byKey } else stations.count { inTab(t, it, favSet) } }
    }
    val shown = remember(stations, favs, tab, q) {
        if (tab == 0) favs.mapNotNull { byKey[it] }.filter { matches(it, q) }
        else stations.filter { inTab(tab, it, favSet) && matches(it, q) }
    }
    val current: Station? = byKey[player.key] ?: byKey[Prefs.lastStation(ctx)]

    val onToggle: () -> Unit = {
        if (player.active) RadioService.stop(ctx)
        else (current ?: shown.firstOrNull())?.let { RadioService.play(ctx, it) }
    }

    Scaffold(
        containerColor = Palette.Bg,
        topBar = {
            Header(onRefresh = { refresh(true) }, onAbout = { showAbout = true })
        },
        bottomBar = { PlayerPanel(player, current, onToggle) },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            SearchField(query) { query = it }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TABS.forEachIndexed { i, label ->
                    TabChip(label, counts[i], i == tab) { tab = i }
                }
            }
            Spacer(Modifier.height(6.dp))
            if (shown.isEmpty()) {
                EmptyState(favouritesTab = tab == 0 && q.isEmpty())
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
                ) {
                    val row: @Composable (Station) -> Unit = { s ->
                        val isCurrent = s.key == player.key && player.status != Status.IDLE
                        StationRow(
                            s = s,
                            fav = s.key in favSet,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && player.status == Status.PLAYING,
                            badge = if (tab == 1) s.malayalamBand else null,
                            onPlay = { RadioService.play(ctx, s) },
                            onFav = {
                                val before = s.key in favSet
                                favs = Prefs.toggleFavourite(ctx, s)
                                toast(ctx, if (before) "Removed from favourites" else "Added to favourites")
                            },
                        )
                    }
                    if (tab == 1) {
                        // Malayalam: every AM and FM station, grouped.
                        listOf(
                            "FM" to "FM stations",
                            "AM" to "AM stations",
                            "National" to "National channels in Malayalam",
                        ).forEach { (band, title) ->
                            val group = shown.filter { it.malayalamBand == band }
                            if (group.isNotEmpty()) {
                                item { SectionHeader(title, group.size) }
                                items(group) { row(it) }
                            }
                        }
                    } else {
                        items(shown) { row(it) }
                    }
                }
            }
        }
    }

    if (showAbout) AboutDialog { showAbout = false }
}

// ---------------------------------------------------------------- header ----
@Composable
private fun Header(onRefresh: () -> Unit, onAbout: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Palette.Bg).statusBarsPadding()
            .padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Palette.Gold)) { append("AKASAVANI ") }
                    append("PHOENICX")
                },
                color = Palette.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text("All India Radio • live & steady volume", color = Palette.Sub, fontSize = 12.5.sp)
        }
        RoundIconButton(Icons.Rounded.Refresh, "Update station list", onRefresh)
        Spacer(Modifier.width(8.dp))
        RoundIconButton(Icons.Rounded.Info, "About", onAbout)
    }
}

@Composable
private fun RoundIconButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(Palette.Surface)
            .border(1.dp, Palette.Stroke, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = Palette.Text, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(shape).background(Palette.Surface)
            .border(1.dp, Palette.Stroke, shape).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Palette.Sub, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 14.dp)) {
            if (query.isEmpty()) {
                Text("Search stations, states, languages", color = Palette.Sub, fontSize = 15.sp, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = Palette.Text, fontSize = 15.sp),
                cursorBrush = SolidColor(Palette.Gold),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(onClick = { onChange(""); focus.clearFocus() }) {
                Icon(Icons.Rounded.Close, "Clear search", tint = Palette.Sub)
            }
        }
    }
}

@Composable
private fun TabChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val bg = if (selected) {
        Modifier.background(Brush.horizontalGradient(listOf(Palette.GoldLight, Palette.Orange)), shape)
    } else {
        Modifier.background(Palette.Surface, shape).border(1.dp, Palette.Stroke, shape)
    }
    Row(
        Modifier.clip(shape).then(bg).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (selected) Palette.OnGold else Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(7.dp))
        Text(
            "$count", fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
            color = if (selected) Palette.OnGold.copy(alpha = 0.6f) else Palette.Sub,
        )
    }
}

// ------------------------------------------------------------------- list ----
@Composable
private fun StationRow(
    s: Station, fav: Boolean, isCurrent: Boolean, isPlaying: Boolean,
    badge: String? = null,
    onPlay: () -> Unit, onFav: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(shape)
            .background(if (isCurrent) Palette.PlayingBg else Palette.Surface)
            .then(if (isCurrent) Modifier.border(1.dp, Palette.Gold.copy(alpha = 0.45f), shape) else Modifier)
            .clickable(onClick = onPlay)
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(s, 46.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                s.name, color = if (isCurrent) Palette.Gold else Palette.Text,
                fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (badge != null && badge != "National") {
                    Text(
                        badge, color = if (badge == "FM") Palette.Gold else Color(0xFF7FB2FF),
                        fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .border(1.dp, (if (badge == "FM") Palette.Gold else Color(0xFF7FB2FF)).copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                }
                Text(s.subtitle, color = Palette.Sub, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (isCurrent) EqBars(isPlaying, Modifier.size(width = 20.dp, height = 18.dp))
        IconButton(onClick = onFav) {
            Icon(
                if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                if (fav) "Remove from favourites" else "Add to favourites",
                tint = if (fav) Palette.Gold else Palette.Sub,
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title.uppercase(Locale.ROOT), color = Palette.Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.width(8.dp))
        Text("$count", color = Palette.Sub, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Avatar(s: Station?, size: Dp) {
    val c = if (s == null) Palette.Orange else Palette.avatar(s.state + s.name)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.32f))
            .background(Brush.linearGradient(listOf(lerp(c, Color.White, 0.22f), c))),
        contentAlignment = Alignment.Center,
    ) {
        if (s == null) {
            Icon(Icons.Rounded.Radio, null, tint = Color.White, modifier = Modifier.size(size * 0.5f))
        } else {
            Text(s.initials, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value / 2.9f).sp)
        }
    }
}

@Composable
private fun EqBars(running: Boolean, modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "eq")
    val t by transition.animateFloat(
        initialValue = 0f, targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "eqPhase",
    )
    Canvas(modifier) {
        val bw = size.width / 5f
        val phase = floatArrayOf(0f, 1.9f, 3.7f)
        for (i in 0..2) {
            val lvl = if (running) 0.35f + 0.65f * (0.5f + 0.5f * sin(t * (1 + i * 0.35f) + phase[i])) else 0.35f
            drawRoundRect(
                color = Palette.Gold,
                topLeft = Offset(i * 2 * bw, size.height * (1 - lvl)),
                size = Size(bw, size.height * lvl),
                cornerRadius = CornerRadius(bw / 2, bw / 2),
            )
        }
    }
}

@Composable
private fun EmptyState(favouritesTab: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            if (favouritesTab) Icons.Rounded.StarBorder else Icons.Rounded.Search, null,
            tint = Palette.Stroke, modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            if (favouritesTab) "No favourites yet" else "No stations found",
            color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (favouritesTab) "Tap the star next to any station and it will appear here."
            else "Try another name, state or language.",
            color = Palette.Sub, fontSize = 14.sp, textAlign = TextAlign.Center,
        )
    }
}

// ----------------------------------------------------------------- player ----
@Composable
private fun PlayerPanel(ui: PlayerUi, current: Station?, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    Column(
        Modifier.fillMaxWidth().shadow(18.dp, shape).clip(shape)
            .background(Brush.verticalGradient(listOf(Palette.Surface2, Palette.Surface)))
            .border(BorderStroke(1.dp, Palette.Stroke), shape)
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(current, 52.dp)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(
                    current?.name ?: ui.name.ifEmpty { "Pick a station" },
                    color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                StatusLine(ui, current)
            }
            PlayButton(ui, onToggle)
        }
        Spacer(Modifier.height(10.dp))
        VolumeRow()
        EvenSoundRow()
    }
}

@Composable
private fun StatusLine(ui: PlayerUi, current: Station?) {
    val place = current?.subtitle.orEmpty()
    val text = when (ui.status) {
        Status.PLAYING -> buildAnnotatedString {
            withStyle(SpanStyle(color = Palette.Live, fontWeight = FontWeight.Bold)) { append("● LIVE") }
            if (place.isNotEmpty()) append("   $place")
        }
        Status.BUFFERING -> buildAnnotatedString { append(ui.message.ifEmpty { "Connecting…" }) }
        Status.ERROR -> buildAnnotatedString {
            withStyle(SpanStyle(color = Palette.Live)) { append(ui.message) }
        }
        Status.IDLE -> buildAnnotatedString {
            append(if (current == null) "Tap any station to start listening" else "Stopped • tap play to listen")
        }
    }
    Text(text, color = Palette.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PlayButton(ui: PlayerUi, onToggle: () -> Unit) {
    Box(
        Modifier.size(60.dp).shadow(8.dp, CircleShape).clip(CircleShape)
            .background(Brush.linearGradient(listOf(Palette.GoldLight, Palette.Orange)))
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        if (ui.status == Status.BUFFERING) {
            CircularProgressIndicator(color = Palette.OnGold, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
        } else {
            Icon(
                if (ui.active) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                if (ui.active) "Stop" else "Play",
                tint = Palette.OnGold, modifier = Modifier.size(34.dp),
            )
        }
    }
}

@Composable
private fun VolumeRow() {
    val ctx = LocalContext.current
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var vol by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var beforeMute by remember { mutableIntStateOf(-1) }

    // Follow the phone's volume keys and other apps.
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
        }
        val f = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED)
        else ctx.registerReceiver(r, f)
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    LifecycleResumeEffect(Unit) {
        vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        onPauseOrDispose { }
    }

    fun setVol(v: Int) {
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v.coerceIn(0, max), 0) }
        vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    }

    val pct = (vol * 100f / max).roundToInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = {
            if (vol > 0) {
                beforeMute = vol
                setVol(0)
            } else {
                setVol(if (beforeMute > 0) beforeMute else max / 2)
            }
        }) {
            Icon(
                when {
                    vol == 0 -> Icons.AutoMirrored.Rounded.VolumeOff
                    pct < 50 -> Icons.AutoMirrored.Rounded.VolumeDown
                    else -> Icons.AutoMirrored.Rounded.VolumeUp
                },
                if (vol == 0) "Unmute" else "Mute",
                tint = if (vol == 0) Palette.Live else Palette.Sub,
            )
        }
        Slider(
            value = vol.toFloat(),
            onValueChange = { setVol(it.roundToInt()) },
            valueRange = 0f..max.toFloat(),
            steps = (max - 1).coerceAtLeast(0),
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Palette.Gold,
                inactiveTrackColor = Palette.Track,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        Text(
            "$pct%", color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End, modifier = Modifier.width(48.dp),
        )
    }
}

@Composable
private fun EvenSoundRow() {
    val ctx = LocalContext.current
    var mode by remember {
        mutableIntStateOf(Prefs.levelMode(ctx))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Rounded.Tune, null, tint = Palette.Sub,
            modifier = Modifier.padding(start = 12.dp).size(20.dp),
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text("Even sound", color = Palette.Text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Text(
                when {
                    mode == Leveler.MODE_OFF -> "Original volume"
                    mode == Leveler.MODE_NORMAL -> "Gentle levelling"
                    else -> "Ads = programme level"
                },
                color = Palette.Sub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF0E1428)).padding(3.dp),
        ) {
            listOf("Off", "Normal", "Strong").forEachIndexed { i, label ->
                val on = i == mode
                val bg by animateColorAsState(if (on) Palette.Gold else Color.Transparent, label = "seg")
                val fg by animateColorAsState(if (on) Palette.OnGold else Palette.Sub, label = "segText")
                Text(
                    label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(bg)
                        .clickable {
                            if (i != mode) {
                                mode = i
                                Prefs.setLevelMode(ctx, i)
                                RadioService.levelChanged(ctx)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}

// ------------------------------------------------------------------ about ----
@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface2,
        titleContentColor = Palette.Text,
        textContentColor = Palette.Sub,
        title = { Text("AKASAVANI PHOENICX $version", fontWeight = FontWeight.Bold, fontSize = 18.sp) },
        text = {
            Text(
                "Live Akashvani (All India Radio) stations in one place, with favourites, " +
                    "an in-app volume control and Even sound, which keeps ads and programmes " +
                    "at the same loudness.\n\n" +
                    "Unofficial app. Streams and the station list come from the public " +
                    "Akashvani live page (akashvani.gov.in).\n\n" +
                    "Made by Phoenicx · phoenicx.org",
                fontSize = 14.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("OK", color = Palette.Gold) }
        },
        dismissButton = {
            TextButton(onClick = {
                runCatching {
                    ctx.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://phoenicx.org"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) { Text("phoenicx.org", color = Palette.Gold) }
        },
    )
}
