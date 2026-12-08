@file:OptIn(ExperimentalMaterial3Api::class)

package fr.creafriendly.groupcalendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.creafriendly.groupcalendar.AppViewModel
import fr.creafriendly.groupcalendar.Screen
import fr.creafriendly.groupcalendar.data.Group
import fr.creafriendly.groupcalendar.data.Occurrence
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlin.math.abs
import kotlin.math.max

private const val HOUR = 48 // dp per hour in the week grid, like the web app
private val LABEL_WIDTH = 40.dp

enum class CalView { week, month, year }

fun weekStart(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value - 1).toLong())

fun range(view: CalView, cursor: LocalDate): Pair<LocalDate, LocalDate> = when (view) {
    CalView.week -> weekStart(cursor) to weekStart(cursor).plusDays(6)
    CalView.month -> {
        val month = YearMonth.from(cursor)
        weekStart(month.atDay(1)) to weekStart(month.atEndOfMonth()).plusDays(6)
    }
    CalView.year -> LocalDate.of(cursor.year, 1, 1) to LocalDate.of(cursor.year, 12, 31)
}

fun String.capitalized() = replaceFirstChar { it.uppercase() }

@Composable
fun CalendarScreen(vm: AppViewModel, groupId: Int) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ui", 0) }
    var group by remember { mutableStateOf<Group?>(null) }
    var view by remember { mutableStateOf(runCatching { CalView.valueOf(prefs.getString("view", "week")!!) }.getOrDefault(CalView.week)) }
    var cursor by remember { mutableStateOf(LocalDate.now()) }
    var items by remember { mutableStateOf<List<Occurrence>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var viewing by remember { mutableStateOf<Occurrence?>(null) }
    var form by remember { mutableStateOf<ItemForm?>(null) }
    val readOnly = vm.offline

    LaunchedEffect(vm.refreshTick) {
        vm.launch { group = vm.repo.group(groupId) }
        // Keep the coming year available offline
        vm.launch { if (!vm.offline) runCatching { vm.repo.occurrences(groupId, LocalDate.now().minusDays(40), LocalDate.now().plusDays(359)) } }
    }
    LaunchedEffect(view, cursor, reload, vm.refreshTick) {
        val (start, end) = range(view, cursor)
        loading = true
        vm.launch(onError = { loading = false }) {
            items = vm.repo.occurrences(groupId, start, end)
            loading = false
        }
    }

    fun setView(v: CalView) {
        view = v
        prefs.edit().putString("view", v.name).apply()
    }

    fun shift(dir: Long) {
        cursor = when (view) {
            CalView.week -> cursor.plusWeeks(dir)
            CalView.month -> cursor.withDayOfMonth(1).plusMonths(dir)
            CalView.year -> LocalDate.of(cursor.year + dir.toInt(), 1, 1)
        }
    }

    fun newItem(day: LocalDate, hour: Int? = null) {
        if (!readOnly) form = ItemForm.create(null, day, hour)
    }

    val byDay = remember(items) {
        val map = HashMap<LocalDate, MutableList<Occurrence>>()
        for (it in items) {
            var d = it.startDay
            while (!d.isAfter(it.endDay)) {
                map.getOrPut(d) { mutableListOf() }.add(it)
                d = d.plusDays(1)
            }
        }
        map
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(group?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
                    actions = {
                        IconButton(onClick = { reload++ }) { Icon(Icons.Default.Refresh, s("refresh")) }
                        IconButton(onClick = { vm.navigate(Screen.Settings(groupId)) }) { Icon(Icons.Default.Settings, s("settings")) }
                    },
                )
                OfflineBanner(vm.offline)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Palette.Accent) else Spacer(Modifier.height(2.dp))
            }
        },
        floatingActionButton = {
            if (!readOnly) FloatingActionButton(onClick = {
                val (start, end) = range(view, cursor)
                val today = LocalDate.now()
                newItem(if (!today.isBefore(start) && !today.isAfter(end)) today else if (view == CalView.month) cursor.withDayOfMonth(1) else start)
            }) { Icon(Icons.Default.Add, s("new")) }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    CalView.entries.forEachIndexed { i, v ->
                        SegmentedButton(
                            selected = view == v,
                            onClick = { setView(v) },
                            shape = SegmentedButtonDefaults.itemShape(i, CalView.entries.size),
                            icon = {},
                        ) { Text(s(v.name), fontSize = 13.sp, maxLines = 1) }
                    }
                }
                TextButton(onClick = { cursor = LocalDate.now() }) { Text(s("today")) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { shift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, s("previous")) }
                Text(periodTitle(view, cursor, s), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, textAlign = TextAlign.Center)
                IconButton(onClick = { shift(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, s("next")) }
            }
            var drag by remember { mutableStateOf(0f) }
            Box(
                Modifier.weight(1f).fillMaxWidth().pointerInput(view) {
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = { if (abs(drag) > 150) shift(if (drag < 0) 1 else -1) },
                        onHorizontalDrag = { _, amount -> drag += amount },
                    )
                },
            ) {
                val (start) = range(view, cursor)
                when (view) {
                    CalView.week -> WeekView(start, byDay, readOnly, onItem = { viewing = it }, onNew = ::newItem)
                    CalView.month -> MonthView(cursor, byDay,
                        onItem = { viewing = it },
                        onDay = { if (readOnly) { cursor = it; setView(CalView.week) } else newItem(it) },
                        onMore = { cursor = it; setView(CalView.week) })
                    CalView.year -> YearView(cursor.year, byDay,
                        onDay = { cursor = it; setView(CalView.week) },
                        onMonth = { cursor = LocalDate.of(cursor.year, it, 1); setView(CalView.month) })
                }
            }
        }
    }

    val g = group
    viewing?.let { item ->
        if (g != null) ItemViewDialog(
            vm = vm, item = item, group = g, readOnly = readOnly,
            onDismiss = { viewing = null },
            onEdit = { viewing = null; form = ItemForm.create(item, item.startDay, null) },
            onRecycle = { viewing = null; form = ItemForm.create(item, item.startDay, null).also { it.recycle() } },
            onChanged = { viewing = null; reload++ },
            onChecked = { checked ->
                items = items.map { o -> if (o.id == item.id && (item.recurrence == "none" || o.start == item.start)) o.copy(checked = checked) else o }
                viewing = item.copy(checked = checked)
            },
        )
    }
    form?.let { f ->
        if (g != null) ItemFormDialog(
            vm = vm, form = f, group = g,
            onCancel = { form = null; f.source?.let { src -> if (f.editing != null) viewing = items.firstOrNull { it.id == src.id && it.start == src.start } ?: src } },
            onSaved = { form = null; reload++ },
        )
    }
}

private fun periodTitle(view: CalView, cursor: LocalDate, s: Strings): String = when (view) {
    CalView.year -> cursor.year.toString()
    CalView.month -> "${cursor.month.getDisplayName(TextStyle.FULL_STANDALONE, s.locale).capitalized()} ${cursor.year}"
    CalView.week -> {
        val (start, end) = range(view, cursor)
        val short = DateTimeFormatter.ofPattern("d MMM", s.locale)
        "${start.format(short)} - ${end.format(short)} ${end.year}"
    }
}

private fun dayShort(d: LocalDate, s: Strings) = d.dayOfWeek.getDisplayName(TextStyle.SHORT, s.locale).capitalized()

/** Item colors: filled with its category color, or outlined (text in the same color) once done. */
@Composable
private fun ItemChip(it: Occurrence, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val color = parseColor(it.color)
    val shape = RoundedCornerShape(4.dp)
    val done = it.isDone()
    Box(
        modifier.fillMaxWidth().clip(shape).background(if (done) Color.Transparent else color).border(2.dp, color, shape)
            .clickable(onClick = onClick).padding(horizontal = 3.dp, vertical = 1.dp),
    ) {
        Text(
            (if (it.allDay) "" else it.start.substring(11, 16) + " ") + it.title,
            fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (done) color else textColorOn(it.color),
        )
    }
}

@Composable
private fun DayNumber(d: LocalDate, fontSize: Int = 13) {
    val today = d == LocalDate.now()
    Text(
        d.dayOfMonth.toString(),
        fontWeight = FontWeight.SemiBold, fontSize = fontSize.sp,
        modifier = if (today) Modifier.clip(CircleShape).background(Palette.Accent).padding(horizontal = 6.dp) else Modifier.padding(horizontal = 2.dp),
    )
}

private data class Segment(val it: Occurrence, val start: Long, val end: Long, var lane: Int = 0, var lanes: Int = 1)

private fun minutes(dt: LocalDateTime) = dt.toEpochSecond(ZoneOffset.UTC) / 60

/** Timed parts of one day, with side by side lanes for overlapping events (same rules as the web app). */
private fun daySegments(items: List<Occurrence>, day: LocalDate): List<Segment> {
    val dayStart = minutes(day.atStartOfDay())
    val dayEnd = minutes(day.plusDays(1).atStartOfDay())
    val segments = items.filter { !it.allDay }
        .map { Segment(it, max(minutes(it.startDt), dayStart), minOf(minutes(it.endDt), dayEnd)) }
        .filter { it.start < dayEnd && (it.end > it.start || minutes(it.it.startDt) >= dayStart) }
        .sortedBy { it.start }
    val lanes = mutableListOf<Long>()
    for (seg in segments) {
        var lane = lanes.indexOfFirst { it <= seg.start }
        if (lane < 0) { lanes.add(0); lane = lanes.lastIndex }
        seg.lane = lane
        lanes[lane] = max(seg.end, seg.start + 30)
    }
    segments.forEach { it.lanes = lanes.size }
    return segments
}

/** Red line at the current time in today's column. */
@Composable
private fun NowLine(top: Float) {
    Box(Modifier.offset(y = top.dp - 1.dp).fillMaxWidth().height(2.dp).background(NowRed))
    Box(Modifier.offset(x = (-4).dp, y = top.dp - 4.dp).size(8.dp).clip(CircleShape).background(NowRed))
}

private val NowRed = Color(0xFFEF4444)

@Composable
private fun WeekView(start: LocalDate, byDay: Map<LocalDate, List<Occurrence>>, readOnly: Boolean, onItem: (Occurrence) -> Unit, onNew: (LocalDate, Int?) -> Unit) {
    val s = LocalStrings.current
    val days = (0L..6L).map { start.plusDays(it) }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(Unit) { scroll.scrollTo(with(density) { (7 * HOUR).dp.roundToPx() }) }
    // Current time, refreshed every minute for the red line and past events
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = LocalDateTime.now() } }
    val lineColor = Palette.Stone200
    val leftLine = Modifier.drawBehind { drawLine(lineColor, Offset(0f, 0f), Offset(0f, size.height), 1f) }

    Surface(shape = RoundedCornerShape(10.dp), color = Color.White, modifier = Modifier.fillMaxSize().border(1.dp, Palette.Stone200, RoundedCornerShape(10.dp))) {
        Column {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Spacer(Modifier.width(LABEL_WIDTH))
                days.forEach { d ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(dayShort(d, s), fontSize = 11.sp, color = Palette.Stone500, maxLines = 1)
                        DayNumber(d)
                    }
                }
            }
            HorizontalDivider(color = lineColor)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Spacer(Modifier.width(LABEL_WIDTH))
                days.forEach { d ->
                    Column(
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = 30.dp).then(leftLine)
                            .clickable(enabled = !readOnly) { onNew(d, null) }.padding(1.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        byDay[d].orEmpty().filter { it.allDay }.forEach { ItemChip(it) { onItem(it) } }
                    }
                }
            }
            HorizontalDivider(color = lineColor)
            Row(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)) {
                Column(Modifier.width(LABEL_WIDTH)) {
                    repeat(24) { h ->
                        Box(Modifier.fillMaxWidth().height(HOUR.dp)) {
                            if (h > 0) Text("%02d:00".format(h), fontSize = 10.sp, color = Palette.Stone400, modifier = Modifier.align(Alignment.TopEnd).padding(end = 4.dp, top = 1.dp))
                        }
                    }
                }
                days.forEach { d ->
                    BoxWithConstraints(Modifier.weight(1f).height((24 * HOUR).dp).then(leftLine)) {
                        Column {
                            repeat(24) { h ->
                                Box(
                                    Modifier.fillMaxWidth().height(HOUR.dp)
                                        .drawBehind { drawLine(lineColor, Offset(0f, 0f), Offset(size.width, 0f), 1f) }
                                        .clickable(enabled = !readOnly) { onNew(d, h) },
                                )
                            }
                        }
                        val dayStart = minutes(d.atStartOfDay())
                        daySegments(byDay[d].orEmpty(), d).forEach { seg ->
                            val laneWidth = maxWidth / seg.lanes
                            val top = (seg.start - dayStart) / 60f * HOUR
                            val height = max((seg.end - seg.start) / 60f * HOUR, 18f)
                            val color = parseColor(seg.it.color)
                            val shape = RoundedCornerShape(4.dp)
                            val done = seg.it.isDone(now)
                            Box(
                                Modifier.offset(x = laneWidth * seg.lane, y = top.dp).width(laneWidth).height(height.dp)
                                    .clip(shape).background(if (done) Color.White else color).border(2.dp, color, shape)
                                    .clickable { onItem(seg.it) }.padding(horizontal = 2.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    "${seg.it.start.substring(11, 16)} ${seg.it.title}",
                                    fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Medium, overflow = TextOverflow.Clip,
                                    color = if (done) color else textColorOn(seg.it.color),
                                )
                            }
                        }
                        if (d == now.toLocalDate()) NowLine((now.hour + now.minute / 60f) * HOUR)
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthView(cursor: LocalDate, byDay: Map<LocalDate, List<Occurrence>>, onItem: (Occurrence) -> Unit, onDay: (LocalDate) -> Unit, onMore: (LocalDate) -> Unit) {
    val s = LocalStrings.current
    val (start, end) = range(CalView.month, cursor)
    val weeks = generateSequence(start) { it.plusWeeks(1) }.takeWhile { !it.isAfter(end) }.toList()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 88.dp)) {
        Column(
            Modifier.clip(RoundedCornerShape(10.dp)).background(Palette.Stone200).border(1.dp, Palette.Stone200, RoundedCornerShape(10.dp)),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                (0L..6L).forEach { i ->
                    Text(
                        dayShort(start.plusDays(i), s), Modifier.weight(1f).background(Color.White).padding(vertical = 6.dp),
                        fontSize = 11.sp, color = Palette.Stone500, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 1,
                    )
                }
            }
            weeks.forEach { week ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    (0L..6L).map { week.plusDays(it) }.forEach { d ->
                        val dayItems = byDay[d].orEmpty()
                        val muted = d.month != cursor.month
                        Column(
                            Modifier.weight(1f).fillMaxHeight().heightIn(min = 84.dp).background(Color.White).clickable { onDay(d) }.padding(2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Box(Modifier.alpha(if (muted) 0.35f else 1f)) { DayNumber(d, 12) }
                            dayItems.take(3).forEach { ItemChip(it) { onItem(it) } }
                            if (dayItems.size > 3) Text(
                                s("more", "n" to dayItems.size - 3), fontSize = 10.sp, color = Palette.Stone500,
                                modifier = Modifier.clickable { onMore(d) }.padding(horizontal = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YearView(year: Int, byDay: Map<LocalDate, List<Occurrence>>, onDay: (LocalDate) -> Unit, onMonth: (Int) -> Unit) {
    val s = LocalStrings.current
    val monday = LocalDate.of(2024, 1, 1)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        contentPadding = PaddingValues(bottom = 88.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items((1..12).toList()) { m ->
            val month = YearMonth.of(year, m)
            val cells: List<LocalDate?> = List(month.atDay(1).dayOfWeek.value - 1) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
            Surface(shape = RoundedCornerShape(10.dp), color = Color.White, modifier = Modifier.border(1.dp, Palette.Stone200, RoundedCornerShape(10.dp))) {
                Column(Modifier.padding(8.dp)) {
                    Text(
                        month.month.getDisplayName(TextStyle.FULL_STANDALONE, s.locale).capitalized(),
                        fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clickable { onMonth(m) }.padding(bottom = 4.dp),
                    )
                    Row {
                        (0L..6L).forEach { i ->
                            Text(dayShort(monday.plusDays(i), s).take(1), Modifier.weight(1f), fontSize = 9.sp, color = Palette.Stone400, textAlign = TextAlign.Center)
                        }
                    }
                    cells.chunked(7).forEach { week ->
                        Row {
                            for (i in 0 until 7) {
                                val d = week.getOrNull(i)
                                if (d == null) {
                                    Spacer(Modifier.weight(1f))
                                    continue
                                }
                                val today = d == LocalDate.now()
                                Column(
                                    Modifier.weight(1f).clip(RoundedCornerShape(3.dp)).background(if (today) Palette.Accent else Color.Transparent)
                                        .clickable { onDay(d) }.padding(vertical = 1.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(d.dayOfMonth.toString(), fontSize = 10.sp, fontWeight = if (today) FontWeight.SemiBold else FontWeight.Normal)
                                    val dot = byDay[d]?.firstOrNull()?.color
                                    Box(Modifier.size(4.dp).clip(CircleShape).background(if (dot != null) parseColor(dot) else Color.Transparent))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
