@file:OptIn(ExperimentalLayoutApi::class)

package fr.creafriendly.groupcalendar.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import fr.creafriendly.groupcalendar.BuildConfig
import fr.creafriendly.groupcalendar.R
import fr.creafriendly.groupcalendar.data.Member

@Composable
fun Logo(size: Dp, modifier: Modifier = Modifier) = Image(
    painterResource(R.drawable.logo), contentDescription = null,
    modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.22f)),
)

fun photoUrl(path: String?): String? = path?.let { if (it.startsWith("http")) it else BuildConfig.BASE_URL + it }

@Composable
fun Avatar(photo: String?, name: String, size: Dp, modifier: Modifier = Modifier) {
    val shape = CircleShape
    if (photo != null) {
        AsyncImage(
            model = photoUrl(photo),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(shape).background(Palette.Primary),
        )
    } else {
        Box(modifier.size(size).clip(shape).background(Palette.Primary), contentAlignment = Alignment.Center) {
            Text(
                name.firstOrNull()?.uppercase() ?: "?",
                fontWeight = FontWeight.SemiBold,
                color = Palette.Contrast,
                fontSize = (size.value * 0.4f).sp,
            )
        }
    }
}

@Composable
fun MemberAvatar(m: Member, size: Dp, modifier: Modifier = Modifier) = Avatar(m.photoUrl, m.firstName.ifEmpty { m.email }, size, modifier)

@Composable
fun OfflineBanner(visible: Boolean) {
    if (!visible) return
    Row(
        Modifier.fillMaxWidth().background(Palette.Primary).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.Warning, null, Modifier.size(16.dp), tint = Palette.Contrast)
        Text(LocalStrings.current("offline"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** White card with a title, like the web app's settings sections. */
@Composable
fun Section(title: String, subtitle: String = "", content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        modifier = Modifier.fillMaxWidth().border(1.dp, Palette.Stone200, RoundedCornerShape(10.dp)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Stone500)
            }
            content()
        }
    }
}

@Composable
fun Label(text: String) = Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 4.dp))

/** Drop-down picker over a fixed list of (value, label). */
@Composable
fun <T> Select(value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color.White,
            modifier = Modifier.fillMaxWidth().border(1.dp, Palette.Stone300, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled) { open = true },
        ) {
            Row(Modifier.padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(options.firstOrNull { it.first == value }?.second ?: "", Modifier.weight(1f), fontSize = 14.sp)
                if (enabled) Icon(Icons.Default.ArrowDropDown, null)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onChange(v) })
            }
        }
    }
}

@Composable
fun MemberDialog(member: Member, onDismiss: () -> Unit) {
    var zoom by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = Color.White) {
            Column(Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MemberAvatar(member, 112.dp, Modifier.clickable(enabled = member.photoUrl != null) { zoom = true })
                Text(member.displayName, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                if (member.nickname != null) Text(member.firstName, color = Palette.Stone500, fontSize = 14.sp)
                Text(member.email, color = Palette.Stone500, fontSize = 14.sp)
                TextButton(onClick = onDismiss) { Text(LocalStrings.current("close")) }
            }
        }
    }
    if (zoom) {
        Dialog(onDismissRequest = { zoom = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            AsyncImage(
                model = photoUrl(member.photoUrl),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(0.92f).clip(RoundedCornerShape(12.dp)).clickable { zoom = false },
            )
        }
    }
}

private val SWATCHES = listOf(
    "#94b4eb", "#ebcb94", "#4a0000", "#e57373", "#f06292", "#ba68c8", "#9575cd", "#7986cb",
    "#64b5f6", "#4fc3f7", "#4dd0e1", "#4db6ac", "#81c784", "#aed581", "#dce775", "#fff176",
    "#ffd54f", "#ffb74d", "#ff8a65", "#a1887f", "#90a4ae", "#78716c", "#1e3a8a", "#065f46",
)

@Composable
fun ColorPickerDialog(initial: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var hex by remember { mutableStateOf(initial) }
    val valid = Regex("^#[0-9a-fA-F]{6}$").matches(hex)
    val s = LocalStrings.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = Color.White) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(s("color"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SWATCHES.forEach { c ->
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(parseColor(c))
                                .border(if (c.equals(hex, true)) 3.dp else 1.dp, if (c.equals(hex, true)) Palette.Contrast else Palette.Stone200, CircleShape)
                                .clickable { hex = c },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(if (valid) parseColor(hex) else Color.White).border(1.dp, Palette.Stone300, RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(10.dp))
                    OutlinedTextField(hex, { hex = it.trim().take(7) }, singleLine = true, isError = !valid, modifier = Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(s("cancel")) }
                    TextButton(onClick = { onPick(hex.lowercase()) }, enabled = valid) { Text(s("save")) }
                }
            }
        }
    }
}
