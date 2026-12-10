package fr.creafriendly.groupcalendar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/** Field label followed by a red star: the field is required. */
@Composable
fun RequiredLabel(text: String) = Text(
    buildAnnotatedString {
        append(text)
        withStyle(SpanStyle(color = Palette.Red)) { append(" *") }
    },
)

/** Line icon on a 24x24 grid, drawn like the web app's icons (stroke 2, round ends). */
private fun lineIcon(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (path in paths) addPath(
            addPathNodes(path), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }.build()

private val Eye = lineIcon("eye", "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", "M15 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0z")
private val EyeOff = lineIcon(
    "eye-off",
    "M9.9 4.24A9.1 9.1 0 0 1 12 4c6.5 0 10 7 10 7a18.5 18.5 0 0 1-2.16 3.19M6.6 6.6A18.4 18.4 0 0 0 2 12s3.5 7 10 7a9.7 9.7 0 0 0 5.4-1.6",
    "M14.12 14.12a3 3 0 1 1-4.24-4.24",
    "M2 2l20 20",
)

/** Password field with an eye to show or hide what is typed. */
@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
) {
    val s = LocalStrings.current
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value, onValueChange, label = label, singleLine = true, modifier = modifier, isError = isError, supportingText = supportingText,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) EyeOff else Eye,
                    contentDescription = s(if (visible) "password_hide" else "password_show"),
                    tint = Palette.Stone500,
                )
            }
        },
    )
}

/** Flag of a language code (fr, en, es), drawn so it looks the same on every phone. */
@Composable
fun Flag(code: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(2.dp)
    Canvas(modifier.size(24.dp, 16.dp).clip(shape).border(0.5.dp, Color.Black.copy(alpha = 0.1f), shape)) {
        val w = size.width
        val h = size.height
        when (code) {
            "fr" -> {
                drawRect(Color(0xFF002654), size = Size(w / 3, h))
                drawRect(Color.White, Offset(w / 3, 0f), Size(w / 3, h))
                drawRect(Color(0xFFCE1126), Offset(2 * w / 3, 0f), Size(w / 3, h))
            }
            "es" -> {
                drawRect(Color(0xFFAA151B))
                drawRect(Color(0xFFF1BF00), Offset(0f, h / 4), Size(w, h / 2))
            }
            else -> clipRect {
                val unit = h / 40f // the web flag's 60x40 box
                drawRect(Color(0xFF012169))
                drawLine(Color.White, Offset(0f, 0f), Offset(w, h), 8 * unit)
                drawLine(Color.White, Offset(w, 0f), Offset(0f, h), 8 * unit)
                drawLine(Color(0xFFC8102E), Offset(0f, 0f), Offset(w, h), 3 * unit)
                drawLine(Color(0xFFC8102E), Offset(w, 0f), Offset(0f, h), 3 * unit)
                drawRect(Color.White, Offset(w / 2 - 6 * unit, 0f), Size(12 * unit, h))
                drawRect(Color.White, Offset(0f, h / 2 - 6 * unit), Size(w, 12 * unit))
                drawRect(Color(0xFFC8102E), Offset(w / 2 - 3.5f * unit, 0f), Size(7 * unit, h))
                drawRect(Color(0xFFC8102E), Offset(0f, h / 2 - 3.5f * unit), Size(w, 7 * unit))
            }
        }
    }
}

/** Current language as a flag with a small triangle; opens the list of languages. */
@Composable
fun LanguageMenu(lang: String, onChange: (String) -> Unit) {
    val s = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Flag(lang)
                Icon(Icons.Default.ArrowDropDown, contentDescription = s("language"), tint = Palette.Contrast)
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for ((code, label) in Strings.LANGUAGES) {
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Flag(code) },
                    onClick = { open = false; if (code != lang) onChange(code) },
                )
            }
        }
    }
}
