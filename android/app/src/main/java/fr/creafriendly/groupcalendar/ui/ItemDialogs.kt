@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package fr.creafriendly.groupcalendar.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.creafriendly.groupcalendar.AppViewModel
import fr.creafriendly.groupcalendar.data.Group
import fr.creafriendly.groupcalendar.data.ItemBody
import fr.creafriendly.groupcalendar.data.Occurrence
import fr.creafriendly.groupcalendar.data.Validation
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

private const val MARKERS = "-*+?!"
private val HH_MM = DateTimeFormatter.ofPattern("HH:mm")

private fun memberName(group: Group, id: Int?, s: Strings) = group.members.firstOrNull { it.id == id }?.displayName ?: s("former_member")

private fun whenText(it: Occurrence, s: Strings): String {
    val longDay = DateTimeFormatter.ofPattern("EEEE d MMMM", s.locale)
    val start = it.startDt
    val end = it.endDt
    val sameDay = start.toLocalDate() == end.toLocalDate()
    fun day(d: LocalDateTime) = d.format(longDay)
    fun time(d: LocalDateTime) = d.format(HH_MM)
    val text = when {
        it.allDay -> if (sameDay) day(start) else "${day(start)} - ${day(end)}"
        sameDay -> "${day(start)}, ${time(start)} - ${time(end)}"
        else -> "${day(start)} ${time(start)} - ${day(end)} ${time(end)}"
    }
    val repeat = mapOf("weekly" to "every_week", "monthly" to "every_month")[it.recurrence]
    val until = it.recurrenceUntil?.let { u -> " " + s("until", "date" to LocalDate.parse(u).format(longDay)) } ?: ""
    return text.capitalized() + (if (repeat != null) " · ${s(repeat)}$until" else "")
}

// Item details

@Composable
fun ItemViewDialog(
    vm: AppViewModel,
    item: Occurrence,
    group: Group,
    readOnly: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onRecycle: () -> Unit,
    onChanged: () -> Unit,
    onChecked: (List<Int>) -> Unit,
) {
    val s = LocalStrings.current
    var confirmDelete by remember { mutableStateOf(false) }
    val lines = if (item.kind == "list" && item.description.isNotEmpty()) item.description.split("\n") else emptyList()
    val canToggle = item.canCheck && !readOnly

    fun toggle(line: Int, checked: Boolean) {
        val before = item.checked
        onChecked(if (checked) before + line else before - line)
        vm.launch(onError = { onChecked(before) }) {
            onChecked(vm.repo.check(item.id, item.start.take(10), line, lines[line], checked))
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(12.dp), color = Color.White, modifier = Modifier.fillMaxWidth(0.94f)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(parseColor(item.color)))
                        Spacer(Modifier.width(8.dp))
                        Text(item.title, Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        if (!readOnly) IconButton(onClick = onRecycle) { Icon(Icons.Default.Refresh, s("recycle")) }
                        if (item.hidden) HiddenBadge(s("hidden_badge"))
                    }
                    Text(whenText(item, s), fontSize = 14.sp, color = Palette.Stone500)
                    Text(s("created_by", "name" to memberName(group, item.creatorId, s)), fontSize = 14.sp, color = Palette.Stone500)
                }
                if (item.description.isNotEmpty() && item.kind != "list") Text(item.description, fontSize = 14.sp)
                if (lines.isNotEmpty()) Column {
                    lines.forEachIndexed { i, line ->
                        val text = line.drop(1).trim()
                        if (text.isEmpty()) return@forEachIndexed
                        val checked = i in item.checked
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = canToggle) { toggle(i, !checked) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked, onCheckedChange = if (canToggle) { c -> toggle(i, c) } else null, enabled = canToggle,
                                colors = CheckboxDefaults.colors(checkedColor = Palette.Contrast, checkmarkColor = Color.White),
                            )
                            Text(text, fontSize = 14.sp, color = if (checked) Palette.Stone300 else Palette.Contrast)
                        }
                    }
                }
                if (item.people.isNotEmpty()) Column {
                    Label(s(if (item.kind == "task") "assigned_to" else "participants"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item.people.forEach { id ->
                            Text(
                                memberName(group, id, s), fontSize = 14.sp,
                                modifier = Modifier.clip(CircleShape).background(Palette.Primary).border(1.dp, Palette.Contrast, CircleShape).padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (!readOnly && item.canEdit) TextButton(onClick = { confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = Palette.Red)) { Text(s("delete")) }
                    if (!readOnly && item.kind == "task") Button(
                        onClick = { vm.launch { vm.repo.setDone(item.id, item.start.take(10), !item.done); onChanged() } },
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.Contrast),
                    ) { Text(s(if (item.done) "mark_not_done" else "mark_done")) }
                    TextButton(onClick = onDismiss) { Text(s("close")) }
                    if (!readOnly && item.canEdit) Button(onClick = onEdit) { Text(s("edit")) }
                }
            }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        containerColor = Color.White,
        text = { Text(s(if (item.recurrence == "none") "confirm_delete_item" else "confirm_delete_series")) },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                vm.launch { vm.repo.deleteItem(item.id); onChanged() }
            }, colors = ButtonDefaults.textButtonColors(contentColor = Palette.Red)) { Text(s("delete")) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(s("cancel")) } },
    )
}

// Item form

/** Form state for a new item, or an edit of [source]. */
class ItemForm private constructor(val source: Occurrence?) {
    /** The item being edited; null for a new one (also after recycling). */
    var editing by mutableStateOf(source)
    var kind by mutableStateOf("task")
    var title by mutableStateOf("")
    var allDay by mutableStateOf(true)
    var startDate by mutableStateOf(LocalDate.now())
    var startTime by mutableStateOf(LocalTime.of(9, 0))
    var endDate by mutableStateOf(LocalDate.now())
    var endTime by mutableStateOf(LocalTime.of(10, 0))
    var categoryId by mutableStateOf<Int?>(null)
    var recurrence by mutableStateOf("none")
    var monthlyMode by mutableStateOf("date")
    var description by mutableStateOf(TextFieldValue(""))
    var people by mutableStateOf(setOf<Int>())
    var hidden by mutableStateOf(false)
    private var marker = '-'

    companion object {
        fun create(it: Occurrence?, day: LocalDate, hour: Int?): ItemForm = ItemForm(it).apply {
            val timed = it == null && hour != null
            kind = it?.kind ?: if (timed) "event" else "task"
            title = it?.title ?: ""
            allDay = it?.allDay ?: !timed
            val seriesStart = it?.let { o -> LocalDateTime.parse(o.seriesStart) }
            val seriesEnd = it?.let { o -> LocalDateTime.parse(o.seriesEnd) }
            startDate = seriesStart?.toLocalDate() ?: day
            startTime = seriesStart?.toLocalTime() ?: LocalTime.of(if (timed) hour!! else 9, 0)
            endDate = seriesEnd?.toLocalDate() ?: day
            endTime = seriesEnd?.toLocalTime() ?: when {
                timed && hour == 23 -> LocalTime.of(23, 59)
                timed -> LocalTime.of(hour!! + 1, 0)
                else -> LocalTime.of(10, 0)
            }
            categoryId = it?.categoryId
            recurrence = if (it?.recurrenceUntil != null) "none" else it?.recurrence ?: "none"
            monthlyMode = it?.monthlyMode ?: "date"
            description = TextFieldValue(it?.description ?: "")
            people = it?.people?.toSet() ?: emptySet()
            hidden = it?.hidden ?: false
        }
    }

    fun changeKind(k: String) {
        kind = k
        if (k != "event") allDay = true
        if (k == "list") description = normalizeList(description, false)
    }

    fun changeStartDate(d: LocalDate) {
        startDate = d
        if (endDate < d) endDate = d
    }

    /** The form becomes a new item for today (timed: 00:00 to 01:00); a list drops its checked lines. */
    fun recycle() {
        val src = editing
        editing = null
        if (kind == "list" && src?.kind == "list") {
            val saved = src.description.split("\n")
            val done = src.checked.mapNotNull { saved.getOrNull(it)?.drop(1)?.trim() }.toMutableList()
            val kept = description.text.split("\n").filter { line ->
                val i = done.indexOf(line.drop(1).trim())
                if (i >= 0) done.removeAt(i)
                i < 0
            }
            description = TextFieldValue(kept.joinToString("\n"))
        }
        startDate = LocalDate.now()
        endDate = startDate
        startTime = LocalTime.MIDNIGHT
        endTime = LocalTime.of(1, 0)
    }

    /**
     * Description edits. Lists: every line starts with the same marker, Enter starts a new marked line.
     * Other kinds, when the group's auto list option is on: a line starting with a marker continues on Enter.
     */
    fun changeDescription(new: TextFieldValue, autoList: Boolean) {
        if (new.text.length > Validation.ITEM_DESCRIPTION_MAX && new.text.length > description.text.length) return
        val old = description
        val text = old.text
        val (selStart, selEnd) = old.selection.min to old.selection.max
        var value = new
        val newline = new.selection.collapsed && new.selection.start == selStart + 1 &&
            new.text == text.substring(0, selStart) + "\n" + text.substring(selEnd)
        if (newline && kind == "list" && text.isNotEmpty()) {
            val insert = "\n${text[0]} "
            value = TextFieldValue(text.substring(0, selStart) + insert + text.substring(selEnd), TextRange(selStart + insert.length))
        } else if (newline && kind != "list" && autoList) {
            val lineStart = text.lastIndexOf('\n', selStart - 1) + 1
            val line = text.substring(lineStart, selStart)
            val marker = Regex("^\\s*[-*!?+]\\s*").find(line)?.value
            if (marker != null) {
                val lineEnd = text.indexOf('\n', selEnd).let { if (it < 0) text.length else it }
                val empty = marker == line && text.substring(selEnd, lineEnd).isBlank()
                value = if (empty) {
                    // Enter on an empty list line ends the list
                    TextFieldValue(text.substring(0, lineStart) + text.substring(selStart), TextRange(lineStart))
                } else {
                    TextFieldValue(text.substring(0, selStart) + "\n" + marker + text.substring(selEnd), TextRange(selStart + 1 + marker.length))
                }
            }
        }
        if (kind == "list") value = normalizeList(value, value.text.length < text.length)
        description = value
    }

    /**
     * Every line of a list starts with the same marker, which can only be removed when it is the whole description.
     * Deleting the marker of a line joins it to the line above; typed or pasted lines without a marker get one.
     */
    private fun normalizeList(input: TextFieldValue, deleting: Boolean): TextFieldValue {
        val value = input.text
        val caret = input.selection.start
        if (value.isEmpty()) return input
        val m = if (value[0] in MARKERS) value[0] else marker
        var pos = 0
        var shift = 0
        val lines = mutableListOf<String>()
        val all = value.split("\n")
        all.forEachIndexed { i, line ->
            val start = pos
            pos += line.length + 1
            when {
                line.isNotEmpty() && line[0] in MARKERS -> lines += m + line.substring(1)
                deleting && lines.isNotEmpty() -> {
                    if (caret >= start) shift -= 1
                    lines[lines.lastIndex] = lines.last() + line
                }
                deleting && line.isEmpty() && i < all.lastIndex -> {
                    if (caret >= start) shift -= 1 // emptied first line: the next line moves up
                }
                else -> {
                    val prefix = m + if (line.isNotEmpty() && line[0].isWhitespace()) "" else " "
                    if (caret >= start) shift += prefix.length
                    lines += prefix + line
                }
            }
        }
        marker = m
        val fixed = lines.joinToString("\n")
        if (fixed == value) return input
        return TextFieldValue(fixed, TextRange((caret + shift).coerceIn(0, fixed.length)))
    }

    fun body(): ItemBody = ItemBody(
        kind = kind,
        title = title.trim(),
        description = description.text,
        allDay = allDay,
        start = "${startDate}T${if (allDay) "00:00" else startTime.format(HH_MM)}",
        end = "${endDate}T${if (allDay) "00:00" else endTime.format(HH_MM)}",
        categoryId = categoryId,
        recurrence = recurrence,
        monthlyMode = monthlyMode,
        people = people.toList(),
        hidden = hidden,
        occurrence = editing?.start?.take(10),
    )
}

@Composable
fun ItemFormDialog(vm: AppViewModel, form: ItemForm, group: Group, onCancel: () -> Unit, onSaved: () -> Unit) {
    val s = LocalStrings.current
    val context = LocalContext.current
    var saving by remember { mutableStateOf(false) }
    var hiddenError by remember { mutableStateOf(false) }
    val editing = form.editing
    val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(s.locale)

    fun pickDate(initial: LocalDate, onPick: (LocalDate) -> Unit) {
        DatePickerDialog(context, { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
    }

    fun pickTime(initial: LocalTime, onPick: (LocalTime) -> Unit) {
        TimePickerDialog(context, { _, h, m -> onPick(LocalTime.of(h, m)) }, initial.hour, initial.minute, true).show()
    }

    fun save() {
        // A hidden block is only seen by its participants, so it needs some
        if (form.hidden && form.people.isEmpty()) {
            hiddenError = true
            return
        }
        saving = true
        vm.launch(onError = { saving = false }) {
            val body = form.body()
            if (editing != null) vm.repo.updateItem(editing.id, body) else vm.repo.createItem(group.id, body)
            onSaved()
        }
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(12.dp), color = Color.White, modifier = Modifier.fillMaxWidth(0.94f).imePadding()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s("${if (editing != null) "edit" else "new"}_${form.kind}"), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        if (editing != null) IconButton(onClick = form::recycle) { Icon(Icons.Default.Refresh, s("recycle")) }
                    }
                    if (editing != null) Text(s("created_by", "name" to memberName(group, editing.creatorId, s)), fontSize = 14.sp, color = Palette.Stone500)
                }
                val kinds = listOf("task", "event", "list")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    kinds.forEachIndexed { i, k ->
                        SegmentedButton(selected = form.kind == k, onClick = { form.changeKind(k) }, shape = SegmentedButtonDefaults.itemShape(i, kinds.size), icon = {}) {
                            Text(s(k), fontSize = 13.sp)
                        }
                    }
                }
                OutlinedTextField(form.title, { form.title = it.take(200) }, label = { Text(s("title")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (form.kind == "event") Row(Modifier.clickable { form.allDay = !form.allDay }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(form.allDay, { form.allDay = it }, colors = CheckboxDefaults.colors(checkedColor = Palette.Contrast, checkmarkColor = Color.White))
                    Text(s("all_day"), fontSize = 14.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Label(s("start"))
                        PickerField(form.startDate.format(dateFormat)) { pickDate(form.startDate, form::changeStartDate) }
                        if (!form.allDay) PickerField(form.startTime.format(HH_MM)) { pickTime(form.startTime) { form.startTime = it } }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Label(s("end"))
                        PickerField(form.endDate.format(dateFormat)) { pickDate(form.endDate) { form.endDate = if (it < form.startDate) form.startDate else it } }
                        if (!form.allDay) PickerField(form.endTime.format(HH_MM)) { pickTime(form.endTime) { form.endTime = it } }
                    }
                }
                Column {
                    Label(s("color"))
                    Select(form.categoryId, listOf<Pair<Int?, String>>(null to s("default")) + group.categories.map { it.id to it.name }, { form.categoryId = it }, Modifier.fillMaxWidth())
                }
                if (group.members.isNotEmpty()) Column {
                    Label(s(if (form.kind == "task") "assigned_to" else "participants"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.members.forEach { m ->
                            val selected = m.id in form.people
                            FilterChip(
                                selected = selected,
                                onClick = { form.people = if (selected) form.people - m.id else form.people + m.id; hiddenError = false },
                                label = { Text(m.displayName) },
                                shape = CircleShape,
                            )
                        }
                    }
                }
                Column {
                    Row(Modifier.clickable { form.hidden = !form.hidden; hiddenError = false }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(form.hidden, { form.hidden = it; hiddenError = false }, colors = CheckboxDefaults.colors(checkedColor = Palette.Contrast, checkmarkColor = Color.White))
                        Text(s("hide"), fontSize = 14.sp)
                    }
                    Text(s("hide_sub"), fontSize = 12.sp, color = Palette.Stone500)
                    if (hiddenError) Text(s("error_hidden_people"), fontSize = 14.sp, color = Palette.Red, modifier = Modifier.padding(top = 4.dp))
                }
                Column {
                    Label(s("repeat"))
                    Select(form.recurrence, listOf("none" to s("never"), "weekly" to s("every_week"), "monthly" to s("every_month")), { form.recurrence = it }, Modifier.fillMaxWidth())
                }
                if (form.recurrence == "monthly") Column {
                    val d = form.startDate
                    val weekday = d.dayOfWeek.getDisplayName(TextStyle.FULL, s.locale)
                    listOf(
                        "date" to s("mode_date", "n" to d.dayOfMonth),
                        "weekday" to s("mode_weekday", "n" to s.ordinal((d.dayOfMonth - 1) / 7), "day" to weekday),
                    ).forEach { (mode, label) ->
                        Row(Modifier.fillMaxWidth().clickable { form.monthlyMode = mode }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(form.monthlyMode == mode, { form.monthlyMode = mode })
                            Text(label, fontSize = 14.sp)
                        }
                    }
                }
                Column {
                    OutlinedTextField(
                        form.description, { form.changeDescription(it, group.autoList) },
                        label = { Text(s("description")) }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                    )
                    if (form.kind == "list") Text(s("list_hint"), fontSize = 12.sp, color = Palette.Stone500, modifier = Modifier.padding(top = 4.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton(onClick = onCancel) { Text(s("cancel")) }
                    Button(onClick = ::save, enabled = !saving && form.title.isNotBlank()) { Text(s("save")) }
                }
            }
        }
    }
}

@Composable
private fun PickerField(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        text, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().clip(shape).border(1.dp, Palette.Stone300, shape).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
    )
}

/** Red "!" shown on a hidden block (only its participants see it). */
@Composable
private fun HiddenBadge(description: String) {
    Box(
        Modifier.size(20.dp).clip(CircleShape).background(Palette.Red).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text("!", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
