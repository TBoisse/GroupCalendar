const tr = (key, values = {}) => window.T[key].replace(/\{(\w+)\}/g, (_, k) => values[k]);
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

async function api(method, url, body) {
  const options = { method, headers: {} };
  if (body instanceof FormData) options.body = body;
  else if (body !== undefined) {
    options.headers["Content-Type"] = "application/json";
    options.body = JSON.stringify(body);
  }
  const res = await fetch(url, options);
  const data = res.status === 204 ? null : await res.json().catch(() => null);
  if (!res.ok) {
    const message = typeof data?.detail === "string" ? data.detail : tr("error_generic");
    alert(message);
    throw new Error(message);
  }
  return data;
}

function avatarHtml(m, size) {
  return m.photo_url
    ? `<img src="${esc(m.photo_url)}" alt="" class="${size} rounded-full object-cover">`
    : `<span class="${size} inline-flex items-center justify-center rounded-full bg-primary font-semibold">${esc((m.first_name || m.email)[0].toUpperCase())}</span>`;
}

function showMember(id) {
  const m = window.GROUP.members.find((x) => x.id === id);
  const dialog = document.getElementById("member-dialog");
  const slot = (name) => dialog.querySelector(`[data-slot=${name}]`);
  slot("photo").innerHTML = avatarHtml(m, "size-28 text-4xl");
  slot("photo").dataset.src = m.photo_url || "";
  slot("name").textContent = m.display_name;
  slot("first-name").textContent = m.nickname ? m.first_name : "";
  slot("email").textContent = m.email;
  dialog.showModal();
}

document.addEventListener("submit", async (e) => {
  const form = e.target;
  if (form.hasAttribute("data-delete-account")) {
    e.preventDefault();
    const input = form.querySelector("[data-confirm-word]");
    if (input.value.trim() !== input.dataset.confirmWord) return;
    const button = form.querySelector("button:not([type])");
    button.disabled = true;
    try {
      await api("DELETE", "/api/me");
    } catch {
      button.disabled = false;
      return;
    }
    return location.replace("/login");
  }
  if (!form.dataset.api) return;
  e.preventDefault();
  const [method, url] = form.dataset.api.split(" ");
  const data = await api(method, url, Object.fromEntries(new FormData(form)));
  if (form.dataset.redirect) location.href = form.dataset.redirect.replace("{id}", data.id);
  else location.reload();
});

document.addEventListener("click", async (e) => {
  const t = e.target;
  if (t.tagName === "DIALOG") return t.close();
  if (t.closest("[data-close]")) return t.closest("dialog").close();
  const open = t.closest("[data-open]");
  if (open) return document.getElementById(open.dataset.open).showModal();
  const member = t.closest("[data-member]");
  if (member) return showMember(+member.dataset.member);
  const photo = t.closest("#member-dialog [data-slot=photo]");
  if (photo?.dataset.src) {
    const viewer = document.getElementById("photo-dialog");
    viewer.querySelector("img").src = photo.dataset.src;
    return viewer.showModal();
  }
  const copy = t.closest("[data-copy]");
  if (copy) {
    const input = document.getElementById(copy.dataset.copy);
    await navigator.clipboard?.writeText(input.value).catch(() => null) ?? (input.select(), document.execCommand("copy"));
    copy.textContent = tr("copied");
    return;
  }
  const del = t.closest("[data-delete]");
  if (del && confirm(tr("confirm_delete"))) {
    await api("DELETE", del.dataset.delete);
    location.reload();
  }
});

// Account deletion: the button unlocks once the confirmation word is typed
document.addEventListener("input", (e) => {
  const input = e.target;
  if (!input.dataset?.confirmWord) return;
  input.form.querySelector("button:not([type])").disabled = input.value.trim() !== input.dataset.confirmWord;
});

document.addEventListener("change", async (e) => {
  const input = e.target;
  if (input.hasAttribute("data-lang-switch")) {
    const url = new URL(location.href);
    url.searchParams.set("lang", input.value);
    return location.replace(url);
  }
  if (!input.dataset.upload || !input.files.length) return;
  const body = new FormData();
  body.append("file", input.files[0]);
  await api("POST", input.dataset.upload, body);
  location.reload();
});

// Lines starting with one of "-*!?+" continue with the same marker on Enter (group option)
function replaceText(input, start, end, text) {
  input.focus();
  input.setSelectionRange(start, end);
  if (!document.execCommand("insertText", false, text)) {
    input.setRangeText(text, start, end, "end");
    input.dispatchEvent(new Event("input", { bubbles: true }));
  }
}

document.addEventListener("keydown", (e) => {
  const input = e.target;
  if (e.defaultPrevented || e.key !== "Enter" || e.shiftKey || e.isComposing || !input.matches?.("textarea[data-autolist]") || !window.GROUP?.auto_list) return;
  const { selectionStart: start, selectionEnd: end, value } = input;
  const lineStart = value.lastIndexOf("\n", start - 1) + 1;
  const line = value.slice(lineStart, start);
  const marker = line.match(/^\s*[-*!?+]\s*/)?.[0];
  if (!marker) return;
  e.preventDefault();
  const lineEnd = value.indexOf("\n", end);
  const empty = marker === line && !value.slice(end, lineEnd < 0 ? undefined : lineEnd).trim();
  // Enter on an empty list line ends the list instead of adding another marker
  if (empty) replaceText(input, lineStart, start, "");
  else replaceText(input, start, end, `\n${marker}`);
});
