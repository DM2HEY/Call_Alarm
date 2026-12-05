"use strict";
const $ = id => document.getElementById(id);
const THEMES = {light: "#ffffff", dark: "#1b212a", neono: "#17151a", startrek: "#000000", gamer: "#2a0f45"};
const systemDark = matchMedia("(prefers-color-scheme: dark)");
let state = null, pendingUpdate = null, confirmTarget = "self";

/* ---------- Brücke zur App ---------- */
const waiting = new Map();
let nextId = 0;
function api(path, body) {
  return new Promise((resolve, reject) => {
    const id = ++nextId;
    waiting.set(id, {resolve, reject});
    Android.request(id, body === undefined ? "GET" : "POST", path, body === undefined ? "" : JSON.stringify(body));
  });
}
window.__reply = (id, status, data) => {
  const w = waiting.get(id);
  waiting.delete(id);
  if (!w) return;
  if (status < 400) w.resolve(data); else w.reject(new Error(data.error || "Fehler " + status));
};
window.__event = ev => {
  if (ev.type === "state") load();
  else if (ev.type === "info") { if ($("confirm").open) $("cMsg").textContent = ev.text; else status(ev.text, ev.error); }
  else if (ev.type === "progress") progress(ev);
};

/* ---------- Hilfen ---------- */
function el(tag, cls, text) {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text !== undefined) e.textContent = text;
  return e;
}
function status(text, isError) {
  $("status").hidden = !text;
  $("status").textContent = text || "";
  $("status").classList.toggle("error", !!isError);
}
function ago(ms) {
  const m = Math.floor((Date.now() - ms) / 60000);
  if (m < 1) return "gerade eben";
  if (m < 60) return `vor ${m} min`;
  const h = Math.floor(m / 60);
  return h < 48 ? `vor ${h} h` : `vor ${Math.floor(h / 24)} Tagen`;
}
function fmt(ms) {
  return new Date(ms).toLocaleString("de-DE", {day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit"}).replace(",", "");
}
function applyTheme(theme) {
  const name = theme in THEMES ? theme : (systemDark.matches ? "dark" : "light");
  document.documentElement.dataset.theme = name;
  $("themeColor").content = THEMES[name];
}
systemDark.addEventListener("change", () => applyTheme(state ? state.theme : "system"));

/* ---------- Liste ---------- */
function slot(c) {
  const free = c.state === "free";
  const card = el("div", "card slot" + (free ? " free" : ""));
  const head = el("div", "slotHead");
  head.append(el("h1", "", c.call), el("span", "chip", free ? "Freigegeben" : "Wird überwacht"));
  card.append(head);
  if (free) {
    card.append(el("div", "slotInfo ok", "Freigegeben am " + fmt(c.foundAt)));
    const e = c.entry || {};
    const dl = el("dl");
    const holder = (e.holder || "").split(";")[0].trim();
    for (const [k, v] of [["Klasse", e.class], ["Inhaber", holder], ["Ort", e.location]])
      if (v) dl.append(el("dt", "", k), el("dd", "", v));
    if (dl.children.length) card.append(dl);
  } else {
    card.append(el("div", "slotInfo", c.lastOk ? `Letzte Prüfung ${ago(c.lastOk)} (${fmt(c.lastOk)})` : "Noch nicht geprüft"));
    if (c.error) card.append(el("div", "slotInfo err", "Letzter Versuch fehlgeschlagen: " + c.error));
  }
  const btns = el("div", "slotBtns");
  if (free) {
    const again = el("button", "", "Erneut überwachen");
    again.onclick = () => act("api/rearm", {call: c.call});
    btns.append(again);
  }
  const del = el("button", "danger", "Entfernen");
  del.onclick = () => act("api/remove", {call: c.call});
  btns.append(del);
  card.append(btns);
  return card;
}
async function act(path, body, busyButton) {
  if (busyButton) busyButton.disabled = true;
  try { render(await api(path, body)); status(""); } catch (e) { status(e.message, true); }
  finally { if (busyButton) busyButton.disabled = false; }
}
function render(s) {
  state = s;
  applyTheme(s.theme);
  $("list").replaceChildren(...s.calls.map(slot));
  $("addCount").textContent = `${s.calls.length} von ${s.max}`;
  $("addCard").hidden = s.calls.length >= s.max;
  $("checkNow").disabled = !s.calls.some(c => c.state === "watching");
  $("runInfo").textContent = s.lastRun ? `Hintergrundprüfung stündlich · letzter Lauf ${ago(s.lastRun)}` : "Hintergrundprüfung stündlich";
  const warn = [];
  if (!s.notifications) warn.push("Benachrichtigungen sind ausgeschaltet. Ohne sie gibt es keine Meldung bei Freigabe (der Alarmton läuft trotzdem).");
  if (!s.batteryFree) warn.push("Die Akku-Optimierung ist für Call Alarm aktiv. Android kann die stündliche Prüfung im Ruhezustand verschieben.");
  $("warn").hidden = !warn.length;
  $("warn").textContent = warn.join(" ") + (warn.length ? " Siehe Einstellungen > Hintergrund." : "");
  $("viewerBtn").textContent = s.viewerInstalled ? "QRZ Viewer öffnen" : "QRZ Viewer laden";
  $("bgNotif").textContent = s.notifications ? "Benachrichtigungen: erlaubt ✓" : "Benachrichtigungen: ausgeschaltet";
  $("sNotif").hidden = s.notifications;
  $("bgBattery").textContent = s.batteryFree ? "Akku-Optimierung: ausgeschaltet ✓" : "Akku-Optimierung: aktiv";
  $("sBattery").hidden = s.batteryFree;
  $("bgRun").textContent = s.lastRun ? `Letzter Lauf: ${fmt(s.lastRun)}` : "Noch kein Lauf.";
}
async function load() {
  try { render(await api("api/state")); } catch (e) { status(e.message, true); }
}

$("addForm").onsubmit = async e => {
  e.preventDefault();
  const call = $("newCall").value;
  if (!call.trim()) return;
  $("addBtn").disabled = true;
  status("Rufzeichen wird geprüft …");
  try { render(await api("api/add", {call})); $("newCall").value = ""; status(""); } catch (err) { status(err.message, true); }
  finally { $("addBtn").disabled = false; }
};
$("checkNow").onclick = async () => {
  $("checkNow").disabled = true;
  status("Prüfung läuft …");
  try {
    const r = await api("api/check", {});
    render(r);
    status(r.freed ? "" : "Geprüft: noch kein Rufzeichen freigegeben.");
  } catch (e) { status(e.message, true); }
};

/* ---------- Einstellungen ---------- */
function msg(text, isError) {
  $("sMsg").textContent = text;
  $("sMsg").classList.toggle("error", !!isError);
}
function fillSettings(s) {
  $("sTheme").value = s.theme;
  $("sSound").value = s.sound;
  $("sRepeats").value = String(s.repeats);
  $("sCustomOpt").disabled = !s.customName;
  $("sCustomName").textContent = s.customName ? "Gewählt: " + s.customName : "";
  $("sRepo").value = s.updateRepo;
  $("sUpdStart").checked = s.updateOnStart;
  $("sVersion").textContent = "Installiert: Version " + s.version;
}
function formSettings() {
  return {theme: $("sTheme").value, sound: $("sSound").value, repeats: Number($("sRepeats").value),
    updateRepo: $("sRepo").value, updateOnStart: $("sUpdStart").checked};
}
function showTab(name) {
  document.querySelectorAll("#settings .tabs button").forEach(b => b.classList.toggle("active", b.dataset.tab === name));
  document.querySelectorAll("#settings .tab").forEach(p => { p.hidden = p.dataset.panel !== name; });
}
document.querySelectorAll("#settings .tabs button").forEach(b => { b.onclick = () => showTab(b.dataset.tab); });
$("openSettings").onclick = async () => { await load(); showTab("general"); fillSettings(state); msg(""); $("settings").showModal(); };
$("sClose").onclick = () => $("settings").close();
$("sTheme").onchange = () => applyTheme($("sTheme").value); // Vorschau
$("settings").addEventListener("close", () => applyTheme(state.theme));
async function saveSettings() { render(await api("api/settings", formSettings())); fillSettings(state); }
$("settingsForm").onsubmit = async e => {
  e.preventDefault();
  try { await saveSettings(); msg("Gespeichert."); } catch (err) { msg(err.message, true); }
};
$("sPick").onclick = () => api("api/picksound", {}).catch(e => msg(e.message, true));
$("sTest").onclick = async () => { try { await saveSettings(); await api("api/testalarm", {}); msg("Testalarm läuft …"); } catch (e) { msg(e.message, true); } };
$("sStop").onclick = () => api("api/stopalarm", {}).then(() => msg("")).catch(e => msg(e.message, true));
$("sNotif").onclick = () => api("api/notifperm", {}).catch(e => msg(e.message, true));
$("sBattery").onclick = () => api("api/battery", {}).catch(e => msg(e.message, true));

/* ---------- Updates: laden und installieren ---------- */
function showUpdate(r) {
  pendingUpdate = r;
  $("update").hidden = !r.newer;
  if (!r.newer) return;
  let b;
  if (r.hasApk) {
    b = el("button", "primary", "Update laden und installieren");
    b.onclick = () => openConfirm("self", `Version ${r.latest} ist verfügbar (installiert: ${r.current}).`);
  } else {
    b = el("a", "", "Zur Download-Seite");
    b.href = r.url;
  }
  $("update").replaceChildren(`Neue Version ${r.latest} verfügbar (installiert: ${r.current}). `, b);
}
$("sUpdCheck").onclick = async () => {
  $("sUpdCheck").disabled = true;
  try {
    await saveSettings();
    msg("Suche nach Updates …");
    const r = await api("api/update");
    showUpdate(r);
    msg(r.newer ? `Neue Version ${r.latest} verfügbar. Sie wird im Hauptfenster angeboten.` : `Du nutzt die aktuelle Version (${r.current}).`);
    if (r.newer) { $("settings").close(); }
  } catch (e) { msg(e.message, true); }
  finally { $("sUpdCheck").disabled = false; }
};
function openConfirm(target, text) {
  confirmTarget = target;
  $("cTitle").textContent = target === "viewer" ? "QRZ Viewer laden" : "Update installieren";
  $("cText").textContent = text + " Die App lädt die APK jetzt herunter und startet danach die Installation. Android fragt dort noch einmal nach.";
  $("cProgress").hidden = true;
  $("cMsg").textContent = "";
  $("cYes").disabled = false;
  $("confirm").showModal();
}
$("cNo").onclick = () => $("confirm").close();
$("cYes").onclick = async () => {
  $("cYes").disabled = true;
  $("cProgress").hidden = false;
  $("cProgress").removeAttribute("value");
  $("cMsg").textContent = "Download läuft …";
  try {
    await api("api/update/install", {target: confirmTarget});
    $("cMsg").textContent = "Heruntergeladen. Bitte die Installation bestätigen.";
    $("cProgress").value = 100;
  } catch (e) {
    $("cMsg").textContent = e.message;
    $("cYes").disabled = false;
  }
};
function progress(ev) {
  const p = ev.total > 0 ? Math.round(ev.done * 100 / ev.total) : null;
  const bar = ev.target === "viewer" && !$("confirm").open ? $("viewerProgress") : $("cProgress");
  bar.hidden = false;
  if (p === null) bar.removeAttribute("value"); else bar.value = p;
  if ($("confirm").open) $("cMsg").textContent = p === null ? "Download läuft …" : `Download ${p} %`;
}

/* ---------- QRZ Viewer ---------- */
$("viewerBtn").onclick = async () => {
  if (state && state.viewerInstalled) { api("api/viewer/open", {}).catch(e => status(e.message, true)); return; }
  openConfirm("viewer", "QRZ Viewer von DM2HEY (neueste Version von GitHub).");
};

/* ---------- Start ---------- */
(async () => {
  await load();
  setInterval(() => { if (state) render(state); }, 30000); // Zeitangaben auffrischen
  if (state && state.updateOnStart) api("api/update").then(showUpdate).catch(() => {});
})();
