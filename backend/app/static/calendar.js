const G = window.GROUP;
const LANG = document.documentElement.lang;
const format = (options) => new Intl.DateTimeFormat(LANG, options).format;
const capitalize = (s) => s[0].toUpperCase() + s.slice(1);
const DAYS = [...Array(7)].map((_, i) => capitalize(format({ weekday: "short" })(new Date(2024, 0, 1 + i))));
const WEEKDAYS = [...Array(7)].map((_, i) => format({ weekday: "long" })(new Date(2024, 0, 1 + i)));
const MONTHS = [...Array(12)].map((_, i) => capitalize(format({ month: "long" })(new Date(2024, i, 1))));
const short = format({ day: "numeric", month: "short" });
const longDay = format({ weekday: "long", day: "numeric", month: "long" });

const calendar = document.getElementById("calendar");
const dialog = document.getElementById("item-dialog");
const form = document.getElementById("item-form");
const view = document.getElementById("item-view");
const f = form.elements;
const HOUR = 48; // px per hour in the week grid, matches h-12
const state = { view: localStorage.getItem("view") || "week", cursor: new Date(), items: [], editing: null, marker: "-" };
const MARKERS = "-*+?!";

// Date helpers (local time)
const pad = (n) => String(n).padStart(2, "0");
const iso = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const parseDay = (s) => new Date(+s.slice(0, 4), +s.slice(5, 7) - 1, +s.slice(8, 10));
const addDays = (d, n) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + n);
const weekStart = (d) => addDays(d, -((d.getDay() + 6) % 7));
const weekday = (d) => (d.getDay() + 6) % 7;
const isToday = (d) => iso(d) === iso(new Date());

function range() {
  const c = state.cursor;
  if (state.view === "week") return [weekStart(c), addDays(weekStart(c), 6)];
  if (state.view === "month") return [weekStart(new Date(c.getFullYear(), c.getMonth(), 1)), addDays(weekStart(new Date(c.getFullYear(), c.getMonth() + 1, 0)), 6)];
  return [new Date(c.getFullYear(), 0, 1), new Date(c.getFullYear(), 11, 31)];
}

function title() {
  const c = state.cursor;
  if (state.view === "year") return String(c.getFullYear());
  if (state.view === "month") return `${MONTHS[c.getMonth()]} ${c.getFullYear()}`;
  const [s, e] = range();
  return `${short(s)} - ${short(e)} ${e.getFullYear()}`;
}

async function load() {
  const [s, e] = range();
  const items = await api("GET", `/api/groups/${G.id}/occurrences?start=${iso(s)}&end=${iso(e)}`);
  items.forEach((it, i) => (it.index = i));
  state.items = items;
  render();
}

function itemsByDay() {
  const map = {};
  for (const it of state.items) {
    const end = parseDay(it.end);
    for (let d = parseDay(it.start); d <= end; d = addDays(d, 1)) (map[iso(d)] ||= []).push(it);
  }
  return map;
}

function textColor(hex) {
  const n = parseInt(hex.slice(1), 16);
  return 0.299 * (n >> 16) + 0.587 * ((n >> 8) & 255) + 0.114 * (n & 255) > 150 ? "#4A0000" : "#FFFFFF";
}

// Done: a checked task, a list with every line checked, or an event already over
function isDone(it) {
  if (it.kind === "task") return it.done;
  if (it.kind === "list") {
    const lines = (it.description || "").split("\n").map((line, i) => [line.slice(1).trim(), i]).filter(([text]) => text);
    return lines.length > 0 && lines.every(([, i]) => it.checked.includes(i));
  }
  return it.all_day ? parseDay(it.end) < parseDay(iso(new Date())) : new Date(it.end) < new Date();
}

function colors(it) {
  return isDone(it)
    ? `border-color:${it.color};background:transparent;color:${it.color}`
    : `border-color:${it.color};background:${it.color};color:${textColor(it.color)}`;
}

function chip(it) {
  const time = it.all_day ? "" : `<span class="opacity-75">${it.start.slice(11, 16)}</span> `;
  return `<button type="button" data-item="${it.index}" class="block w-full cursor-pointer truncate rounded-md border-2 px-1.5 py-0.5 text-left text-xs font-medium" style="${colors(it)}">${time}${esc(it.title)}</button>`;
}

// Timed segments of one day, with side by side lanes for overlapping events
function daySegments(items, day) {
  const dayStart = day.getTime();
  const dayEnd = addDays(day, 1).getTime();
  const segments = items
    .filter((it) => !it.all_day)
    .map((it) => ({ it, start: Math.max(new Date(it.start).getTime(), dayStart), end: Math.min(new Date(it.end).getTime(), dayEnd) }))
    .filter((seg) => seg.start < dayEnd && (seg.end > seg.start || new Date(seg.it.start).getTime() >= dayStart))
    .sort((a, b) => a.start - b.start);
  const lanes = [];
  for (const seg of segments) {
    seg.lane = lanes.findIndex((end) => end <= seg.start);
    if (seg.lane < 0) seg.lane = lanes.push(0) - 1;
    lanes[seg.lane] = Math.max(seg.end, seg.start + 30 * 60000);
  }
  return segments.map((seg) => ({ ...seg, lanes: lanes.length }));
}

function timedBlock(seg, day) {
  const top = ((seg.start - day.getTime()) / 3600000) * HOUR;
  const height = Math.max(((seg.end - seg.start) / 3600000) * HOUR, 18);
  const width = 100 / seg.lanes;
  const style = `top:${top}px;height:${height}px;left:${seg.lane * width}%;width:${width}%;${colors(seg.it)}`;
  return `<button type="button" data-item="${seg.it.index}" class="absolute z-10 cursor-pointer overflow-hidden rounded-md border-2 px-1 text-left text-[11px] leading-tight font-medium" style="${style}"><span class="opacity-75">${seg.it.start.slice(11, 16)}</span> ${esc(seg.it.title)}</button>`;
}

// Red line at the current time in today's column
function nowLine() {
  const now = new Date();
  const top = (now.getHours() + now.getMinutes() / 60) * HOUR;
  return `<div class="pointer-events-none absolute right-0 left-0 z-[15] border-t-2 border-red-500" style="top:${top}px"><span class="absolute -top-[5px] -left-[5px] size-2 rounded-full bg-red-500"></span></div>`;
}

function renderWeek(map) {
  const [start] = range();
  const days = DAYS.map((_, i) => addDays(start, i));
  const cols = "grid grid-cols-[2.75rem_repeat(7,minmax(0,1fr))]";
  const head = days.map((d, i) => {
    const num = isToday(d) ? "rounded-full bg-accent px-1.5 font-semibold" : "font-semibold";
    return `<div class="py-2 text-center text-xs"><span class="block text-stone-500">${DAYS[i]}</span><span class="${num}">${d.getDate()}</span></div>`;
  });
  const allDay = days.map((d) => {
    const items = (map[iso(d)] || []).filter((it) => it.all_day);
    return `<div data-day="${iso(d)}" class="flex min-h-8 min-w-0 cursor-pointer flex-col gap-0.5 border-l border-stone-200 p-0.5">${items.map(chip).join("")}</div>`;
  });
  const hours = [...Array(24).keys()];
  const labels = hours.map((h) => `<div class="relative h-12"><span class="absolute -top-2 right-1.5 text-[10px] text-stone-400">${h ? `${pad(h)}:00` : ""}</span></div>`);
  const columns = days.map((d) => {
    const slots = hours.map((h) => `<div data-day="${iso(d)}" data-hour="${h}" class="h-12 cursor-pointer border-t border-stone-200 hover:bg-stone-50"></div>`);
    const blocks = daySegments(map[iso(d)] || [], d).map((seg) => timedBlock(seg, d));
    return `<div class="relative min-w-0 border-l border-stone-200">${slots.join("")}${blocks.join("")}${isToday(d) ? nowLine() : ""}</div>`;
  });
  return `<div id="week-scroll" class="card scrollbar-thin max-h-[70vh] overflow-y-auto">
    <div class="sticky top-0 z-20 bg-white">
      <div class="${cols} border-b border-stone-200"><div></div>${head.join("")}</div>
      <div class="${cols} border-b border-stone-200"><div></div>${allDay.join("")}</div>
    </div>
    <div class="${cols}"><div>${labels.join("")}</div>${columns.join("")}</div>
  </div>`;
}

function renderMonth(map) {
  const [start, end] = range();
  let cells = DAYS.map((n) => `<div class="bg-white py-2 text-center text-xs font-medium text-stone-500">${n}</div>`).join("");
  for (let d = start; d <= end; d = addDays(d, 1)) {
    const items = map[iso(d)] || [];
    const muted = d.getMonth() !== state.cursor.getMonth() ? "text-stone-300" : "";
    const num = isToday(d) ? "self-start rounded-full bg-accent px-1.5 text-xs font-semibold text-contrast" : "px-1 text-xs font-semibold";
    const more = items.length > 3 ? `<button type="button" data-week="${iso(d)}" class="cursor-pointer px-1 text-left text-xs text-stone-500">${tr("more", { n: items.length - 3 })}</button>` : "";
    cells += `<div data-day="${iso(d)}" class="flex min-h-20 min-w-0 cursor-pointer flex-col gap-0.5 bg-white p-1 md:min-h-28 ${muted}">
      <span class="${num}">${d.getDate()}</span>${items.slice(0, 3).map(chip).join("")}${more}
    </div>`;
  }
  return `<div class="grid grid-cols-7 gap-px overflow-hidden rounded-xl border border-stone-200 bg-stone-200">${cells}</div>`;
}

function renderYear(map) {
  const year = state.cursor.getFullYear();
  const months = MONTHS.map((name, m) => {
    let cells = DAYS.map((n) => `<span class="text-[10px] text-stone-400">${n[0]}</span>`).join("");
    cells += "<span></span>".repeat(weekday(new Date(year, m, 1)));
    for (let i = 1; i <= new Date(year, m + 1, 0).getDate(); i++) {
      const d = new Date(year, m, i);
      const color = map[iso(d)]?.[0]?.color || "transparent";
      const today = isToday(d) ? "bg-accent font-semibold" : "hover:bg-stone-100";
      cells += `<button type="button" data-week="${iso(d)}" class="flex cursor-pointer flex-col items-center rounded py-0.5 text-xs ${today}">${i}<span class="size-1 rounded-full" style="background:${color}"></span></button>`;
    }
    return `<div class="card p-3">
      <button type="button" data-month="${m}" class="mb-2 cursor-pointer text-sm font-semibold hover:underline">${name}</button>
      <div class="grid grid-cols-7 gap-0.5 text-center">${cells}</div>
    </div>`;
  });
  return `<div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">${months.join("")}</div>`;
}

function render() {
  document.getElementById("period").textContent = title();
  document.querySelectorAll("[data-view]").forEach((b) => b.setAttribute("aria-pressed", b.dataset.view === state.view));
  const scroll = document.getElementById("week-scroll")?.scrollTop;
  calendar.innerHTML = { week: renderWeek, month: renderMonth, year: renderYear }[state.view](itemsByDay());
  const grid = document.getElementById("week-scroll");
  if (grid) grid.scrollTop = scroll ?? 7 * HOUR;
}

// Keep the current time line moving
setInterval(() => state.view === "week" && render(), 60000);

function setView(view) {
  state.view = view;
  localStorage.setItem("view", view);
  load();
}

function shift(dir) {
  const c = state.cursor;
  if (state.view === "week") state.cursor = addDays(c, 7 * dir);
  else if (state.view === "month") state.cursor = new Date(c.getFullYear(), c.getMonth() + dir, 1);
  else state.cursor = new Date(c.getFullYear() + dir, 0, 1);
  load();
}

// Item details and form

const slot = (name) => dialog.querySelector(`[data-slot=${name}]`);
const memberName = (id) => G.members.find((m) => m.id === id)?.display_name || tr("former_member");

function showPanel(name) {
  view.hidden = name !== "view";
  form.hidden = name !== "form";
}

function when(it) {
  const s = new Date(it.start);
  const e = new Date(it.end);
  const sameDay = iso(s) === iso(e);
  const time = (d) => `${pad(d.getHours())}:${pad(d.getMinutes())}`;
  let text;
  if (it.all_day) text = sameDay ? longDay(s) : `${longDay(s)} - ${longDay(e)}`;
  else if (sameDay) text = `${longDay(s)}, ${time(s)} - ${time(e)}`;
  else text = `${longDay(s)} ${time(s)} - ${longDay(e)} ${time(e)}`;
  const repeat = { weekly: "every_week", monthly: "every_month" }[it.recurrence];
  const until = it.recurrence_until ? ` ${tr("until", { date: longDay(parseDay(it.recurrence_until)) })}` : "";
  return capitalize(text) + (repeat ? ` · ${tr(repeat)}${until}` : "");
}

function openItem(it, day, hour) {
  if (!it) return openForm(null, day, hour);
  state.editing = it;
  slot("view-color").style.background = it.color;
  slot("view-hidden").hidden = !it.hidden;
  slot("view-title").textContent = it.title;
  slot("view-when").textContent = when(it);
  slot("view-creator").textContent = tr("created_by", { name: memberName(it.creator_id) });
  slot("view-description").textContent = it.description;
  slot("view-description").hidden = !it.description || it.kind === "list";
  renderList(it);
  slot("view-people-label").textContent = tr(it.kind === "task" ? "assigned_to" : "participants");
  slot("view-people").innerHTML = it.people
    .map((id) => `<span class="rounded-full border border-contrast bg-primary px-3 py-1 text-sm">${esc(memberName(id))}</span>`)
    .join("");
  slot("view-people-block").hidden = !it.people.length;
  view.querySelector("[data-action=delete]").hidden = !it.can_edit;
  view.querySelector("[data-action=edit]").hidden = !it.can_edit;
  const done = view.querySelector("[data-action=done]");
  done.hidden = it.kind !== "task";
  done.textContent = tr(it.done ? "mark_not_done" : "mark_done");
  showPanel("view");
  if (!dialog.open) dialog.showModal();
}

// Lists: one checkbox per description line, shared by everyone
function renderList(it) {
  const lines = it.kind === "list" && it.description ? it.description.split("\n") : [];
  slot("view-list").innerHTML = lines
    .map((line, i) => {
      const text = line.slice(1).trim();
      if (!text) return "";
      const checked = it.checked.includes(i);
      return `<li><label class="flex items-start gap-2 ${checked ? "text-stone-300" : ""} ${it.can_check ? "cursor-pointer" : ""}">
        <input type="checkbox" data-line="${i}" class="mt-0.5 size-4 shrink-0 accent-contrast" ${checked ? "checked" : ""} ${it.can_check ? "" : "disabled"}>
        <span class="break-words">${esc(text)}</span></label></li>`;
    })
    .join("");
  slot("view-list").hidden = !lines.length;
}

async function toggleLine(input) {
  const it = state.editing;
  const line = +input.dataset.line;
  const update = (checked) => {
    for (const other of state.items.filter((o) => o.id === it.id && (it.recurrence === "none" || o.start === it.start))) other.checked = checked;
    it.checked = checked;
    renderList(it);
    render();
  };
  const before = it.checked;
  update(input.checked ? [...before, line] : before.filter((i) => i !== line));
  try {
    const res = await api("POST", `/api/items/${it.id}/check`, { day: it.start.slice(0, 10), line, text: it.description.split("\n")[line], checked: input.checked });
    update(res.checked);
  } catch {
    update(before);
  }
}

// Every line of a list description starts with the same marker, which can only be removed when it is the whole description.
// Deleting the marker of a line joins it to the line above; typed or pasted lines without a marker get one.
function normalizeList(deleting = false) {
  const input = f.description;
  const { value, selectionStart: caret } = input;
  if (!value) return;
  const marker = MARKERS.includes(value[0]) ? value[0] : state.marker;
  let pos = 0;
  let shift = 0;
  const lines = [];
  value.split("\n").forEach((line, i, all) => {
    const start = pos;
    pos += line.length + 1;
    if (MARKERS.includes(line[0])) return lines.push(marker + line.slice(1));
    if (deleting && lines.length) {
      if (caret >= start) shift -= 1;
      return (lines[lines.length - 1] += line);
    }
    if (deleting && !line && i < all.length - 1) {
      if (caret >= start) shift -= 1;
      return; // emptied first line: the next line moves up
    }
    const prefix = marker + (/^\s/.test(line) ? "" : " ");
    if (caret >= start) shift += prefix.length;
    lines.push(prefix + line);
  });
  state.marker = marker;
  const fixed = lines.join("\n");
  if (fixed === value) return;
  input.value = fixed;
  const at = Math.max(0, caret + shift);
  input.setSelectionRange(at, at);
}

function openForm(it, day = new Date(), hour) {
  state.editing = it;
  state.marker = "-";
  const d = iso(day);
  const timed = !it && hour !== undefined;
  f.kind.value = it?.kind || (timed ? "event" : "task");
  f.title.value = it?.title || "";
  f.all_day.checked = it ? it.all_day : !timed;
  f.start_date.value = it ? it.series_start.slice(0, 10) : d;
  f.start_time.value = it ? it.series_start.slice(11, 16) : `${pad(timed ? +hour : 9)}:00`;
  f.end_date.value = it ? it.series_end.slice(0, 10) : d;
  f.end_time.value = it ? it.series_end.slice(11, 16) : timed && +hour === 23 ? "23:59" : `${pad(timed ? +hour + 1 : 10)}:00`;
  f.category_id.value = it?.category_id ?? "";
  f.recurrence.value = it?.recurrence_until ? "none" : it?.recurrence || "none";
  f.monthly_mode.value = it?.monthly_mode || "date";
  f.description.value = it?.description || "";
  form.querySelectorAll("[name=people]").forEach((cb) => (cb.checked = !!it?.people.includes(+cb.value)));
  f.hidden.checked = !!it?.hidden;
  slot("creator").textContent = it ? tr("created_by", { name: memberName(it.creator_id) }) : "";
  sync();
  showPanel("form");
  if (!dialog.open) dialog.showModal();
}

// Recycle: the form keeps every field but becomes a new item for today (timed: 00:00 to 01:00); a list drops its checked lines
function recycle() {
  const source = state.editing;
  const today = iso(new Date());
  state.editing = null;
  if (f.kind.value === "list" && source?.kind === "list") {
    const saved = source.description.split("\n");
    const done = source.checked.map((i) => saved[i]?.slice(1).trim());
    const kept = f.description.value.split("\n").filter((line) => {
      const i = done.indexOf(line.slice(1).trim());
      return i < 0 || !done.splice(i, 1);
    });
    f.description.value = kept.join("\n");
  }
  f.start_date.value = f.end_date.value = today;
  f.start_time.value = "00:00";
  f.end_time.value = "01:00";
  slot("creator").textContent = "";
  sync();
}

function sync(e) {
  const kind = f.kind.value;
  const task = kind === "task";
  const editing = state.editing;
  if (kind !== "event") f.all_day.checked = true;
  if (kind === "list") normalizeList(e?.inputType?.startsWith("delete"));
  form.querySelector("[data-list-only]").hidden = kind !== "list";
  form.querySelector("[data-action=recycle]").hidden = !editing;
  if (f.end_date.value < f.start_date.value) f.end_date.value = f.start_date.value;
  form.querySelector("[data-event-only]").hidden = kind !== "event";
  form.querySelectorAll("[data-timed]").forEach((el) => {
    el.hidden = f.all_day.checked;
    el.required = !f.all_day.checked;
  });
  form.querySelector("[data-monthly]").hidden = f.recurrence.value !== "monthly";
  slot("hidden-error").hidden = true;
  const start = parseDay(f.start_date.value || iso(new Date()));
  slot("mode-date").textContent = tr("mode_date", { n: start.getDate() });
  slot("mode-weekday").textContent = tr("mode_weekday", { n: window.T.ordinals[Math.floor((start.getDate() - 1) / 7)], day: WEEKDAYS[weekday(start)] });
  slot("heading").textContent = tr(`${editing ? "edit" : "new"}_${kind}`);
  slot("people-label").textContent = tr(task ? "assigned_to" : "participants");
}

async function save(e) {
  e.preventDefault();
  const people = [...form.querySelectorAll("[name=people]:checked")].map((cb) => +cb.value);
  // A hidden block is only seen by its participants, so it needs some
  if (f.hidden.checked && !people.length) {
    slot("hidden-error").hidden = false;
    return;
  }
  const allDay = f.all_day.checked;
  const body = {
    kind: f.kind.value,
    title: f.title.value,
    description: f.description.value,
    all_day: allDay,
    start: `${f.start_date.value}T${allDay ? "00:00" : f.start_time.value}`,
    end: `${f.end_date.value}T${allDay ? "00:00" : f.end_time.value}`,
    category_id: f.category_id.value ? +f.category_id.value : null,
    recurrence: f.recurrence.value,
    monthly_mode: f.monthly_mode.value,
    people,
    hidden: f.hidden.checked,
    occurrence: state.editing?.start.slice(0, 10) ?? null,
  };
  if (state.editing) await api("PATCH", `/api/items/${state.editing.id}`, body);
  else await api("POST", `/api/groups/${G.id}/items`, body);
  dialog.close();
  load();
}

async function action(e) {
  const it = state.editing;
  const name = e.target.closest("[data-action]")?.dataset.action;
  if (name === "edit") return openForm(it);
  if (name === "recycle") {
    if (form.hidden) openForm(it);
    return recycle();
  }
  if (name === "cancel") return it ? openItem(it) : dialog.close();
  if (name === "delete") {
    if (!confirm(tr(it.recurrence === "none" ? "confirm_delete_item" : "confirm_delete_series"))) return;
    await api("DELETE", `/api/items/${it.id}`);
  } else if (name === "done") {
    await api("POST", `/api/items/${it.id}/done`, { day: it.start.slice(0, 10), done: !it.done });
  } else return;
  dialog.close();
  load();
}

// Events

form.addEventListener("input", sync);
dialog.addEventListener("change", (e) => e.target.matches("[data-line]") && toggleLine(e.target));
// In a list, Enter always starts a new line with the list marker
f.description.addEventListener("keydown", (e) => {
  if (e.key !== "Enter" || e.shiftKey || e.isComposing || f.kind.value !== "list") return;
  e.preventDefault();
  const { selectionStart: start, selectionEnd: end, value } = f.description;
  if (value) replaceText(f.description, start, end, `\n${value[0]} `);
});
form.addEventListener("submit", save);
dialog.addEventListener("click", action);

calendar.addEventListener("click", (e) => {
  const t = e.target.closest("[data-item],[data-week],[data-month],[data-day]");
  if (!t) return;
  if (t.dataset.item) openItem(state.items[t.dataset.item]);
  else if (t.dataset.week) (state.cursor = parseDay(t.dataset.week)), setView("week");
  else if (t.dataset.month) (state.cursor = new Date(state.cursor.getFullYear(), +t.dataset.month, 1)), setView("month");
  else openItem(null, parseDay(t.dataset.day), t.dataset.hour);
});

document.addEventListener("click", (e) => {
  const t = e.target.closest("[data-view],[data-shift],[data-today],[data-new]");
  if (!t) return;
  if (t.dataset.view) setView(t.dataset.view);
  else if (t.dataset.shift) shift(+t.dataset.shift);
  else if (t.hasAttribute("data-today")) (state.cursor = new Date()), load();
  else {
    const [s, end] = range();
    const today = new Date();
    openItem(null, today >= s && today <= addDays(end, 1) ? today : state.view === "month" ? state.cursor : s);
  }
});

document.addEventListener("keydown", (e) => {
  if (document.querySelector("dialog[open]") || e.target.closest("input,textarea,select")) return;
  if (e.key === "ArrowLeft") shift(-1);
  if (e.key === "ArrowRight") shift(1);
});

let touch = null;
calendar.addEventListener("touchstart", (e) => (touch = e.touches[0]), { passive: true });
calendar.addEventListener("touchend", (e) => {
  const t = e.changedTouches[0];
  const dx = t.clientX - touch.clientX;
  if (Math.abs(dx) > 60 && Math.abs(dx) > 2 * Math.abs(t.clientY - touch.clientY)) shift(dx < 0 ? 1 : -1);
});

load();
