package org.phoenicx.akasavani.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.phoenicx.akasavani.Leveler
import org.phoenicx.akasavani.Prefs
import org.phoenicx.akasavani.RadioService

/** Settings: sound options kept away from the main screen so they are not changed by accident. */
@Composable
fun SettingsScreen(onBack: () -> Unit, onRefresh: () -> Unit) {
    val ctx = LocalContext.current
    var mode by remember { mutableIntStateOf(Prefs.levelMode(ctx)) }
    var clearAm by remember { mutableStateOf(Prefs.clearAm(ctx)) }
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    Column(Modifier.fillMaxSize().background(Palette.Bg).statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Palette.Text, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text("Settings", color = Palette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle("Sound")
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = Palette.Gold, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Even sound", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("Keeps ads, songs and talk at the same volume", color = Palette.Sub, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                listOf(
                    Triple(Leveler.MODE_STRONG, "Strong (recommended)", "Everything at one steady level"),
                    Triple(Leveler.MODE_NORMAL, "Normal", "Gentle levelling, more natural dynamics"),
                    Triple(Leveler.MODE_OFF, "Off", "Original station volume"),
                ).forEach { (m, title, sub) ->
                    ChoiceRow(title, sub, selected = mode == m) {
                        if (mode != m) {
                            mode = m
                            Prefs.setLevelMode(ctx, m)
                            RadioService.soundSettingsChanged(ctx)
                        }
                    }
                }
            }
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Radio, null, tint = Palette.Gold, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Clear voice for AM stations", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Removes hiss, crackle and hum from AM stations for a smoother voice",
                            color = Palette.Sub, fontSize = 13.sp,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = clearAm,
                        onCheckedChange = {
                            clearAm = it
                            Prefs.setClearAm(ctx, it)
                            RadioService.soundSettingsChanged(ctx)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Palette.OnGold,
                            checkedTrackColor = Palette.Gold,
                            uncheckedThumbColor = Palette.Sub,
                            uncheckedTrackColor = Palette.Surface2,
                            uncheckedBorderColor = Palette.Stroke,
                        ),
                    )
                }
            }

            SectionTitle("Stations")
            Card(onClick = onRefresh) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Refresh, null, tint = Palette.Gold, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Update station list", color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("Gets the latest stream links from Akashvani", color = Palette.Sub, fontSize = 13.sp)
                    }
                }
            }

            SectionTitle("About")
            Card {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(64.dp).clip(RoundedCornerShape(20.dp))
                            .background(Brush.linearGradient(listOf(Palette.GoldLight, Palette.Orange))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Radio, null, tint = Palette.OnGold, modifier = Modifier.size(36.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Palette.Gold)) { append("AKASAVANI ") }
                            append("PHOENICX")
                        },
                        color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    )
                    Text("Version $version", color = Palette.Sub, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Made by Hanson with ", color = Palette.Text, fontSize = 16.sp)
                        Icon(Icons.Rounded.Favorite, "love", tint = Color(0xFFFF4D6D), modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(20.dp)).border(1.dp, Palette.Gold.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                            .clickable {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://phoenicx.org"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("phoenicx.org", color = Palette.Gold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = Palette.Gold, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Unofficial app. Streams come from the public Akashvani live page.",
                        color = Palette.Sub, fontSize = 12.sp,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(), color = Palette.Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp, modifier = Modifier.padding(start = 6.dp, top = 12.dp),
    )
}

@Composable
private fun Card(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Palette.Surface).border(1.dp, Palette.Stroke, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
    ) { content() }
}

@Composable
private fun ChoiceRow(title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(shape)
            .background(if (selected) Palette.PlayingBg else Color.Transparent)
            .border(1.dp, if (selected) Palette.Gold.copy(alpha = 0.6f) else Palette.Stroke, shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .border(2.dp, if (selected) Palette.Gold else Palette.Sub, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(12.dp).clip(CircleShape).background(Palette.Gold))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, color = Palette.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = Palette.Sub, fontSize = 13.sp)
        }
    }
}
