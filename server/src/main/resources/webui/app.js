const $ = (sel) => document.querySelector(sel);
const api = "/api/v1";

let state = {
  sources: { manga: [], anime: [] },
  categories: { anime: [], manga: [] },
  activeCategory: null,
  activeSource: null,
  detail: null,
  typeFilter: "all",
  currentView: "home",
  catalog: null,
  episodes: [],
  currentEncUrl: null,
  currentEpName: "",
  currentEpNumber: null,
};

// In-app navigation stack (SPA has no real browser history between views)
let navStack = [];
function navPush(restore) { navStack.push(restore); }
function destroyActivePlayers() {
  if (window.__hlsPlayer) {
    try { window.__hlsPlayer.destroy(); } catch (_) { }
    window.__hlsPlayer = null;
  }
  if (window.__dashPlayer) {
    try { window.__dashPlayer.reset(); } catch (_) { }
    window.__dashPlayer = null;
  }
  const video = $("#videoPlayer");
  if (video) {
    try { video.pause(); } catch (_) { }
    video.querySelectorAll("track").forEach((tr) => tr.remove());
    video.removeAttribute("src");
    try { video.load(); } catch (_) { }
  }
}

function goBack() {
  destroyActivePlayers();
  if (navStack.length) {
    const restore = navStack.pop();
    if (typeof restore === "function") restore();
  } else if (window.history.length > 1) {
    window.history.back();
  }
}

const DEFAULT_LANG = "en";
const AVAILABLE_LANGS = ["en", "es"];
let I18N = {};

function t(key, ...args) {
  let s = (I18N && I18N[key]) || key;
  if (args.length) args.forEach((a, i) => { s = s.split(`{${i}}`).join(String(a)); });
  return s;
}

function currentLang() {
  return localStorage.getItem("miwayomi.lang") || DEFAULT_LANG;
}

async function loadI18n(lang) {
  try {
    const res = await fetch(`/lang/${lang}.json`);
    if (res.ok) I18N = await res.json();
    else I18N = {};
  } catch (e) { I18N = {}; }
  document.documentElement.lang = lang;
  document.querySelectorAll("[data-i18n]").forEach((el) => {
    const key = el.getAttribute("data-i18n");
    if (key && I18N[key] !== undefined) el.textContent = I18N[key];
  });
  document.querySelectorAll("[data-i18n-html]").forEach((el) => {
    const key = el.getAttribute("data-i18n-html");
    if (key && I18N[key] !== undefined) el.innerHTML = I18N[key];
  });
}

function setLang(lang) {
  localStorage.setItem("miwayomi.lang", lang);
  location.reload();
}

function activeUserPrefix() {
  const uid = state.auth && state.auth.userId ? state.auth.userId : 1;
  return `miwayomi.u${uid}.`;
}

function userGet(key) {
  const uk = activeUserPrefix() + key;
  const val = localStorage.getItem(uk);
  if (val !== null) return val;
  const uid = state.auth && state.auth.userId ? state.auth.userId : 1;
  if (uid === 1) return localStorage.getItem("miwayomi." + key);
  return null;
}

function userSet(key, val) {
  localStorage.setItem(activeUserPrefix() + key, val);
}

function userDel(key) {
  localStorage.removeItem(activeUserPrefix() + key);
  const uid = state.auth && state.auth.userId ? state.auth.userId : 1;
  if (uid === 1) localStorage.removeItem("miwayomi." + key);
}

async function getJSON(url) {
  const res = await fetch(url);
  if (res.status === 401) {
    location.replace("/login.html");
    throw new Error("Unauthorized");
  }
  if (res.ok) return res.json();
  let body = null;
  try { body = await res.json(); } catch (e) { }
  if (body && body.challengeUrl) {
    throw new Error(t("cf.challengeError"));
  }
  if (body && body.error) {
    throw new Error(`HTTP ${res.status}: ${body.error}`);
  }
  throw new Error(`HTTP ${res.status}`);
}

function escapeHtml(str) {
  return String(str ?? "").replace(/[&<>"']/g, (c) =>
    ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}

function setNav(name) {
  document.querySelectorAll(".nav-link").forEach((n) => n.classList.toggle("active", n.dataset.nav === name));
}

const THUMB_CACHE_KEY = "miwayomi.thumbs";
function getThumbCache() {
  try { return JSON.parse(localStorage.getItem(THUMB_CACHE_KEY) || "{}"); } catch (e) { return {}; }
}
function setThumbCache(c) {
  const keys = Object.keys(c);
  if (keys.length > 800) {
    for (const k of keys.slice(0, keys.length - 400)) delete c[k];
  }
  try { localStorage.setItem(THUMB_CACHE_KEY, JSON.stringify(c)); } catch (e) { }
}
function proxyImg(u) {
  return `/api/v1/proxy?sourceId=${state.activeSource.id}&url=${encodeURIComponent(u)}`;
}
const THUMB_MAX_CONCURRENT = 3;
let thumbQueue = [];
let thumbActive = 0;
function enqueueThumb(img) { thumbQueue.push(img); pumpThumbs(); }
function pumpThumbs() {
  while (thumbActive < THUMB_MAX_CONCURRENT && thumbQueue.length) {
    const img = thumbQueue.shift();
    thumbActive++;
    loadChapterThumb(img).catch(() => { }).finally(() => { thumbActive--; pumpThumbs(); });
  }
}
let thumbObserver = null;
if ("IntersectionObserver" in window) {
  thumbObserver = new IntersectionObserver((entries) => {
    for (const en of entries) {
      if (en.isIntersecting) { thumbObserver.unobserve(en.target); enqueueThumb(en.target); }
    }
  }, { rootMargin: "400px" });
}
async function loadChapterThumb(img) {
  if (!img) return;
  const enc = img.dataset.ch;
  if (!enc) return;
  const ckey = `${state.activeSource.id}:${enc}`;
  const cache = getThumbCache();
  if (cache[ckey]) { img.src = proxyImg(cache[ckey]); img.classList.add("ready"); return; }
  try {
    const d = await getJSON(`${api}/manga/${state.activeSource.id}/pages?url=${enc}`);
    const p = d.pages && d.pages[0];
    if (p && p.imageUrl) {
      cache[ckey] = p.imageUrl;
      setThumbCache(cache);
      img.src = proxyImg(p.imageUrl);
      img.classList.add("ready");
    }
  } catch (e) { }
}

/* ---------------- Sidebar & Navigation ---------------- */

function enabledSources(type) {
  return ((state.sources && state.sources[type]) || []).filter((s) => s.enabled !== false);
}

async function loadSources() {
  const data = await getJSON(`${api}/sources`);
  state.sources = data;
  if (state.currentView === "browseHome") renderBrowseScreen();
}

async function loadCategories() {
  try {
    const data = await getJSON(`${api}/categories`);
    state.categories = {
      anime: Array.isArray(data.anime) ? data.anime : [],
      manga: Array.isArray(data.manga) ? data.manga : [],
    };
  } catch (e) {
    state.categories = { anime: [], manga: [] };
  }
  renderSources();
}

function setTypeFilter(type) {
  state.typeFilter = type;
  document.querySelectorAll(".type-tab").forEach((b) => b.classList.toggle("active", b.dataset.type === type));
  renderSources();
}

function renderSources() {
  const list = $("#srcList");
  if (!list) return;
  list.innerHTML = "";
  const q = ($("#srcFilter")?.value || "").trim().toLowerCase();

  const favBtn = document.createElement("div");
  favBtn.className = "source-item" + (state.currentView === "favorites" ? " active" : "");
  favBtn.innerHTML = `<span class="badge fav">★</span> ${escapeHtml(t("nav.favorites"))}`;
  favBtn.onclick = () => showFavorites();
  list.appendChild(favBtn);

  const histBtn = document.createElement("div");
  histBtn.className = "source-item" + (state.currentView === "history" ? " active" : "");
  histBtn.innerHTML = `<span class="badge">🕒</span> ${escapeHtml(t("nav.history"))}`;
  histBtn.onclick = () => showHistory();
  list.appendChild(histBtn);

  const groups = [
    ["anime", t("nav.anime"), state.categories?.anime || []],
    ["manga", t("nav.manga"), state.categories?.manga || []],
  ];
  for (const [type, label, cats] of groups) {
    if (state.typeFilter !== "all" && state.typeFilter !== type) continue;
    const shown = q ? cats.filter((c) => (c.name || "").toLowerCase().includes(q)) : cats;

    const title = document.createElement("div");
    title.className = "group-title";
    title.textContent = label;
    list.appendChild(title);

    if (!shown.length) {
      if (!q) {
        const hint = document.createElement("div");
        hint.className = "source-item";
        hint.style.color = "var(--muted)";
        hint.style.fontSize = "12px";
        hint.textContent = t("cat.empty");
        hint.onclick = () => openCategoriesScreen(type);
        list.appendChild(hint);
      }
      continue;
    }

    for (const c of shown) {
      const isAct = state.currentView === "category" && state.activeCategory && state.activeCategory.id === c.id;
      const el = document.createElement("div");
      el.className = "source-item" + (isAct ? " active" : "");
      el.innerHTML = `<span class="badge ${type}">${type}</span> ${escapeHtml(c.name)}`;
      el.onclick = () => showCategory(type, c);
      list.appendChild(el);
    }
  }
}

/* ---------------- Home / Library / Browse / History ---------------- */

async function goHome() {
  state.activeCategory = null;
  setNav("home");
  renderHome();
}

async function goBrowse(type) {
  state.activeCategory = null;
  setNav(type);
  setTypeFilter(type);
  renderTypeLibrary(type);
}

async function renderHome() {
  state.currentView = "home";
  state.activeCategory = null;
  renderSources();
  const main = $("#content");
  const hero = `
    <div class="hero">
      <div class="hero-bg" style="background-image:radial-gradient(700px 380px at 20% 10%, #f4752133, transparent 60%)"></div>
      <div class="hero-body">
        <h1>miwayomi</h1>
        <p>${escapeHtml(t("empty.text"))}</p>
        <div style="display:flex;gap:10px;flex-wrap:wrap">
          <button class="btn-primary" onclick="showBrowse()">${escapeHtml(t("nav.browse"))}</button>
          <button onclick="showFavorites()">${escapeHtml(t("nav.favorites"))}</button>
          <button onclick="showHistory()">${escapeHtml(t("nav.history"))}</button>
        </div>
      </div>
    </div>`;
  let html = hero;
  try {
    const lib = await getJSON(`${api}/library`);
    if (lib && lib.length) {
      for (const type of ["anime", "manga"]) {
        if (state.typeFilter !== "all" && state.typeFilter !== type) continue;
        const tItems = lib.filter((f) => f.type === type);
        if (!tItems.length) continue;
        const cats = state.categories?.[type] || [];
        if (cats.length) {
          for (const c of cats) {
            const cItems = tItems.filter((f) => (f.categories || []).includes(c.id));
            if (cItems.length) html += rowWrap(`${t("nav." + type)} · ${c.name}`, cItems.map((f) => libCard(f)).join(""));
          }
          const uncat = tItems.filter((f) => !(f.categories || []).some((id) => cats.some((c) => c.id === id)));
          if (uncat.length) html += rowWrap(t("nav." + type), uncat.map((f) => libCard(f)).join(""));
        } else {
          html += rowWrap(t("nav." + type), tItems.map((f) => libCard(f)).join(""));
        }
      }
    }
  } catch (e) { }
  main.innerHTML = html;
}

async function renderTypeLibrary(type) {
  state.currentView = type;
  renderSources();
  const main = $("#content");
  main.innerHTML = `<div class="loading">${escapeHtml(t("common.loading"))}</div>`;
  const cats = state.categories?.[type] || [];
  let items = [];
  try { items = (await getJSON(`${api}/library`)).filter((f) => f.type === type); } catch (e) { }

  let html = `
    <div class="ext-head">
      <h2>${escapeHtml(t("nav." + type))}</h2>
      <div style="display:flex;gap:8px">
        <button onclick="openCategoriesScreen('${type}')">${escapeHtml(t("cat.manage"))}</button>
        <button class="btn-primary" onclick="showBrowse('${type}')">${escapeHtml(t("nav.browse"))}</button>
      </div>
    </div>`;

  if (cats.length) {
    for (const c of cats) {
      const cItems = items.filter((f) => (f.categories || []).includes(c.id));
      if (cItems.length) html += rowWrap(c.name, cItems.map((f) => libCard(f)).join(""));
    }
    const uncat = items.filter((f) => !(f.categories || []).some((id) => cats.some((c) => c.id === id)));
    if (uncat.length) html += rowWrap(t("nav." + type), uncat.map((f) => libCard(f)).join(""));
    if (!items.length) html += `<div class="empty"><h2>${escapeHtml(t("lib.emptyTitle"))}</h2><p>${escapeHtml(t("lib.emptyText"))}</p></div>`;
  } else if (items.length) {
    html += rowWrap(t("nav." + type), items.map((f) => libCard(f)).join(""));
  } else {
    html += `<div class="empty"><h2>${escapeHtml(t("lib.emptyTitle"))}</h2><p>${escapeHtml(t("lib.emptyText"))}</p></div>`;
  }
  main.innerHTML = html;
}

async function showCategory(type, cat) {
  state.currentView = "category";
  state.activeCategory = cat;
  setNav(type);
  renderSources();
  const main = $("#content");
  main.innerHTML = `<div class="loading">${escapeHtml(t("common.loading"))}</div>`;
  try {
    const lib = await getJSON(`${api}/library`);
    const items = (lib || []).filter((f) => f.type === type && (f.categories || []).includes(cat.id));
    main.innerHTML = `
      <div class="ext-head">
        <h2>${escapeHtml(t("nav." + type))} · ${escapeHtml(cat.name)}</h2>
        <button onclick="openCategoriesScreen('${type}')">${escapeHtml(t("cat.manage"))}</button>
      </div>` +
      (items.length
        ? `<div class="row-scroll">${items.map((f) => libCard(f, cat)).join("")}</div>`
        : `<div class="empty"><p>${escapeHtml(t("cat.emptyItems", cat.name))}</p></div>`);
  } catch (e) {
    main.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

const BROWSE_LANGS_KEY = "browseLangs";
let browseTab = "all";

function loadBrowseLangs() {
  try {
    const raw = userGet(BROWSE_LANGS_KEY);
    if (raw !== null) {
      const arr = JSON.parse(raw);
      if (Array.isArray(arr)) return new Set(arr.map((x) => String(x).toLowerCase()));
    }
  } catch (_) { }
  return new Set(["all", (currentLang() || "en").toLowerCase()]);
}

function saveBrowseLangs(set) {
  try { userSet(BROWSE_LANGS_KEY, JSON.stringify([...set])); } catch (_) { }
}

function langSortCmp(a, b) {
  if (a === "all" && b !== "all") return -1;
  if (b === "all" && a !== "all") return 1;
  return langSectionTitle(a).localeCompare(langSectionTitle(b));
}

function langSectionTitle(code) {
  const norm = (code || "all").toLowerCase();
  if (norm === "all") return t("browse.multi");
  return formatLangName(norm);
}

function showBrowse(filterType) {
  closeModal();
  destroyActivePlayers();
  if (typeof filterType === "string") browseTab = filterType;
  state.currentView = "browseHome";
  state.activeCategory = null;
  setNav("browse");
  renderSources();
  renderBrowseScreen();
}

function renderBrowseScreen() {
  const main = $("#content");
  if (!main) return;
  const curSearch = $("#browseSearch")?.value || "";
  main.innerHTML = `
    <div class="ext-page" style="max-width:900px">
      <div class="ext-head">
        <h2>${escapeHtml(t("browse.title"))}</h2>
        <div style="display:flex;gap:8px;flex-wrap:wrap">
          <button onclick="openBrowseSourcesModal()">⚙ ${escapeHtml(t("browse.filterSources"))}</button>
          <button class="btn-primary" onclick="openExtensions()">${escapeHtml(t("nav.extensions"))}</button>
        </div>
      </div>
      <div class="ext-subtabs">
        <button class="ext-subtab ${browseTab === "all" ? "active" : ""}" onclick="setBrowseTab('all')">${escapeHtml(t("nav.all"))}</button>
        <button class="ext-subtab ${browseTab === "anime" ? "active" : ""}" onclick="setBrowseTab('anime')">${escapeHtml(t("nav.anime"))}</button>
        <button class="ext-subtab ${browseTab === "manga" ? "active" : ""}" onclick="setBrowseTab('manga')">${escapeHtml(t("nav.manga"))}</button>
      </div>
      <div class="browse-bar">
        <input id="browseSearch" type="text" value="${escapeHtml(curSearch)}" placeholder="${escapeHtml(t("browse.searchPh"))}" oninput="renderBrowseList()">
      </div>
      <div id="browseList"></div>
    </div>`;
  renderBrowseList();
}

function setBrowseTab(tab) {
  browseTab = tab;
  document.querySelectorAll(".ext-subtab").forEach((b) => {
    const label = b.textContent;
    b.classList.toggle("active",
      (browseTab === "all" && label === t("nav.all")) ||
      (browseTab === "anime" && label === t("nav.anime")) ||
      (browseTab === "manga" && label === t("nav.manga")));
  });
  renderBrowseList();
}

function allSourcesForBrowseTab() {
  const types = browseTab === "all" ? ["anime", "manga"] : [browseTab];
  const out = [];
  for (const type of types) {
    for (const s of (state.sources[type] || [])) out.push(s);
  }
  return out;
}

function openBrowseSourcesModal() {
  const box = $("#modalBox");
  box.innerHTML = `
    <h3>${escapeHtml(t("browse.sourcesTitle"))}</h3>
    <div id="browseSourcesModalList" class="src-modal-list"></div>
    <div class="pref-actions">
      <button class="btn-primary" onclick="closeModal()">${escapeHtml(t("common.close"))}</button>
    </div>`;
  renderBrowseSourcesModalList();
  openModal();
}

function renderBrowseSourcesModalList() {
  const list = $("#browseSourcesModalList");
  if (!list) return;
  const srcs = allSourcesForBrowseTab();
  if (!srcs.length) {
    list.innerHTML = `<div class="empty">${escapeHtml(t("browse.empty"))}</div>`;
    return;
  }
  const byLang = {};
  for (const s of srcs) {
    const code = (s.lang || "all").trim().toLowerCase() || "all";
    (byLang[code] = byLang[code] || []).push(s);
  }
  const selLangs = loadBrowseLangs();
  const langOrder = Object.keys(byLang).sort(langSortCmp);
  list.innerHTML = langOrder.map((code) => {
    const langOn = selLangs.has(code);
    const items = byLang[code]
      .slice()
      .sort((a, b) => (a.name || "").localeCompare(b.name || ""))
      .map((s) => {
        const iconUrl = s.pkg ? `/api/v1/extensions/icon?pkg=${encodeURIComponent(s.pkg)}` : "";
        const init = escapeHtml((s.name || "?").charAt(0).toUpperCase());
        const ico = iconUrl
          ? `<span class="src-pick-ico has-img"><img src="${escapeHtml(iconUrl)}" alt="" loading="lazy" data-init="${init}" data-bg="${phColor(s.name || "?")}" onerror="this.parentElement.classList.remove('has-img');this.parentElement.style.background=this.dataset.bg;this.parentElement.textContent=this.dataset.init"></span>`
          : `<span class="src-pick-ico" style="background:${phColor(s.name || "?")}">${init}</span>`;
        return `
        <label class="src-pick-row">
          <span class="src-pick-left">
            ${ico}
            <span>${escapeHtml(s.name)}${browseTab === "all" ? ` <span class="badge ${escapeHtml(s.type)}" style="margin-left:6px">${escapeHtml(s.type)}</span>` : ""}</span>
          </span>
          <input type="checkbox" ${s.enabled !== false ? "checked" : ""} onchange="toggleBrowseSourceItem('${escapeHtml(s.type)}','${escapeHtml(s.id)}',this.checked)">
        </label>`;
      }).join("");
    return `
      <div class="src-lang-head">
        <span>${escapeHtml(langSectionTitle(code))}</span>
        <label class="switch">
          <input type="checkbox" ${langOn ? "checked" : ""} onchange="toggleBrowseLangModal('${escapeHtml(code)}', this.checked)">
          <span class="slider"></span>
        </label>
      </div>
      ${langOn ? items : ""}`;
  }).join("");
}

function toggleBrowseLangModal(code, checked) {
  const set = loadBrowseLangs();
  const norm = code.toLowerCase();
  if (checked) set.add(norm);
  else set.delete(norm);
  saveBrowseLangs(set);
  renderBrowseSourcesModalList();
  renderBrowseList();
}

async function toggleBrowseSourceItem(type, sourceId, enabled) {
  const arr = (state.sources && state.sources[type]) || [];
  const src = arr.find((x) => String(x.id) === String(sourceId));
  if (src) src.enabled = enabled;
  renderBrowseList();
  try {
    await fetch(`${api}/extensions/sources/toggle`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ sourceId: String(sourceId), enabled: Boolean(enabled) }),
    });
  } catch (e) { }
}

function renderBrowseList() {
  const box = $("#browseList");
  if (!box) return;
  const q = ($("#browseSearch")?.value || "").trim().toLowerCase();
  const sel = loadBrowseLangs();
  const sections = [];
  const types = browseTab === "all" ? ["anime", "manga"] : [browseTab];

  for (const type of types) {
    let srcs = enabledSources(type);
    if (q) srcs = srcs.filter((s) => (s.name + " " + s.lang + " " + langSectionTitle(s.lang) + " " + (s.pkg || "")).toLowerCase().includes(q));
    srcs = srcs.filter((s) => sel.has((s.lang || "all").trim().toLowerCase() || "all"));
    if (!srcs.length) continue;

    const byLang = {};
    for (const s of srcs) {
      const k = (s.lang || "all").trim().toLowerCase() || "all";
      (byLang[k] = byLang[k] || []).push(s);
    }
    const langOrder = Object.keys(byLang).sort(langSortCmp);
    for (const code of langOrder) {
      const groupRows = byLang[code]
        .slice()
        .sort((a, b) => (a.name || "").localeCompare(b.name || ""))
        .map((s) => browseSourceRow(s))
        .join("");
      const title = browseTab === "all"
        ? `${t("nav." + type)} · ${langSectionTitle(code)}`
        : langSectionTitle(code);
      sections.push(`<div class="row"><div class="row-title">${escapeHtml(title)}</div><div class="browse-list">${groupRows}</div></div>`);
    }
  }
  box.innerHTML = sections.length
    ? sections.join("")
    : `<div class="empty"><p>${escapeHtml(t("browse.empty"))}</p></div>`;
}

function rowWrap(title, cards) {
  return `<div class="row"><div class="row-title">${escapeHtml(title)}</div><div class="row-scroll">${cards}</div></div>`;
}

function browseSourceRow(s) {
  const iconUrl = s.pkg ? `/api/v1/extensions/icon?pkg=${encodeURIComponent(s.pkg)}` : "";
  const langLabel = s.lang ? formatLangName(s.lang) : "";
  const badge = `<span class="badge ${escapeHtml(s.type)}">${escapeHtml(s.type)}</span>`;
  return `
    <div class="ext-row browse-row" onclick="openSourceFromCard('${escapeHtml(s.type)}','${escapeHtml(s.id)}')">
      <div class="ext-row-left">
        ${extIconHtml(s.name, iconUrl)}
        <div class="repo-info">
          <strong>${escapeHtml(s.name)}</strong>
          <div class="ext-row-meta">
            ${langLabel ? `<span>${escapeHtml(langLabel)}</span>` : ""}
            ${badge}
          </div>
        </div>
      </div>
      <span class="browse-chevron" aria-hidden="true">›</span>
    </div>`;
}

function phColor(name) {
  const colors = ["#f47521", "#6fc3ff", "#9b7bf0", "#3ddc97", "#f7b733", "#e55d87", "#5b8def", "#ff9a9e"];
  let h = 0;
  for (let i = 0; i < name.length; i++) h = (h * 31 + name.charCodeAt(i)) >>> 0;
  return colors[h % colors.length];
}

function openSourceFromCard(type, id) {
  const list = state.sources[type] || [];
  const s = list.find((x) => String(x.id) === String(id));
  if (s) openSource(s);
}

function libCard(f, cat) {
  const thumb = f.thumbnailUrl
    ? `<img loading="lazy" src="/api/v1/proxy?sourceId=${f.sourceId}&url=${encodeURIComponent(f.thumbnailUrl)}">`
    : `<div class="card-img-placeholder" style="background:#262631">${escapeHtml((f.title || "?").charAt(0).toUpperCase())}</div>`;
  const catArg = cat ? `,${cat.id}` : "";
  return `
    <div class="card" onclick="openLibraryEntry('${f.sourceId}','${f.type}','${encodeURIComponent(f.url)}'${catArg})">
      ${thumb}
      <div class="card-title">${escapeHtml(f.title)}</div>
      ${f.lastReadName ? `<div class="card-sub fav-progress">▶ ${escapeHtml(f.lastReadName)}</div>` : ""}
    </div>`;
}

function favCard(f) {
  const thumb = f.thumbnailUrl
    ? `<img loading="lazy" src="/api/v1/proxy?sourceId=${f.sourceId}&url=${encodeURIComponent(f.thumbnailUrl)}">`
    : `<div class="card-img-placeholder" style="background:#262631">${escapeHtml((f.title || "?").charAt(0).toUpperCase())}</div>`;
  return `
    <div class="card" onclick="openFavorite('${f.sourceId}','${f.type}','${encodeURIComponent(f.url)}')">
      ${thumb}
      <div class="card-title">${escapeHtml(f.title)}</div>
      ${f.lastReadName ? `<div class="card-sub fav-progress">▶ ${escapeHtml(f.lastReadName)}</div>` : ""}
    </div>`;
}

/* ---------------- Browse (source) ---------------- */

function openSource(source) {
  navPush(() => showBrowse());
  renderBrowseView(source);
}

function renderBrowseView(source) {
  state.currentView = "browse";
  state.activeSource = source;
  setNav(source.type);
  renderSources();
  const main = $("#content");
  main.innerHTML = `
    <div class="browse-head">
      <h2>${escapeHtml(source.name)}</h2>
      <input type="text" id="searchInput" placeholder="${escapeHtml(t("toolbar.searchPh"))}">
      <div class="tab-pills">
        <button class="tab-pill active" onclick="loadPopular()">${escapeHtml(t("toolbar.popular"))}</button>
        <button class="tab-pill" onclick="loadLatest()">${escapeHtml(t("toolbar.latest"))}</button>
        <button class="tab-pill" onclick="openSourcePrefs()">${escapeHtml(t("toolbar.config"))}</button>
      </div>
    </div>
    <div id="catalog"><div class="loading">${escapeHtml(t("common.loading"))}</div></div>`;
  $("#searchInput").addEventListener("keydown", (e) => { if (e.key === "Enter") doSearch(); });
  loadPopular();
}

async function loadPopular() { await loadGrid(`${api}/${state.activeSource.type}/${state.activeSource.id}/popular`, t("toolbar.popular")); }
async function loadLatest() { await loadGrid(`${api}/${state.activeSource.type}/${state.activeSource.id}/latest`, t("toolbar.latest")); }
async function doSearch() {
  const q = $("#searchInput")?.value.trim();
  if (!q) return loadPopular();
  await loadGrid(`${api}/${state.activeSource.type}/${state.activeSource.id}/search?query=${encodeURIComponent(q)}`, t("toolbar.search"));
}

function catalogCard(m) {
  const type = state.activeSource.type;
  return `
    <div class="card" onclick="openEntry('${state.activeSource.id}','${type}','${encodeURIComponent(m.url)}')">
      ${m.thumbnail_url ? `<img loading="lazy" src="/api/v1/proxy?sourceId=${state.activeSource.id}&url=${encodeURIComponent(m.thumbnail_url)}">` : `<div class="card-img-placeholder">${escapeHtml((m.title || "?").charAt(0).toUpperCase())}</div>`}
      <div class="card-title">${escapeHtml(m.title)}</div>
    </div>`;
}

async function loadGrid(url, title) {
  const box = $("#catalog");
  if (!box) return;
  state.catalog = { url, page: 1, hasNext: true, loading: false, error: false, errorMsg: "", seen: new Set() };
  box.innerHTML = `<div class="row-title">${escapeHtml(title)}</div>` +
    `<div class="row-scroll" id="catalogGrid"></div><div id="catSentinel" class="cat-sentinel"></div>`;
  await loadMore();
  if (state.catalog && !state.catalog.loading) {
    const grid = $("#catalogGrid");
    if (grid && grid.children.length === 0) {
      if (state.catalog.error) box.innerHTML = `<div class="error">${escapeHtml(t("common.error", state.catalog.errorMsg))}</div>`;
      else box.innerHTML = `<div class="empty">${escapeHtml(t("common.noResults"))}</div>`;
      state.catalog = null;
    }
  }
}

async function loadMore() {
  const c = state.catalog;
  const grid = $("#catalogGrid");
  const sentinel = $("#catSentinel");
  if (!c || !grid || c.loading || !c.url) return;
  c.loading = true;
  if (sentinel) sentinel.innerHTML = `<div class="loading">${escapeHtml(t("common.loading"))}</div>`;
  const sep = c.url.includes("?") ? "&" : "?";
  let ok = false;
  try {
    const data = await getJSON(`${c.url}${sep}page=${c.page}`);
    const list = data.mangas || data.animes || [];
    const newItems = list.filter((m) => {
      if (!m.url || c.seen.has(m.url)) return false;
      c.seen.add(m.url);
      return true;
    });
    if (newItems.length) grid.insertAdjacentHTML("beforeend", newItems.map(catalogCard).join(""));
    c.page++;
    c.hasNext = data.hasNextPage === true && list.length > 0 && newItems.length > 0;
    ok = true;
  } catch (e) {
    c.error = true;
    c.errorMsg = e.message;
    if (sentinel) sentinel.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
  c.loading = false;
  if (!ok) return;
  const content = $("#content");
  const atBottom = !!content && (content.scrollTop + content.clientHeight >= content.scrollHeight - 700);
  if (c.hasNext && atBottom) {
    loadMore();
  } else if (sentinel) {
    sentinel.innerHTML = c.hasNext
      ? ""
      : (grid.children.length ? `<div class="end-msg">${escapeHtml(t("toolbar.end"))}</div>` : "");
  }
}

function onContentScroll() {
  const c = state.catalog;
  if (!c || !c.url || c.loading || !c.hasNext || !$("#catalogGrid")) return;
  const content = $("#content");
  if (!content) return;
  if (content.scrollTop + content.clientHeight >= content.scrollHeight - 700) loadMore();
}

/* ---------------- Detail ---------------- */

async function openEntry(sourceId, type, url, backTo) {
  navPush(backTo || (() => { if (state.activeSource) renderBrowseView(state.activeSource); }));
  const main = $("#content");
  main.innerHTML = `<div class="loading">${escapeHtml(t("common.loading"))}</div>`;
  let d = null;
  try {
    d = await getJSON(`${api}/${type}/${sourceId}/details?url=${url}`);
  } catch (e) {
    const dec = decodeURIComponent(url);
    d = { url: dec, title: dec.split("/").pop() || t("detail.entry") };
  }
  renderDetail(type, d);
}

async function renderDetail(type, d) {
  state.currentView = "detail";
  const main = $("#content");
  state.detailObj = d;
  state.detail = { type, url: d.url || "", title: d.title || t("detail.entry"), thumb: d.thumbnail_url || "" };
  const thumb = d.thumbnail_url ? `src="/api/v1/proxy?sourceId=${state.activeSource.id}&url=${encodeURIComponent(d.thumbnail_url)}"` : "";
  const bg = d.thumbnail_url ? `style="background-image:url('/api/v1/proxy?sourceId=${state.activeSource.id}&url=${encodeURIComponent(d.thumbnail_url)}')"` : "";
  main.innerHTML = `
    <button class="btn-ghost" onclick="goBack()" style="margin-bottom:12px">← ${escapeHtml(t("reader.back"))}</button>
    <div class="detail-hero">
      <div class="hero-bg" ${bg}></div>
      <div class="detail-body">
        ${d.thumbnail_url ? `<img class="detail-cover" ${thumb}>` : ""}
        <div class="detail-info">
          <h1>${escapeHtml(d.title || t("detail.entry"))}</h1>
          <div class="meta">${d.author ? escapeHtml(t("detail.author", d.author)) + "<br>" : ""}${statusText(d.status)}</div>
          <div class="detail-actions">
            <button id="libBtn" class="fav-btn" data-lib="0" onclick="handleLibraryClick()">${escapeHtml(t("lib.add"))}</button>
            <button id="favBtn" class="fav-btn" data-fav="0" onclick="toggleFavorite(this)">${escapeHtml(t("fav.add"))}</button>
          </div>
          <div class="desc">${escapeHtml(d.description || "")}</div>
        </div>
      </div>
    </div>
    <div id="entryList"><div class="loading">${escapeHtml(t("detail.loadingList"))}</div></div>`;

  try {
    const [favChk, libChk] = await Promise.all([
      getJSON(`${api}/favorites/check?sourceId=${state.activeSource.id}&url=${encodeURIComponent(d.url || "")}`).catch(() => ({ ok: false })),
      getJSON(`${api}/library/check?sourceId=${state.activeSource.id}&url=${encodeURIComponent(d.url || "")}`).catch(() => ({ ok: false })),
    ]);
    const fBtn = $("#favBtn");
    if (fBtn && favChk.ok) { fBtn.dataset.fav = "1"; fBtn.classList.add("on"); fBtn.textContent = t("fav.in"); }
    const lBtn = $("#libBtn");
    state.detailLibCats = new Set((libChk.favorite && libChk.favorite.categories) || []);
    if (lBtn && libChk.ok) { lBtn.dataset.lib = "1"; lBtn.classList.add("on"); lBtn.textContent = t("lib.in"); }
  } catch (e) { }

  const url = encodeURIComponent(d.url);
  if (type === "manga") {
    const data = await getJSON(`${api}/manga/${state.activeSource.id}/chapters?url=${url}`);
    const items = (data.chapters || []).map((c, i) => `
      <div class="ep-card" onclick="openChapter('${encodeURIComponent(c.url)}','${escapeHtml(c.name)}')">
        <div class="ep-thumb">
          <span class="ep-num">#${i + 1}</span>
          <img class="ep-thumb-img" data-ch="${encodeURIComponent(c.url)}" alt="">
        </div>
        <div class="ep-name">${escapeHtml(c.name)}</div>
        ${c.scanlator ? `<div class="ep-meta">${escapeHtml(c.scanlator)}</div>` : ""}
      </div>`).join("");
    $("#entryList").innerHTML = `<div class="list-title">${escapeHtml(t("detail.chapters"))}</div>` +
      (items ? `<div class="ep-grid">${items}</div>` : `<div class="empty">${escapeHtml(t("detail.noChapters"))}</div>`);
    document.querySelectorAll("#entryList .ep-thumb-img").forEach((img) => {
      const enc = img.dataset.ch;
      const cache = getThumbCache();
      if (enc && cache[`${state.activeSource.id}:${enc}`]) {
        img.src = proxyImg(cache[`${state.activeSource.id}:${enc}`]);
        img.classList.add("ready");
      } else if (thumbObserver) {
        thumbObserver.observe(img);
      } else {
        enqueueThumb(img);
      }
    });
  } else {
    state.episodes = [];
    const data = await getJSON(`${api}/anime/${state.activeSource.id}/episodes?url=${url}`);
    state.episodes = data.episodes || [];
    renderAnimeEpisodes(d, state.episodes);
  }
}

async function handleLibraryClick() {
  const s = state.activeSource;
  const d = state.detail;
  if (!s || !d) return;
  const lBtn = $("#libBtn");
  const inLib = lBtn && lBtn.dataset.lib === "1";
  let cats = (state.categories && state.categories[d.type]) || [];

  // No category at all -> auto-create "Default" and save directly without prompt.
  if (cats.length === 0) {
    try {
      const cr = await fetch(`${api}/categories`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ type: d.type, name: "Default" }),
      });
      const cd = await cr.json().catch(() => ({}));
      await loadCategories();
      cats = (state.categories && state.categories[d.type]) || [];
      const defCat = (cd && cd.category) || cats[0];
      if (defCat) {
        await saveLibraryEntry([defCat.id]);
        return;
      }
    } catch (e) { alert(t("common.error", e.message)); return; }
  }

  // Only one category exists (e.g., Default or single user category) -> auto-toggle without prompt.
  if (cats.length === 1) {
    if (inLib) await removeLibraryEntry();
    else await saveLibraryEntry([cats[0].id]);
    return;
  }

  // 2+ categories exist -> show category selector pop-up.
  openLibraryCategoryModal(cats, inLib);
}

function openLibraryCategoryModal(cats, inLib) {
  const sel = state.detailLibCats || new Set();
  const box = $("#modalBox");
  const rows = cats.map((c) => `
    <label class="cat-pick-row">
      <span>${escapeHtml(c.name)}</span>
      <input type="checkbox" data-cat-id="${c.id}" ${sel.has(c.id) ? "checked" : ""}>
    </label>`).join("");
  box.innerHTML = `
    <h3>${escapeHtml(t("lib.selectCats"))}</h3>
    <div class="cat-pick-list">${rows}</div>
    <div class="pref-actions">
      ${inLib ? `<button class="btn-danger" style="margin-right:auto" onclick="removeLibraryEntry().then(closeModal)">${escapeHtml(t("lib.remove"))}</button>` : ""}
      <button onclick="closeModal()">${escapeHtml(t("common.cancel"))}</button>
      <button class="btn-primary" onclick="confirmLibraryCategories()">${escapeHtml(t("common.save"))}</button>
    </div>`;
  openModal();
}

async function confirmLibraryCategories() {
  const ids = [...document.querySelectorAll("#modalBox [data-cat-id]:checked")].map((el) => Number(el.dataset.catId));
  if (!ids.length) {
    await removeLibraryEntry();
    closeModal();
    return;
  }
  await saveLibraryEntry(ids);
  closeModal();
}

async function saveLibraryEntry(categoryIds) {
  const s = state.activeSource;
  const d = state.detail;
  const lBtn = $("#libBtn");
  if (!s || !d) return;
  try {
    const res = await fetch(`${api}/library`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        sourceId: String(s.id),
        url: d.url,
        title: d.title,
        thumbnailUrl: d.thumb || null,
        type: d.type,
        categoryIds,
      }),
    });
    const data = await res.json().catch(() => ({}));
    if (!data.ok) { alert(t("fav.saveError", data.error || t("common.unknown"))); return; }
    state.detailLibCats = new Set((data.favorite && data.favorite.categories) || categoryIds);
    if (lBtn) { lBtn.dataset.lib = "1"; lBtn.classList.add("on"); lBtn.textContent = t("lib.in"); }
  } catch (e) {
    alert(t("common.error", e.message));
  }
}

async function removeLibraryEntry() {
  const s = state.activeSource;
  const d = state.detail;
  const lBtn = $("#libBtn");
  if (!s || !d) return;
  try {
    await fetch(`${api}/library?sourceId=${s.id}&url=${encodeURIComponent(d.url)}`, { method: "DELETE" });
    state.detailLibCats = new Set();
    if (lBtn) { lBtn.dataset.lib = "0"; lBtn.classList.remove("on"); lBtn.textContent = t("lib.add"); }
  } catch (e) {
    alert(t("common.error", e.message));
  }
}

async function toggleFavorite(btn) {
  const s = state.activeSource;
  const d = state.detail;
  if (!s || !d) return;
  const isFav = btn.dataset.fav === "1";
  try {
    if (isFav) {
      await fetch(`${api}/favorites?sourceId=${s.id}&url=${encodeURIComponent(d.url)}`, { method: "DELETE" });
      btn.dataset.fav = "0";
      btn.classList.remove("on");
      btn.textContent = t("fav.add");
    } else {
      const res = await fetch(`${api}/favorites`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ sourceId: String(s.id), url: d.url, title: d.title, thumbnailUrl: d.thumb || null, type: d.type }),
      });
      const data = await res.json().catch(() => ({}));
      if (!data.ok) { alert(t("fav.saveError", data.error || t("common.unknown"))); return; }
      btn.dataset.fav = "1";
      btn.classList.add("on");
      btn.textContent = t("fav.in");
    }
  } catch (e) {
    alert(t("common.error", e.message));
  }
}

/* ---------------- Favorites ---------------- */

async function showFavorites() {
  state.currentView = "favorites";
  state.activeCategory = null;
  setNav("favorites");
  renderSources();
  const main = $("#content");
  main.innerHTML = `<div class="loading">${escapeHtml(t("fav.loading"))}</div>`;
  try {
    const favs = await getJSON(`${api}/favorites`);
    if (!favs || favs.length === 0) {
      main.innerHTML = `<div class="empty"><h2>${escapeHtml(t("fav.emptyTitle"))}</h2><p>${escapeHtml(t("fav.emptyText"))}</p></div>`;
      return;
    }
    const byType = { anime: [], manga: [] };
    for (const f of favs) (byType[f.type] || (byType[f.type] = [])).push(f);
    let html = "";
    for (const [type, list] of Object.entries(byType)) {
      if (!list || !list.length) continue;
      html += rowWrap(type === "manga" ? t("nav.manga") : t("nav.anime"), list.map((f) => favCard(f)).join(""));
    }
    main.innerHTML = html || `<div class="empty">${escapeHtml(t("fav.emptyTitle"))}</div>`;
  } catch (e) {
    main.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

function openFavorite(sourceId, type, url) {
  state.activeSource = { id: sourceId, type, name: "" };
  openEntry(sourceId, type, url, () => { setNav("favorites"); showFavorites(); });
}

function openLibraryEntry(sourceId, type, url, catId) {
  state.activeSource = { id: sourceId, type, name: "" };
  openEntry(sourceId, type, url, () => {
    if (catId != null) {
      const cat = ((state.categories && state.categories[type]) || []).find((c) => c.id === catId);
      if (cat) { showCategory(type, cat); return; }
    }
    goBrowse(type);
  });
}

/* ---------------- History (Anime + Manga) ---------------- */

function dedupeReadByManga(list, max) {
  const seen = new Set();
  const out = [];
  for (const r of list || []) {
    const key = watchEntryKey(r.sourceId, (r.mangaUrl || "").replace(/\/+$/, ""), "");
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(r);
    if (max != null && out.length >= max) break;
  }
  return out;
}

function historyWatchCard(w) {
  const pct = w.durationSeconds ? Math.min(100, Math.round((w.timeSeconds / w.durationSeconds) * 100)) : 0;
  const thumb = w.thumb
    ? `<img loading="lazy" src="/api/v1/proxy?sourceId=${w.sourceId}&url=${encodeURIComponent(w.thumb)}">`
    : `<div class="card-img-placeholder">${escapeHtml((w.animeTitle || "?").charAt(0).toUpperCase())}</div>`;
  return `
    <div class="card watch-card" onclick="openWatch('${w.sourceId}','${encodeURIComponent(w.animeUrl)}','${encodeURIComponent(w.epUrl)}','${escapeHtml(w.epName)}')">
      <button class="card-del" title="${escapeHtml(t("cat.delete"))}" onclick="event.stopPropagation();deleteWatchItem('${w.sourceId}','${encodeURIComponent(w.animeUrl)}','${encodeURIComponent(w.epUrl)}')">✕</button>
      ${thumb}
      <div class="card-title">${escapeHtml(w.animeTitle)}</div>
      <div class="card-sub watch-sub">${escapeHtml(w.epName)}</div>
      <div class="watch-bar"><div class="watch-bar-fill" style="width:${pct}%"></div></div>
    </div>`;
}

function readHistoryCard(r) {
  const thumb = r.thumb
    ? `<img loading="lazy" src="/api/v1/proxy?sourceId=${r.sourceId}&url=${encodeURIComponent(r.thumb)}">`
    : `<div class="card-img-placeholder">${escapeHtml((r.mangaTitle || "?").charAt(0).toUpperCase())}</div>`;
  return `
    <div class="card watch-card" onclick="openReadHistory('${r.sourceId}','${encodeURIComponent(r.mangaUrl)}','${encodeURIComponent(r.chapterUrl)}','${escapeHtml(r.chapterName)}')">
      <button class="card-del" title="${escapeHtml(t("cat.delete"))}" onclick="event.stopPropagation();deleteReadItem('${r.sourceId}','${encodeURIComponent(r.mangaUrl)}','${encodeURIComponent(r.chapterUrl)}')">✕</button>
      ${thumb}
      <div class="card-title">${escapeHtml(r.mangaTitle)}</div>
      <div class="card-sub watch-sub">${escapeHtml(r.chapterName)}</div>
    </div>`;
}

async function showHistory() {
  closeModal();
  destroyActivePlayers();
  state.currentView = "history";
  state.activeCategory = null;
  setNav("");
  renderSources();
  const main = $("#content");
  main.innerHTML = `<div class="loading">${escapeHtml(t("common.loading"))}</div>`;
  try {
    const [watchList, readList] = await Promise.all([
      loadWatchCache(true),
      getJSON(`${api}/history/read`).catch(() => []),
    ]);
    const animeHist = dedupeWatchByAnime((watchList || []).filter((w) => w && w.epUrl), 40);
    const mangaHist = dedupeReadByManga((readList || []).filter((r) => r && r.chapterUrl), 40);
    let html = `<div class="ext-head"><h2>${escapeHtml(t("history.title"))}</h2></div>`;
    if (animeHist.length) html += rowWrap(t("nav.anime"), animeHist.map((w) => historyWatchCard(w)).join(""));
    if (mangaHist.length) html += rowWrap(t("nav.manga"), mangaHist.map((r) => readHistoryCard(r)).join(""));
    if (!animeHist.length && !mangaHist.length) {
      html += `<div class="empty"><h2>${escapeHtml(t("history.title"))}</h2><p>${escapeHtml(t("history.empty"))}</p></div>`;
    }
    main.innerHTML = html;
  } catch (e) {
    main.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

async function openReadHistory(sourceId, mangaUrl, chapterUrl, chName) {
  navPush(() => showHistory());
  state.activeSource = { id: sourceId, type: "manga", name: "" };
  const main = $("#content");
  main.innerHTML = `<div class="loading">${escapeHtml(t("common.loading"))}</div>`;
  try {
    const d = await getJSON(`${api}/manga/${sourceId}/details?url=${encodeURIComponent(safeDecode(mangaUrl))}`);
    await renderDetail("manga", d);
    openChapter(encodeURIComponent(safeDecode(chapterUrl)), chName);
  } catch (e) {
    main.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

async function deleteWatchItem(sourceId, animeUrlEnc, epUrlEnc) {
  try {
    await fetch(`${api}/watch?sourceId=${encodeURIComponent(sourceId)}&animeUrl=${animeUrlEnc}&epUrl=${epUrlEnc}`, { method: "DELETE" });
    watchCache = null;
    showHistory();
  } catch (e) { }
}

async function deleteReadItem(sourceId, mangaUrlEnc, chapterUrlEnc) {
  try {
    await fetch(`${api}/history/read?sourceId=${encodeURIComponent(sourceId)}&mangaUrl=${mangaUrlEnc}&chapterUrl=${chapterUrlEnc}`, { method: "DELETE" });
    showHistory();
  } catch (e) { }
}

/* ---------------- Reader ---------------- */

async function openChapter(encUrl, name) {
  state.currentView = "reader";
  navPush(() => { if (state.detail) renderDetail(state.detail.type, state.detailObj); });
  const main = $("#content");
  main.innerHTML = `<div class="loading">${escapeHtml(t("reader.loadingPages"))}</div>`;
  try {
    const data = await getJSON(`${api}/manga/${state.activeSource.id}/pages?url=${encUrl}`);
    const pages = data.pages;
    if (!pages || pages.length === 0) { main.innerHTML = `<div class="error">${escapeHtml(t("reader.noPages"))}</div>`; return; }

    if (state.detail && state.detail.url) {
      const chDec = decodeURIComponent(encUrl);
      fetch(`${api}/favorites/progress`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          sourceId: String(state.activeSource.id),
          url: state.detail.url,
          lastReadUrl: chDec,
          lastReadName: name,
        }),
      }).catch(() => { });
      fetch(`${api}/library/progress`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          sourceId: String(state.activeSource.id),
          url: state.detail.url,
          lastReadUrl: chDec,
          lastReadName: name,
        }),
      }).catch(() => { });
      fetch(`${api}/history/read`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          sourceId: String(state.activeSource.id),
          mangaUrl: state.detail.url,
          chapterUrl: chDec,
          mangaTitle: state.detail.title || "",
          chapterName: name || "",
          thumb: state.detail.thumb || null,
        }),
      }).catch(() => { });
    }
    main.innerHTML = `
      <div class="reader-top">
        <button class="btn-ghost" onclick="goBack()">← ${escapeHtml(t("reader.back"))}</button>
        <h2 style="margin:0">${escapeHtml(name)}</h2>
      </div>
      <div class="viewer" id="viewer">
        ${pages.map((p) => `
          <img loading="lazy" src="/api/v1/proxy?sourceId=${state.activeSource.id}&url=${encodeURIComponent(p.imageUrl || "")}">`).join("")}
      </div>`;
  } catch (e) {
    main.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

/* ---------------- Player helpers / order / watch ---------------- */

function episodeOrder() {
  return userGet("episodeOrder") || "newest";
}
function setEpisodeOrder(o) {
  userSet("episodeOrder", o);
}
function sortEpisodes(list) {
  const arr = (list || []).slice();
  const hasNum = arr.some((e) => e.episode_number != null && e.episode_number !== 0);
  if (hasNum) arr.sort((a, b) => (Number(a.episode_number) || 0) - (Number(b.episode_number) || 0));
  return episodeOrder() === "oldest" ? arr : arr.reverse();
}
function toggleDetailOrder() {
  setEpisodeOrder(episodeOrder() === "oldest" ? "newest" : "oldest");
  if (state.detailObj && state.episodes) renderAnimeEpisodes(state.detailObj, state.episodes);
}
function togglePlayerOrder() {
  setEpisodeOrder(episodeOrder() === "oldest" ? "newest" : "oldest");
  renderPlayerEpisodes(state.episodes || [], state.currentEncUrl);
}
function setAutoPlay(v) { userSet("autoPlayNext", v ? "1" : "off"); }
function setAutoSource(v) { userSet("autoSource", v ? "1" : "off"); }

function renderAnimeEpisodes(d, eps) {
  const list = sortEpisodes(eps || []);
  const orderLabel = episodeOrder() === "oldest" ? t("player.orderOldest") : t("player.orderNewest");
  const epThumb = (e) => {
    if (e.preview_url) return `<img class="ep-thumb-img ready" src="/api/v1/proxy?sourceId=${state.activeSource.id}&url=${encodeURIComponent(e.preview_url)}">`;
    if (d && d.thumbnail_url) return `<img class="ep-thumb-img ready" src="/api/v1/proxy?sourceId=${state.activeSource.id}&url=${encodeURIComponent(d.thumbnail_url)}">`;
    return "";
  };
  const items = list.map((e, i) => `
    <div class="ep-card" onclick="openEpisode('${encodeURIComponent(e.url)}','${escapeHtml(e.name)}')">
      <div class="ep-thumb">
        <span class="ep-num">E${e.episode_number ?? i + 1}</span>
        ${epThumb(e)}
      </div>
      <div class="ep-name">${escapeHtml(e.name)}</div>
    </div>`).join("");
  $("#entryList").innerHTML = `<div class="list-title">${escapeHtml(t("detail.episodes"))}
      <button class="order-btn" onclick="toggleDetailOrder()" title="${escapeHtml(t("player.orderHint"))}">${escapeHtml(t("player.orderIcon"))} ${escapeHtml(orderLabel)}</button>
    </div>` +
    (items ? `<div class="ep-grid">${items}</div>` : `<div class="empty">${escapeHtml(t("detail.noEpisodes"))}</div>`);
}

function pickBestVideo(videos) {
  let best = 0, bestRes = -1;
  (videos || []).forEach((v, i) => {
    const res = parseInt(v.resolution, 10) || 0;
    if (res > bestRes) { bestRes = res; best = i; }
  });
  return best;
}

function fmtTime(s) {
  s = Math.max(0, Math.floor(s || 0));
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = s % 60;
  const mm = m < 10 ? "0" + m : "" + m;
  const ss = sec < 10 ? "0" + sec : "" + sec;
  return h > 0 ? `${h}:${mm}:${ss}` : `${m}:${ss}`;
}

let toastTimer = null;
function toast(msg) {
  const el = $("#resumeToast");
  if (!el) return;
  el.textContent = msg;
  el.classList.remove("hidden");
  if (toastTimer) clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { const x = $("#resumeToast"); if (x) x.classList.add("hidden"); }, 4000);
}

/* ---------------- Watch history / resume (server DB) ---------------- */

function safeDecode(s) { try { return decodeURIComponent(s); } catch (e) { return s; } }
function watchEntryKey(sourceId, animeUrl, epUrl) { return `${sourceId}|||${animeUrl}|||${epUrl}`; }
function currentWatchEntry() {
  if (!state.activeSource || !state.detail || !state.currentEncUrl) return null;
  const key = watchEntryKey(state.activeSource.id, safeDecode(state.detail.url), safeDecode(state.currentEncUrl));
  return { key, sourceId: String(state.activeSource.id), type: "anime", animeUrl: safeDecode(state.detail.url),
    epUrl: safeDecode(state.currentEncUrl), animeTitle: state.detail.title || "",
    epName: state.currentEpName || "", thumb: state.detail.thumb || "", time: 0, duration: 0,
    updatedAt: Date.now(), completed: false, episodeNumber: state.currentEpNumber != null ? state.currentEpNumber : null };
}

let watchCache = null;
let watchCacheAt = 0;
async function loadWatchCache(force) {
  if (watchCache !== null && !force && Date.now() - watchCacheAt < 20000) return watchCache;
  try {
    const res = await fetch(`${api}/watch`);
    if (res.ok) { watchCache = await res.json(); watchCacheAt = Date.now(); }
  } catch (e) { }
  return watchCache || [];
}
function savedWatchFor(sourceId, animeUrl, epUrl) {
  const key = watchEntryKey(sourceId, animeUrl, epUrl);
  return (watchCache || []).find((w) => watchEntryKey(w.sourceId, w.animeUrl, w.epUrl) === key) || null;
}
function upsertWatchCache(w) {
  watchCache = watchCache || [];
  const key = watchEntryKey(w.sourceId, w.animeUrl, w.epUrl);
  const i = watchCache.findIndex((x) => watchEntryKey(x.sourceId, x.animeUrl, x.epUrl) === key);
  const entry = { sourceId: w.sourceId, animeUrl: w.animeUrl, epUrl: w.epUrl, animeTitle: w.animeTitle,
    epName: w.epName, thumb: w.thumb, timeSeconds: w.time, durationSeconds: w.duration,
    updatedAt: w.updatedAt, completed: w.completed || false, episodeNumber: w.episodeNumber };
  if (i >= 0) watchCache[i] = Object.assign({}, watchCache[i], entry);
  else watchCache.unshift(entry);
  watchCache = watchCache.slice(0, 40);
}
function removeWatchCache(w) {
  watchCache = (watchCache || []).filter((x) => watchEntryKey(x.sourceId, x.animeUrl, x.epUrl) !== watchEntryKey(w.sourceId, w.animeUrl, w.epUrl));
}

async function saveWatchProgress(time, duration, completed) {
  const e = currentWatchEntry(); if (!e) return;
  const dur = Number.isFinite(duration) && duration > 0 ? duration : 0;
  const pos = Number.isFinite(time) && time > 0 ? time : 0;
  const isCompleted = Boolean(completed) || (dur > 0 && (pos >= dur * 0.85 || dur - pos <= 15));
  e.time = pos;
  e.duration = dur;
  e.completed = isCompleted;
  e.updatedAt = Date.now();
  upsertWatchCache(e);
  try {
    await fetch(`${api}/watch`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        sourceId: e.sourceId, animeUrl: e.animeUrl, epUrl: e.epUrl,
        animeTitle: e.animeTitle, epName: e.epName, thumb: e.thumb,
        timeSeconds: e.time, durationSeconds: e.duration, completed: e.completed,
        episodeNumber: e.episodeNumber,
      }),
    });
    if (e.completed) syncToAniList(e);
  } catch (err) { }
}
async function clearWatchProgress() {
  const e = currentWatchEntry(); if (!e) return;
  removeWatchCache(e);
  try {
    await fetch(`${api}/watch?sourceId=${encodeURIComponent(e.sourceId)}&animeUrl=${encodeURIComponent(e.animeUrl)}&epUrl=${encodeURIComponent(e.epUrl)}`, { method: "DELETE" });
  } catch (err) { }
}
// "Continue watching" shows ONE card per anime, not one per episode. The list
// is already ordered by most-recently-watched, so keep the first (latest)
// entry per anime and skip repeats of the same title. Trailing slashes are
// stripped so harmless URL variations never create duplicates.
function dedupeWatchByAnime(list, max) {
  const seen = new Set();
  const out = [];
  for (const w of list || []) {
    const key = watchEntryKey(w.sourceId, (w.animeUrl || "").replace(/\/+$/, ""), "");
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(w);
    if (max != null && out.length >= max) break;
  }
  return out;
}
async function listWatch() {
  const list = await loadWatchCache();
  return dedupeWatchByAnime((list || []).filter((w) => w && w.epUrl), 12);
}
function watchCard(w) {
  const pct = w.durationSeconds ? Math.min(100, Math.round((w.timeSeconds / w.durationSeconds) * 100)) : 0;
  const thumb = w.thumb
    ? `<img loading="lazy" src="/api/v1/proxy?sourceId=${w.sourceId}&url=${encodeURIComponent(w.thumb)}">`
    : `<div class="card-img-placeholder">${escapeHtml((w.animeTitle || "?").charAt(0).toUpperCase())}</div>`;
  return `
    <div class="card watch-card" onclick="openWatch('${w.sourceId}','${encodeURIComponent(w.animeUrl)}','${encodeURIComponent(w.epUrl)}','${escapeHtml(w.epName)}')">
      ${thumb}
      <div class="card-title">${escapeHtml(w.animeTitle)}</div>
      <div class="card-sub watch-sub">${escapeHtml(w.epName)}</div>
      <div class="watch-bar"><div class="watch-bar-fill" style="width:${pct}%"></div></div>
    </div>`;
}
async function openWatch(sourceId, animeUrl, epUrl, epName) {
  navPush(() => { setNav("home"); renderHome(); });
  state.activeSource = { id: sourceId, type: "anime", name: "" };
  const main = $("#content");
  main.innerHTML = `<div class="loading">${escapeHtml(t("common.loading"))}</div>`;
  try {
    const d = await getJSON(`${api}/anime/${sourceId}/details?url=${encodeURIComponent(safeDecode(animeUrl))}`);
    await renderDetail("anime", d);
    openEpisode(encodeURIComponent(safeDecode(epUrl)), epName, true);
  } catch (e) {
    main.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

function nextEpisode() {
  const eps = sortEpisodes(state.episodes || []);
  if (!eps.length || !state.currentEncUrl) return null;
  const cur = decodeURIComponent(state.currentEncUrl);
  const idx = eps.findIndex((e) => decodeURIComponent(e.url) === cur);
  if (idx < 0 || idx >= eps.length - 1) return null;
  return eps[idx + 1];
}
function attemptPlay(video) {
  if (!video) return;
  const p = video.play && video.play();
  if (p && p.catch) p.catch(() => { });
}
function maybeResume(video) {
  const e = currentWatchEntry();
  if (!e) return;
  const saved = savedWatchFor(e.sourceId, e.animeUrl, e.epUrl);
  if (!saved) return;
  const savedTime = saved.timeSeconds || 0;
  const savedDur = saved.durationSeconds || 0;
  const nearEnd = savedDur > 0 && savedTime > savedDur - 15;
  if (saved.completed || savedTime < 10 || nearEnd) return;
  const sec = savedTime;
  const doResume = () => {
    try { if (!video.currentTime || video.currentTime < sec - 2) video.currentTime = sec; } catch (_) { }
    attemptPlay(video);
  };
  if (video.readyState >= 1) doResume();
  else video.addEventListener("loadedmetadata", doResume, { once: true });
  toast(t("player.resuming", fmtTime(sec)));
}
function bindVideoEvents(video) {
  if (video.__bound) return;
  video.__bound = true;
  let lastSave = 0;
  video.addEventListener("timeupdate", () => {
    const now = Date.now();
    if (now - lastSave < 3000) return;
    lastSave = now;
    saveWatchProgress(video.currentTime, video.duration);
  });
  video.addEventListener("pause", () => saveWatchProgress(video.currentTime, video.duration));
  video.addEventListener("ended", async () => {
    await saveWatchProgress(video.duration || video.currentTime, video.duration || 0, true);
    if (userGet("autoPlayNext") !== "off") {
      const nx = nextEpisode();
      if (nx) openEpisode(encodeURIComponent(nx.url), nx.name, true);
    }
  });
}
function restartEpisode() {
  const e = currentWatchEntry();
  if (e) clearWatchProgress();
  const x = $("#resumeToast"); if (x) x.classList.add("hidden");
  const v = $("#videoPlayer");
  if (v) { try { v.currentTime = 0; } catch (_) { } attemptPlay(v); }
}

/* ---------------- AniList sync ---------------- */

const ANILIST_API = "https://graphql.anilist.co/graphql";
function anilistClientId() { return (userGet("anilist.clientId") || "").trim(); }
function anilistToken() { return userGet("anilist.token") || ""; }
function anilistSyncOn() { return userGet("anilist.sync") !== "off"; }
function anilistMediaCache() { try { return JSON.parse(userGet("anilist.media") || "{}"); } catch (e) { return {}; } }
function anilistSaveMediaCache(c) { try { userSet("anilist.media", JSON.stringify(c)); } catch (e) { } }

async function anilistGraphql(query, vars) {
  const res = await fetch(ANILIST_API, {
    method: "POST",
    headers: { "Content-Type": "application/json", "Accept": "application/json", "Authorization": "Bearer " + anilistToken() },
    body: JSON.stringify({ query, variables: vars }),
  });
  if (!res.ok) throw new Error("AniList HTTP " + res.status);
  return res.json();
}

async function anilistUsername() {
  try {
    const d = await anilistGraphql("query { Viewer { name } }", {});
    return d && d.data && d.data.Viewer ? d.data.Viewer.name : null;
  } catch (e) { return null; }
}

async function syncToAniList(entry) {
  if (!anilistSyncOn()) return;
  if (!anilistToken()) return;
  if (!entry || !entry.episodeNumber || !entry.animeTitle) return;
  try {
    const cache = anilistMediaCache();
    const mkey = `${entry.sourceId}|||${entry.animeUrl}`;
    let mediaId = cache[mkey];
    if (!mediaId) {
      const s = await anilistGraphql("query($s: String) { Media(search: $s, type: ANIME) { id } }", { s: entry.animeTitle });
      const media = s && s.data && s.data.Media;
      if (!media || !media.id) return;
      mediaId = media.id;
      cache[mkey] = mediaId;
      anilistSaveMediaCache(cache);
    }
    let synced = {};
    try { synced = JSON.parse(userGet("anilist.synced") || "{}"); } catch (e) { }
    if ((synced[mkey] || 0) >= entry.episodeNumber) return;
    const status = entry.completed ? "COMPLETED" : "CURRENT";
    await anilistGraphql(
      "mutation($id: Int, $p: Int, $st: MediaListStatus) { SaveMediaListEntry(mediaId: $id, progress: $p, status: $st) { id progress } }",
      { id: mediaId, p: entry.episodeNumber, st: status },
    );
    synced[mkey] = entry.episodeNumber;
    userSet("anilist.synced", JSON.stringify(synced));
  } catch (e) {
    console.log("[miwayomi] AniList sync failed: " + e.message);
  }
}

function connectAniList() {
  const cid = anilistClientId();
  if (!cid) { alert(t("anilist.needClientId")); return; }
  const redirect = encodeURIComponent(location.origin + "/index.html");
  const url = `https://anilist.co/api/v2/oauth/authorize?client_id=${encodeURIComponent(cid)}&response_type=token&redirect_uri=${redirect}`;
  window.open(url, "_blank", "width=520,height=720");
}

function disconnectAniList() {
  userDel("anilist.token");
  userDel("anilist.media");
  userDel("anilist.synced");
  refreshAniListUi();
  toast(t("anilist.disconnected"));
}

async function refreshAniListUi() {
  const status = $("#anilistStatus");
  if (!status) return;
  const cid = anilistClientId();
  const token = anilistToken();
  if (!cid) { status.innerHTML = `<span class="anilist-off">${escapeHtml(t("anilist.noClient"))}</span>`; return; }
  if (!token) { status.innerHTML = `<span class="anilist-off">${escapeHtml(t("anilist.notConnected"))}</span>`; return; }
  const name = await anilistUsername();
  status.innerHTML = name
    ? `<span class="anilist-on">${escapeHtml(t("anilist.connectedAs", name))}</span>`
    : `<span class="anilist-off">${escapeHtml(t("anilist.tokenInvalid"))}</span>`;
}

function setAniListSync(v) { userSet("anilist.sync", v ? "1" : "off"); }
function setAniListClientId(v) {
  userSet("anilist.clientId", v);
  refreshAniListUi();
}

function handleAniListHash() {
  const h = location.hash || "";
  if (!h.includes("access_token=")) return;
  const params = new URLSearchParams(h.replace(/^#/, ""));
  const token = params.get("access_token");
  if (token) {
    userSet("anilist.token", token);
    try { history.replaceState(null, "", location.pathname + location.search); } catch (e) { location.hash = ""; }
    refreshAniListUi();
    toast(t("anilist.connected"));
  }
}

/* ---------------- Player ---------------- */

async function openEpisode(encUrl, name, noPush) {
  state.currentView = "player";
  if (!noPush) navPush(() => { if (state.detail) renderDetail(state.detail.type, state.detailObj); });
  state.currentEncUrl = encUrl;
  state.currentEpName = name || "";
  const main = $("#content");
  main.innerHTML = `<div class="loading">${escapeHtml(t("player.fetching"))}</div>`;
  try {
    const data = await getJSON(`${api}/anime/${state.activeSource.id}/videos?url=${encUrl}`);
    const videos = data.videos || [];
    if (!videos || videos.length === 0) { main.innerHTML = `<div class="error">${escapeHtml(t("player.noVideos"))}</div>`; return; }

    let eps = [];
    if (state.detail && state.detail.url) {
      try {
        const e = await getJSON(`${api}/anime/${state.activeSource.id}/episodes?url=${encodeURIComponent(state.detail.url)}`);
        eps = e.episodes || [];
      } catch (err) { }
    }
    state.episodes = eps;
    window.__videos = videos;
    const curEp = (eps || []).find((e) => decodeURIComponent(e.url) === decodeURIComponent(encUrl));
    state.currentEpNumber = curEp && curEp.episode_number != null ? curEp.episode_number : null;
    await loadWatchCache();

    const autoNext = userGet("autoPlayNext") !== "off";
    const autoSrc = userGet("autoSource") !== "off";

    main.innerHTML = `
      <div class="reader-top">
        <button class="btn-ghost" onclick="goBack()">← ${escapeHtml(t("reader.back"))}</button>
        <div class="player-title">${escapeHtml(name)}</div>
      </div>
      <div class="player-wrap">
        <div class="player-main">
          <video id="videoPlayer" controls></video>
          <div class="video-item" style="margin-top:12px">
            <span id="playingLabel">${escapeHtml(t("player.select"))}</span>
            <span id="qualityBtns"></span>
            <button class="btn-ghost" onclick="restartEpisode()" title="${escapeHtml(t("player.restart"))}" style="font-size:18px">↺</button>
          </div>
          <div class="player-controls">
            <label class="pctl"><input type="checkbox" id="autoPlayCb" ${autoNext ? "checked" : ""} onchange="setAutoPlay(this.checked)"> ${escapeHtml(t("player.autoNext"))}</label>
            <label class="pctl"><input type="checkbox" id="autoSrcCb" ${autoSrc ? "checked" : ""} onchange="setAutoSource(this.checked)"> ${escapeHtml(t("player.autoSource"))}</label>
          </div>
          <div id="resumeToast" class="resume-toast hidden"></div>
        </div>
        <div class="player-episodes" id="playerEpisodes"></div>
      </div>`;

    renderQuality(videos);
    renderPlayerEpisodes(eps, encUrl);
    if (autoSrc) {
      playVideo(pickBestVideo(videos));
      attemptPlay($("#videoPlayer"));
    } else if (videos.length === 1) playVideo(0);
  } catch (e) {
    main.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

function renderQuality(videos) {
  const wrap = $("#qualityBtns");
  if (!wrap) return;
  wrap.innerHTML = videos.map((v, i) =>
    `<button class="qbtn" data-i="${i}" style="margin-left:6px" onclick="playVideo(${i})">${escapeHtml(v.resolution ? v.resolution + "p" : (v.videoTitle || i + 1))}</button>`).join("");
}
function setQualityActive(i) {
  document.querySelectorAll("#qualityBtns .qbtn").forEach((b) => b.classList.toggle("active", Number(b.dataset.i) === i));
}

function renderPlayerEpisodes(eps, currentEnc) {
  const box = $("#playerEpisodes");
  if (!box) return;
  const list = sortEpisodes(eps || []);
  const orderLabel = episodeOrder() === "oldest" ? t("player.orderOldest") : t("player.orderNewest");
  box.innerHTML = `<div class="list-title">${escapeHtml(t("detail.episodes"))}
      <button class="order-btn" onclick="togglePlayerOrder()" title="${escapeHtml(t("player.orderHint"))}">${escapeHtml(t("player.orderIcon"))} ${escapeHtml(orderLabel)}</button>
    </div>` +
    (list.length ? list.map((e, i) => `
      <div class="player-episode ${decodeURIComponent(currentEnc) === decodeURIComponent(e.url) ? "active" : ""}" onclick="openEpisode('${encodeURIComponent(e.url)}','${escapeHtml(e.name)}',true)">
        <span class="pe-num">E${e.episode_number ?? i + 1}</span><span>${escapeHtml(e.name)}</span>
      </div>`).join("") : `<div class="empty">${escapeHtml(t("detail.noEpisodes"))}</div>`);
}

function attachSubtitleTracks(video, v, headersEnc) {
  const subs = Array.isArray(v.subtitleTracks) ? v.subtitleTracks : [];
  subs.forEach((sub, idx) => {
    if (!sub || !sub.url) return;
    const tr = document.createElement("track");
    tr.kind = "subtitles";
    tr.label = sub.lang || `Subtitle ${idx + 1}`;
    tr.srclang = (sub.lang || "und").slice(0, 8);
    tr.src = `/api/v1/proxy?sourceId=${state.activeSource.id}&url=${encodeURIComponent(sub.url)}&headers=${headersEnc}`;
    if (idx === 0) tr.default = true;
    video.appendChild(tr);
  });
}

function playVideo(i) {
  const videos = window.__videos || [];
  const v = videos[i];
  if (!v) return;
  const video = $("#videoPlayer");
  if (!video) return;
  const switchAt = video.currentTime && video.currentTime > 5 ? video.currentTime : null;
  destroyActivePlayers();

  const headers = v.headers ? Object.entries(v.headers).map(([k, val]) => `${k}: ${val}`).join("\n") : "";
  const url = encodeURIComponent(v.videoUrl || "");
  const headersEnc = encodeURIComponent(headers);
  const proxyBase = `/api/v1/proxy?sourceId=${state.activeSource.id}&url=${url}&headers=${headersEnc}`;
  const hlsProxy = `/api/v1/hls?sourceId=${state.activeSource.id}&url=${url}&headers=${headersEnc}`;
  const dashProxy = `/api/v1/dash?sourceId=${state.activeSource.id}&url=${url}&headers=${headersEnc}`;
  const label = $("#playingLabel");
  if (label) label.textContent = t("player.playing", v.videoTitle || t("player.video"));
  setQualityActive(i);
  bindVideoEvents(video);
  attachSubtitleTracks(video, v, headersEnc);

  if (switchAt != null) {
    const restoreSwitch = () => {
      try { video.currentTime = switchAt; } catch (_) { }
      attemptPlay(video);
    };
    video.addEventListener("loadedmetadata", restoreSwitch, { once: true });
  } else {
    maybeResume(video);
  }

  const videoUrl = v.videoUrl || "";
  const isHls = videoUrl.includes(".m3u8");
  const isDash = videoUrl.includes(".mpd");

  if (isDash && window.dashjs) {
    const player = dashjs.MediaPlayer().create();
    const initialDashUrl = headers ? dashProxy : v.videoUrl;
    player.initialize(video, initialDashUrl, true);
    if (!headers) {
      player.on(dashjs.MediaPlayer.events.ERROR, (e) => {
        if (e && e.error && (e.error.code === 27 || e.error.code === 25)) {
          try { player.reset(); } catch (_) { }
          const p2 = dashjs.MediaPlayer().create();
          p2.initialize(video, dashProxy, true);
          window.__dashPlayer = p2;
        }
      });
    }
    window.__dashPlayer = player;
  } else if (isHls && window.Hls && Hls.isSupported()) {
    const hls = new Hls({ maxBufferLength: 60 });
    hls.loadSource(hlsProxy);
    hls.attachMedia(video);
    hls.on(Hls.Events.ERROR, (evt, data) => {
      if (data.fatal) {
        if (data.type === Hls.ErrorTypes.NETWORK_ERROR) hls.startLoad();
        else if (data.type === Hls.ErrorTypes.MEDIA_ERROR) hls.recoverMediaError();
        else video.controls = true;
      }
    });
    window.__hlsPlayer = hls;
  } else if (video.canPlayType("application/vnd.apple.mpegurl")) {
    video.src = hlsProxy;
  } else {
    video.src = proxyBase;
  }
}

function statusText(s) {
  const map = {
    0: t("common.unknown"), 1: t("detail.airing"), 2: t("detail.completed"),
    3: t("detail.licensed"), 4: t("detail.finished"), 5: t("detail.cancelled"), 6: t("detail.onHiatus"),
  };
  return map[s] ? t("detail.status", map[s]) : "";
}

/* ---------------- Settings ---------------- */

function openSettings() {
  const box = $("#modalBox");
  box.innerHTML = `
    <h3>${escapeHtml(t("settings.title"))}</h3>
    <div class="settings-group">
      <h4>${escapeHtml(t("settings.appearance"))}</h4>
      <div class="setting-row">
        <div class="st-lbl"><b>${escapeHtml(t("settings.language"))}</b><span>${escapeHtml(t("settings.languageHint"))}</span></div>
        <select onchange="setLang(this.value)">${AVAILABLE_LANGS.map((l) => `<option value="${l}" ${currentLang() === l ? "selected" : ""}>${l.toUpperCase()}</option>`).join("")}</select>
      </div>
    </div>
    <div class="settings-group">
      <h4>${escapeHtml(t("settings.server"))}</h4>
      <div class="setting-row">
        <div class="st-lbl"><b>${escapeHtml(t("settings.health"))}</b><span id="setHealth">…</span></div>
      </div>
      <div class="setting-row">
        <div class="st-lbl"><b>${escapeHtml(t("settings.extensionsDir"))}</b><span>${escapeHtml(t("settings.extensionsDirHint"))}</span></div>
      </div>
    </div>
    ${state.auth && state.auth.enabled ? `
    <div class="settings-group">
      <h4>${escapeHtml(t("auth.title"))}</h4>
      <div class="setting-row">
        <div class="st-lbl">
          <b>${escapeHtml(t("auth.signedInAs", state.auth.username || "admin"))} <span class="role-badge ${state.auth.role === "admin" ? "" : "user"}">${escapeHtml(state.auth.role === "admin" ? t("auth.roleAdmin") : t("auth.roleUser"))}</span></b>
          <span>${escapeHtml(state.auth.role === "admin" ? t("auth.usersTitle") : (state.auth.lockedByEnv && state.auth.userId === 1 ? t("auth.managedByEnv") : t("auth.sessionActive")))}</span>
        </div>
        <button class="btn-primary" onclick="openAccountScreen(true)">${escapeHtml(state.auth.role === "admin" ? t("auth.manageUsers") : t("auth.manage"))}</button>
      </div>
    </div>` : ""}
    <div class="settings-group">
      <h4>${escapeHtml(t("cat.title"))}</h4>
      <div class="setting-row">
        <div class="st-lbl"><b>${escapeHtml(t("cat.title"))}</b><span>${escapeHtml(t("nav.anime"))} · ${escapeHtml(t("nav.manga"))}</span></div>
        <button class="btn-primary" onclick="openCategoriesScreen(null, true)">${escapeHtml(t("cat.manage"))}</button>
      </div>
    </div>
    <div class="settings-group">
      <h4>${escapeHtml(t("anilist.title"))}</h4>
      <div class="setting-row">
        <div class="st-lbl"><b>${escapeHtml(t("anilist.clientId"))}</b><span>${escapeHtml(t("anilist.clientIdHint", location.origin + "/index.html"))}</span></div>
        <input id="anilistClientId" type="text" value="${escapeHtml(anilistClientId())}" placeholder="12345" onchange="setAniListClientId(this.value)" style="max-width:180px">
      </div>
      <div class="setting-row">
        <div class="st-lbl"><b>${escapeHtml(t("anilist.status"))}</b><span id="anilistStatus">…</span></div>
        <span>
          ${anilistToken()
            ? `<button onclick="disconnectAniList()">${escapeHtml(t("anilist.disconnect"))}</button>`
            : `<button class="btn-primary" onclick="connectAniList()">${escapeHtml(t("anilist.connect"))}</button>`}
        </span>
      </div>
      <div class="setting-row">
        <div class="st-lbl"><b>${escapeHtml(t("anilist.sync"))}</b><span>${escapeHtml(t("anilist.syncHint"))}</span></div>
        <input type="checkbox" id="anilistSyncCb" ${anilistSyncOn() ? "checked" : ""} onchange="setAniListSync(this.checked)">
      </div>
    </div>
    <div class="pref-actions">
      <button class="btn-primary" onclick="closeModal()">${escapeHtml(t("common.close"))}</button>
    </div>`;
  openModal();
  refreshAniListUi();
  fetch(`${api}/health`).then((r) => r.json()).then((d) => {
    const el = $("#setHealth");
    if (el) el.textContent = `${d.service} · manga ${d.mangaSources} · anime ${d.animeSources}`;
  }).catch(() => { });
}

let accountModalFromSettings = false;
function openAccountScreen(fromSettings) {
  if (!state.auth || !state.auth.enabled) return;
  if (typeof fromSettings === "boolean") accountModalFromSettings = fromSettings;
  renderAccountScreen();
  openModal();
}

function renderAccountScreen() {
  const box = $("#modalBox");
  if (!box || !state.auth) return;
  const isAdmin = state.auth.role === "admin";
  const canChangePass = !(state.auth.lockedByEnv && state.auth.userId === 1);
  box.innerHTML = `
    <div class="modal-subhead">
      ${accountModalFromSettings ? `<button onclick="openSettings()">${escapeHtml(t("reader.back"))}</button>` : ""}
      <h3>${escapeHtml(isAdmin ? t("auth.usersTitle") : t("auth.title"))}</h3>
    </div>
    <div class="settings-group">
      <h4>${escapeHtml(t("auth.title"))}</h4>
      <div class="setting-row">
        <div class="st-lbl">
          <b>${escapeHtml(t("auth.signedInAs", state.auth.username || "admin"))} <span class="role-badge ${isAdmin ? "" : "user"}">${escapeHtml(isAdmin ? t("auth.roleAdmin") : t("auth.roleUser"))}</span></b>
          <span>${escapeHtml(!canChangePass ? t("auth.managedByEnv") : t("auth.sessionActive"))}</span>
        </div>
        <button class="btn-danger" onclick="logout()">${escapeHtml(t("auth.signOut"))}</button>
      </div>
      ${canChangePass ? `
      <div class="setting-row" style="flex-wrap:wrap;gap:8px">
        <div class="st-lbl"><b>${escapeHtml(t("auth.changePass"))}</b><span id="authPassMsg"></span></div>
        <div style="display:flex;gap:6px;flex-wrap:wrap">
          <input id="curPassInput" type="password" placeholder="${escapeHtml(t("auth.currentPass"))}" style="max-width:150px">
          <input id="newPassInput" type="password" placeholder="${escapeHtml(t("auth.newPass"))}" style="max-width:150px">
          <button class="btn-primary" onclick="changePassword()">${escapeHtml(t("common.save"))}</button>
        </div>
      </div>` : ""}
    </div>
    ${isAdmin ? `
    <div class="settings-group">
      <h4>${escapeHtml(t("auth.usersTitle"))}</h4>
      <div class="setting-row">
        <div class="st-lbl"><b>${escapeHtml(t("auth.allowSignup"))}</b><span>${escapeHtml(t("auth.allowSignupHint"))}</span></div>
        <input type="checkbox" id="allowSignupCb" ${state.auth.allowSignup ? "checked" : ""} onchange="toggleAllowSignup(this.checked)">
      </div>
      <div class="setting-row" style="flex-wrap:wrap;gap:8px">
        <div class="st-lbl"><b>${escapeHtml(t("auth.addUser"))}</b><span id="adminUserMsg"></span></div>
        <div style="display:flex;gap:6px;flex-wrap:wrap;align-items:center">
          <input id="newUsernameInput" type="text" placeholder="${escapeHtml(t("auth.usernamePh"))}" style="max-width:130px" onkeydown="if(event.key==='Enter')createUserAdmin()">
          <input id="newUserPassInput" type="password" placeholder="${escapeHtml(t("auth.newPass"))}" style="max-width:130px" onkeydown="if(event.key==='Enter')createUserAdmin()">
          <select id="newUserRoleSelect">
            <option value="user">${escapeHtml(t("auth.roleUser"))}</option>
            <option value="admin">${escapeHtml(t("auth.roleAdmin"))}</option>
          </select>
          <button class="btn-primary" onclick="createUserAdmin()">${escapeHtml(t("cat.add"))}</button>
        </div>
      </div>
      <div id="usersList" class="user-list"></div>
    </div>` : ""}
    <div class="pref-actions">
      <button class="btn-primary" onclick="closeModal()">${escapeHtml(t("common.close"))}</button>
    </div>`;
  if (isAdmin) loadAdminUsers();
}

let catTab = "anime";
let catModalFromSettings = false;
function openCategoriesScreen(tab, fromSettings) {
  if (tab === "anime" || tab === "manga") catTab = tab;
  if (typeof fromSettings === "boolean") catModalFromSettings = fromSettings;
  renderCategoriesScreen();
  openModal();
}

function renderCategoriesScreen() {
  const box = $("#modalBox");
  if (!box) return;
  const cats = state.categories?.[catTab] || [];
  const rows = cats.length
    ? cats.map((c) => `
        <div class="ext-src-row">
          <strong>${escapeHtml(c.name)}</strong>
          <div class="ext-actions">
            <button onclick="renameCategory(${c.id}, decodeURIComponent('${encodeURIComponent(c.name)}'))">${escapeHtml(t("cat.edit"))}</button>
            <button class="ext-gear ext-del" title="${escapeHtml(t("cat.delete"))}" onclick="deleteCategory(${c.id}, decodeURIComponent('${encodeURIComponent(c.name)}'))">${TRASH_SVG}</button>
          </div>
        </div>`).join("")
    : `<div class="empty"><p>${escapeHtml(t("cat.empty"))}</p></div>`;

  box.innerHTML = `
    <div class="modal-subhead">
      ${catModalFromSettings ? `<button onclick="openSettings()">${escapeHtml(t("reader.back"))}</button>` : ""}
      <h3>${escapeHtml(t("cat.title"))}</h3>
    </div>
    <div class="ext-subtabs">
      <button class="ext-subtab ${catTab === "anime" ? "active" : ""}" onclick="openCategoriesScreen('anime')">${escapeHtml(t("nav.anime"))}</button>
      <button class="ext-subtab ${catTab === "manga" ? "active" : ""}" onclick="openCategoriesScreen('manga')">${escapeHtml(t("nav.manga"))}</button>
    </div>
    <div class="cat-mgr-add" style="margin-bottom:14px">
      <input id="newCat_${catTab}" type="text" placeholder="${escapeHtml(t("cat.addPh"))}" onkeydown="if(event.key==='Enter')createCategory('${catTab}')">
      <button class="btn-primary" onclick="createCategory('${catTab}')">${escapeHtml(t("cat.add"))}</button>
    </div>
    <div class="src-modal-list" style="margin:8px 0 0">${rows}</div>
    <div class="pref-actions">
      <button class="btn-primary" onclick="closeModal()">${escapeHtml(t("common.close"))}</button>
    </div>`;
}

async function refreshCategoryViews() {
  await loadCategories();
  renderSources();
  const modalOpen = !$("#modal")?.classList.contains("hidden");
  if (modalOpen && $("#newCat_anime, #newCat_manga")) renderCategoriesScreen();
  if (state.currentView === "home") renderHome();
  else if (state.currentView === "anime" || state.currentView === "manga") renderTypeLibrary(state.currentView);
}

async function createCategory(type) {
  const input = $(`#newCat_${type}`);
  const name = (input && input.value.trim()) || "";
  if (!name) return;
  try {
    const res = await fetch(`${api}/categories`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ type, name }),
    });
    const d = await res.json().catch(() => ({}));
    if (d.ok) await refreshCategoryViews();
    else alert(d.error || t("common.unknown"));
  } catch (e) { alert(t("common.error", e.message)); }
}

async function renameCategory(id, oldName) {
  const name = prompt(t("cat.renamePrompt"), oldName);
  if (!name || !name.trim() || name.trim() === oldName) return;
  try {
    const res = await fetch(`${api}/categories/${id}`, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ name: name.trim() }),
    });
    const d = await res.json().catch(() => ({}));
    if (d.ok) await refreshCategoryViews();
  } catch (e) { alert(t("common.error", e.message)); }
}

async function deleteCategory(id, name) {
  if (!confirm(t("cat.confirmDelete", name))) return;
  try {
    const res = await fetch(`${api}/categories/${id}`, { method: "DELETE" });
    const d = await res.json().catch(() => ({}));
    if (d.ok) await refreshCategoryViews();
  } catch (e) { alert(t("common.error", e.message)); }
}

/* ---------------- Source prefs ---------------- */

async function openSourcePrefs() {
  return openSourcePrefsFor(state.activeSource);
}

async function openSourcePrefsFor(s, returnTo) {
  if (!s) return;
  state.editingPrefSource = s;
  state.prefReturnFn = typeof returnTo === "function" ? returnTo : null;
  const box = $("#modalBox");
  box.innerHTML = `<div class="loading">${escapeHtml(t("prefs.loading"))}</div>`;
  openModal();
  try {
    const d = await getJSON(`${api}/sources/${s.id}/prefs`);
    box.innerHTML = renderPrefs(s, d);
  } catch (e) {
    box.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

function returnFromSourcePrefs() {
  const fn = state.prefReturnFn;
  state.editingPrefSource = null;
  state.prefReturnFn = null;
  if (typeof fn === "function") fn();
  else closeModal();
}

function resolvePrefSummary(p) {
  if (!p.summary) return "";
  if (p.summary !== "%s") return p.summary;
  if (p.type === "list") {
    const idx = (p.values || []).indexOf(p.value);
    return idx >= 0 ? ((p.labels || [])[idx] ?? p.value ?? "") : (p.value || "");
  }
  return p.value || "";
}

function renderPrefs(s, d) {
  const hasBack = typeof state.prefReturnFn === "function";
  const head = hasBack
    ? `<div class="modal-subhead"><button onclick="returnFromSourcePrefs()">${escapeHtml(t("reader.back"))}</button><h3>${escapeHtml(t("prefs.title", s.name))}</h3></div>`
    : `<h3 style="margin-top:0">${escapeHtml(t("prefs.title", s.name))}</h3>`;
  const closeAct = hasBack ? "returnFromSourcePrefs()" : "closeModal()";
  const closeLbl = hasBack ? t("common.cancel") : t("common.close");
  if (!d.configurable) {
    return `${head}<p class="cf-help">${escapeHtml(t("prefs.notConfigurable"))}</p><div class="pref-actions"><button class="btn-primary" onclick="${closeAct}">${escapeHtml(t("common.close"))}</button></div>`;
  }
  if (d.error) {
    return `${head}<p class="error">${escapeHtml(d.error)}</p><div class="pref-actions"><button class="btn-primary" onclick="${closeAct}">${escapeHtml(t("common.close"))}</button></div>`;
  }
  if (!d.prefs || !d.prefs.length) {
    return `${head}<p class="cf-help">${escapeHtml(t("prefs.none"))}</p><div class="pref-actions"><button class="btn-primary" onclick="${closeAct}">${escapeHtml(t("common.close"))}</button></div>`;
  }
  const rows = d.prefs.map((p) => {
    const key = escapeHtml(p.key || "");
    const title = escapeHtml(p.title || p.key || "");
    const summaryText = resolvePrefSummary(p);
    const summary = summaryText ? `<div class="pref-summary">${escapeHtml(summaryText)}</div>` : "";
    const lbl = `<div class="pref-lbl"><b>${title}</b>${summary}</div>`;
    switch (p.type) {
      case "switch":
        return `<label class="pref-row">${lbl}<input type="checkbox" data-key="${key}" ${p.value === "true" ? "checked" : ""}></label>`;
      case "text":
        return `<label class="pref-row">${lbl}<input type="text" data-key="${key}" value="${escapeHtml(p.value || "")}"></label>`;
      case "list": {
        const opts = (p.labels || []).map((l, i) =>
          `<option value="${escapeHtml((p.values || [])[i] ?? l)}" ${p.value === (p.values || [])[i] ? "selected" : ""}>${escapeHtml(l)}</option>`).join("");
        return `<label class="pref-row">${lbl}<select data-key="${key}">${opts}</select></label>`;
      }
      case "multi": {
        const sel = new Set((p.value || "").split(","));
        const opts = (p.values || []).map((v, i) =>
          `<label class="pref-check"><input type="checkbox" data-key="${key}" data-multi value="${escapeHtml(v)}" ${sel.has(v) ? "checked" : ""}>${escapeHtml((p.labels || [])[i] || v)}</label>`).join("");
        return `<div class="pref-row pref-multi">${lbl}<div>${opts}</div></div>`;
      }
      default: return "";
    }
  }).join("");
  return `${head}
    <div class="prefs">${rows}</div>
    <div class="pref-actions">
      <button class="btn-primary" onclick="saveSourcePrefs()">${escapeHtml(t("common.save"))}</button>
      <button onclick="${closeAct}">${escapeHtml(closeLbl)}</button>
    </div>`;
}

async function saveSourcePrefs() {
  const s = state.editingPrefSource || state.activeSource;
  if (!s) return;
  const body = {};
  document.querySelectorAll("#modalBox [data-key]").forEach((el) => {
    const key = el.dataset.key;
    if (el.dataset.multi !== undefined) {
      if (!body[key]) body[key] = [];
      if (el.checked) body[key].push(el.value);
    } else if (el.type === "checkbox") {
      body[key] = el.checked;
    } else {
      body[key] = el.value;
    }
  });
  for (const k of Object.keys(body)) if (Array.isArray(body[k])) body[k] = body[k].join(",");
  try {
    const res = await fetch(`${api}/sources/${s.id}/prefs`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    const data = await res.json().catch(() => ({}));
    if (data.ok) {
      returnFromSourcePrefs();
    } else {
      alert(t("prefs.saveError", data.error || t("common.unknown")));
    }
  } catch (e) {
    alert("Error: " + e.message);
  }
}

/* ---------------- Extensions (dedicated view + repos stored in the DB) ---------------- */

let REPOS = [];
let activeRepo = 0;
let extTab = "installed";
let installedExts = [];

function formatLangName(code) {
  if (!code) return t("common.unknown");
  if (code === "all" || code === "multi") return t("nav.all");
  try {
    if (typeof Intl !== "undefined" && Intl.DisplayNames) {
      const dn = new Intl.DisplayNames([currentLang() || "en"], { type: "language" });
      return dn.of(code) || code.toUpperCase();
    }
  } catch (_) { }
  return code.toUpperCase();
}

function extMonogram(name) {
  const clean = (name || "?").trim();
  return clean.slice(0, 2).toUpperCase();
}

function extIconHtml(name, iconUrl) {
  const mono = escapeHtml(extMonogram(name));
  if (!iconUrl) return `<div class="ext-icon">${mono}</div>`;
  return `<div class="ext-icon has-img"><img src="${escapeHtml(iconUrl)}" alt="" loading="lazy" data-mono="${mono}" onerror="this.parentElement.classList.remove('has-img');this.parentElement.textContent=this.dataset.mono"></div>`;
}

// Repository URLs are persisted server-side (SQLite) so the user doesn't have
// to re-enter them, and no repository is loaded by default.
async function loadRepos() {
  REPOS = [];
  try {
    const d = await getJSON(`${api}/extensions/repos`);
    REPOS = Array.isArray(d.repos) ? d.repos.filter(Boolean) : [];
  } catch (e) { REPOS = []; }
  if (activeRepo >= REPOS.length) activeRepo = 0;
}
async function saveRepos() {
  try {
    await fetch(`${api}/extensions/repos`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ repos: REPOS }),
    });
  } catch (e) { }
}
function shortRepo(url) {
  try { return new URL(url).hostname.replace(/^www\./, ""); } catch (e) { return url; }
}

async function openExtensions(tab) {
  if (typeof tab === "string") extTab = tab;
  const box = $("#modalBox");
  if (!box) return;
  box.innerHTML = `
    <h3>${escapeHtml(t("ext.title"))}</h3>
    <div class="ext-subtabs">
      <button class="ext-subtab ${extTab === "installed" ? "active" : ""}" onclick="openExtensions('installed')">${escapeHtml(t("ext.tabInstalled"))}</button>
      <button class="ext-subtab ${extTab === "repos" ? "active" : ""}" onclick="openExtensions('repos')">${escapeHtml(t("ext.tabRepos"))}</button>
    </div>
    <div id="extBody"><div class="loading">${escapeHtml(t("ext.loading"))}</div></div>
    <div class="pref-actions">
      <button class="btn-primary" onclick="closeModal()">${escapeHtml(t("common.close"))}</button>
    </div>`;
  openModal();
  if (extTab === "installed") await renderInstalledTab();
  else await renderReposTab();
}

async function renderInstalledTab() {
  const body = $("#extBody");
  if (!body) return;
  try {
    const data = await getJSON(`${api}/extensions/installed`);
    installedExts = data.extensions || [];
    body.innerHTML = `
      <div class="repo-filters">
        <input id="instSearch" type="text" placeholder="${escapeHtml(t("ext.searchInstalledPh"))}" oninput="filterInstalled()" class="repo-search">
      </div>
      <div id="instList" class="ext-modal-list" style="margin-top:12px"></div>`;
    filterInstalled();
  } catch (e) {
    body.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

const TRASH_SVG = `<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="3 6 5 6 21 6"/><path d="M19 6l-1 14H6L5 6"/><path d="M10 11v6"/><path d="M14 11v6"/><path d="M9 6V4h6v2"/></svg>`;

function filterInstalled() {
  const list = $("#instList");
  if (!list) return;
  const q = ($("#instSearch")?.value || "").trim().toLowerCase();
  const rows = installedExts
    .map((e, idx) => ({ e, idx }))
    .filter(({ e }) => !q || (e.name + " " + e.pkg + " " + e.lang).toLowerCase().includes(q));
  if (!rows.length) {
    list.innerHTML = `<div class="empty">${escapeHtml(installedExts.length ? t("common.noResults") : t("ext.noneInstalled"))}</div>`;
    return;
  }
  list.innerHTML = rows.map(({ e, idx }) => {
    const cfg = (e.sources || []).filter((s) => s.configurable && s.id);
    const gearBtn = cfg.length === 1
      ? `<button class="ext-gear" title="${escapeHtml(t("ext.sourceSettings"))}" onclick="event.stopPropagation();openExtSourcePref(${idx}, '${escapeHtml(cfg[0].id)}', false)">⚙</button>`
      : (cfg.length > 1
        ? `<button class="ext-gear" title="${escapeHtml(t("ext.sourceSettings"))}" onclick="event.stopPropagation();openExtensionInfo(${idx})">⚙</button>`
        : "");
    const delBtn = `<button class="ext-gear ext-del" title="${escapeHtml(t("ext.uninstall"))}" onclick="event.stopPropagation();uninstallExt('${escapeHtml(e.pkg).replace(/'/g, "\\'")}', this)">${TRASH_SVG}</button>`;
    const metaParts = [formatLangName(e.lang), e.version || ""].filter(Boolean);
    return `
      <div class="ext-row" onclick="openExtensionInfo(${idx})">
        <div class="ext-row-left">
          ${extIconHtml(e.name, e.icon)}
          <div class="repo-info">
            <strong>${escapeHtml(e.name)}</strong>
            <div class="ext-row-meta">
              <span>${escapeHtml(metaParts.join(" · "))}</span>
              ${e.nsfw ? `<span class="ext-nsfw">${escapeHtml(t("ext.age18"))}</span>` : ""}
            </div>
          </div>
        </div>
        <div class="ext-actions">${gearBtn}${delBtn}</div>
      </div>`;
  }).join("");
}

function openExtSourcePref(extIdx, sourceId, fromInfo) {
  const ext = installedExts[extIdx];
  const src = ext && (ext.sources || []).find((s) => String(s.id) === String(sourceId));
  const label = src
    ? `${src.name}${src.lang ? ` (${src.lang.toUpperCase()})` : ""}`
    : (ext ? ext.name : String(sourceId));
  openSourcePrefsFor({ id: sourceId, name: label }, () => {
    if (fromInfo) openExtensionInfo(extIdx);
    else openExtensions("installed");
  });
}

async function toggleExtSource(extIdx, sourceId, enabled) {
  const ext = installedExts[extIdx];
  const src = ext && (ext.sources || []).find((s) => String(s.id) === String(sourceId));
  if (src) src.enabled = enabled;
  try {
    const res = await fetch(`${api}/extensions/sources/toggle`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ sourceId: String(sourceId), enabled: Boolean(enabled) }),
    });
    const d = await res.json().catch(() => ({}));
    if (d.ok) {
      await loadSources();
      if (state.currentView === "browse") renderBrowseList();
    }
  } catch (e) {
    alert(t("common.error", e.message));
  }
}

async function batchToggleExtSources(extIdx, enabled) {
  const ext = installedExts[extIdx];
  if (!ext || !ext.sources || !ext.sources.length) return;
  const ids = ext.sources.map((s) => String(s.id || "")).filter(Boolean);
  if (!ids.length) return;
  ext.sources.forEach((s) => { if (s.id) s.enabled = enabled; });
  document.querySelectorAll("#extSrcList .ext-check input").forEach((cb) => { cb.checked = enabled; });
  try {
    const res = await fetch(`${api}/extensions/sources/toggle`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ sourceIds: ids, enabled: Boolean(enabled) }),
    });
    const d = await res.json().catch(() => ({}));
    if (d.ok) {
      await loadSources();
      if (state.currentView === "browse") renderBrowseList();
    }
  } catch (e) {
    alert(t("common.error", e.message));
  }
}

async function openExtensionInfo(idxOrPkg) {
  if (!installedExts.length) {
    try {
      const data = await getJSON(`${api}/extensions/installed`);
      installedExts = data.extensions || [];
    } catch (_) { }
  }
  const idx = typeof idxOrPkg === "number"
    ? idxOrPkg
    : installedExts.findIndex((x) => x.pkg === idxOrPkg);
  const e = installedExts[idx];
  if (!e) { openExtensions("installed"); return; }

  const box = $("#modalBox");
  if (!box) return;

  const srcArr = e.sources || [];
  const batchBtns = srcArr.length > 1
    ? `<div class="ext-actions">
        <button onclick="batchToggleExtSources(${idx}, true)">${escapeHtml(t("ext.selectAll"))}</button>
        <button onclick="batchToggleExtSources(${idx}, false)">${escapeHtml(t("ext.deselectAll"))}</button>
      </div>`
    : "";
  const sourcesHtml = srcArr.length
    ? `<div class="ext-src-head">
        <div class="list-title">${escapeHtml(t("ext.sourcesTitle"))}</div>
        ${batchBtns}
      </div>
      <div id="extSrcList" class="ext-modal-list">` +
      srcArr.map((s) => {
        const langLabel = s.lang ? formatLangName(s.lang) : "";
        const gear = s.configurable && s.id
          ? `<button class="ext-gear" title="${escapeHtml(t("ext.sourceSettings"))}" onclick="openExtSourcePref(${idx}, '${escapeHtml(s.id)}', true)">⚙</button>`
          : "";
        const toggle = s.id
          ? `<label class="ext-check" title="${escapeHtml(t("ext.sourceToggle"))}"><input type="checkbox" ${s.enabled !== false ? "checked" : ""} onchange="toggleExtSource(${idx}, '${escapeHtml(s.id)}', this.checked)"></label>`
          : "";
        return `
          <div class="ext-src-row">
            <div>
              <strong>${escapeHtml(s.name)}</strong>
              ${langLabel ? `<span style="color:var(--muted);font-size:12.5px;margin-left:8px">${escapeHtml(langLabel)}</span>` : ""}
              ${s.type ? `<span class="badge ${escapeHtml(s.type)}" style="margin-left:8px">${escapeHtml(s.type)}</span>` : ""}
            </div>
            <div class="ext-actions">${gear}${toggle}</div>
          </div>`;
      }).join("") + `</div>`
    : "";

  box.innerHTML = `
    <div class="modal-subhead">
      <button onclick="openExtensions('installed')">${escapeHtml(t("reader.back"))}</button>
      <h3>${escapeHtml(t("ext.infoTitle"))}</h3>
    </div>
    <div class="ext-info-card">
      <div class="ext-info-top">
        ${extIconHtml(e.name, e.icon)}
        <div>
          <div class="ext-info-title">${escapeHtml(e.name)}</div>
          <div class="ext-info-pkg">${escapeHtml(e.pkg)}</div>
        </div>
      </div>
      <div class="ext-stats">
        <div>
          <div class="ext-stat-val">${escapeHtml(e.version || "—")}</div>
          <div class="ext-stat-lbl">${escapeHtml(t("ext.version"))}</div>
        </div>
        <div>
          <div class="ext-stat-val">${escapeHtml(formatLangName(e.lang))}</div>
          <div class="ext-stat-lbl">${escapeHtml(t("ext.language"))}</div>
        </div>
        <div>
          <div class="ext-stat-val ${e.nsfw ? "ext-nsfw" : ""}">${escapeHtml(e.nsfw ? t("ext.age18") : t("ext.ageAll"))}</div>
          <div class="ext-stat-lbl">${escapeHtml(t("ext.ageRating"))}</div>
        </div>
      </div>
      <button class="btn-danger" style="width:100%" onclick="uninstallExt('${escapeHtml(e.pkg).replace(/'/g, "\\'")}', this, true)">${escapeHtml(t("ext.uninstall"))}</button>
    </div>
    ${sourcesHtml}
    <div class="pref-actions">
      <button class="btn-primary" onclick="closeModal()">${escapeHtml(t("common.close"))}</button>
    </div>`;
  openModal();
}

async function renderReposTab() {
  activeRepo = 0;
  await loadRepos();
  drawReposView();
  loadRepo();
}

function drawReposView() {
  const body = $("#extBody");
  if (!body) return;
  body.innerHTML = `
    <p class="cf-help">${t("ext.help")}</p>
    <div class="repo-tabs">
      ${REPOS.map((r, i) => `<span class="repo-tab ${i === activeRepo ? "active" : ""}" onclick="switchRepo(${i})">${escapeHtml(shortRepo(r))} <span onclick="event.stopPropagation();removeRepo(${i})" style="cursor:pointer;opacity:.7">✕</span></span>`).join("")}
      <span class="repo-tab" onclick="showAddRepo()">＋ ${escapeHtml(t("ext.addRepo"))}</span>
    </div>
    <div id="repoAdd" style="display:none" class="repo-add">
      <input id="repoUrl" type="text" placeholder="${escapeHtml(t("ext.repoPh"))}">
      <button class="btn-primary" onclick="confirmAddRepo()">${escapeHtml(t("ext.add"))}</button>
      <button onclick="hideAddRepo()">${escapeHtml(t("common.cancel"))}</button>
    </div>
    <div class="repo-filters">
      <input id="repoSearch" type="text" placeholder="${escapeHtml(t("ext.searchPh"))}" oninput="filterRepo()" class="repo-search">
      <select id="repoLang" onchange="filterRepo()" class="repo-lang" title="${escapeHtml(t("ext.filterLang"))}"></select>
    </div>
    <div id="repoList" class="repo-list"><div class="loading">${escapeHtml(t("ext.loading"))}</div></div>`;
}

function switchRepo(i) { activeRepo = i; drawReposView(); loadRepo(); }
function showAddRepo() { const el = $("#repoAdd"); if (el) el.style.display = "flex"; }
function hideAddRepo() { const el = $("#repoAdd"); if (el) el.style.display = "none"; }
async function confirmAddRepo() {
  const input = $("#repoUrl");
  const url = (input && input.value.trim()) || "";
  if (!url) return;
  REPOS.push(url);
  await saveRepos();
  activeRepo = REPOS.length - 1;
  drawReposView();
  loadRepo();
}
async function removeRepo(i) {
  REPOS.splice(i, 1);
  await saveRepos();
  if (activeRepo >= REPOS.length) activeRepo = Math.max(0, REPOS.length - 1);
  drawReposView();
  loadRepo();
}

async function loadRepo() {
  const list = $("#repoList");
  const prevScroll = list ? list.scrollTop : 0;
  const url = REPOS[activeRepo];
  if (!url) {
    window.__repo = [];
    populateLangFilter();
    if (list) list.innerHTML = `<div class="empty">${escapeHtml(t("ext.noRepos"))}</div>`;
    return;
  }
  if (list) list.innerHTML = `<div class="loading">${escapeHtml(t("ext.consulting"))}</div>`;
  try {
    const data = await getJSON(`${api}/extensions/repo?url=${encodeURIComponent(url)}`);
    window.__repo = data.extensions || [];
    populateLangFilter();
    renderRepo(window.__repo, $("#repoSearch")?.value || "", $("#repoLang")?.value || "");
    if (list) list.scrollTop = prevScroll;
  } catch (e) {
    if (list) list.innerHTML = `<div class="error">${escapeHtml(t("common.error", e.message))}</div>`;
  }
}

const SOURCES_MAX_SHOWN = 3;
function summarizeSources(sources) {
  if (!sources || !sources.length) return "";
  const unique = [];
  const seen = {};
  for (const s of sources) {
    const n = s.name || "";
    if (!seen[n]) { seen[n] = true; unique.push(n); }
  }
  let str;
  if (unique.length <= SOURCES_MAX_SHOWN) {
    str = unique.join(", ");
  } else {
    const extra = unique.length - SOURCES_MAX_SHOWN;
    str = unique.slice(0, SOURCES_MAX_SHOWN).join(", ") + " " + t("ext.more", extra);
  }
  return " · " + str;
}

function populateLangFilter() {
  const sel = $("#repoLang");
  if (!sel) return;
  const entries = window.__repo || [];
  const langs = [...new Set(entries.map((e) => e.lang).filter(Boolean))].sort();
  const current = sel.value;
  sel.innerHTML = `<option value="">${escapeHtml(t("ext.allLangs"))}</option>` +
    langs.map((l) => `<option value="${escapeHtml(l)}">${escapeHtml(l)}</option>`).join("");
  if (current && langs.includes(current)) sel.value = current;
}

function renderRepo(entries, q, lang) {
  const list = $("#repoList");
  if (!list) return;
  const filt = q.trim().toLowerCase();
  const langF = (lang || "").trim();
  const filtered = entries.filter((e) =>
    (!filt || (e.name + " " + e.pkg + " " + e.lang).toLowerCase().includes(filt)) &&
    (!langF || (e.lang || "") === langF));
  const byLang = {};
  for (const e of filtered) (byLang[e.lang] = byLang[e.lang] || []).push(e);
  const langOrder = Object.keys(byLang).sort();
  if (langOrder.length === 0) { list.innerHTML = `<div class="empty">${escapeHtml(t("common.noResults"))}</div>`; return; }
  list.innerHTML = langOrder.map((lang) => `
    <div class="group-title">${escapeHtml(lang)} (${byLang[lang].length})</div>
    ${byLang[lang].map((e) => {
      const ver = e.hasUpdate && e.installedVersion
        ? `${e.installedVersion} → ${e.version || ""}`
        : (e.version || "");
      const safeApk = escapeHtml(e.apk).replace(/'/g, "\\'");
      const safeJar = escapeHtml(e.jar || "").replace(/'/g, "\\'");
      const safePkg = escapeHtml(e.pkg).replace(/'/g, "\\'");
      return `
      <div class="repo-item">
        <div class="ext-row-left">
          ${extIconHtml(e.name, e.icon)}
          <div class="repo-info">
            <strong>${escapeHtml(e.name)}</strong> ${e.nsfw ? '<span class="badge nsfw">NSFW</span>' : ""}
            <div class="repo-meta">${escapeHtml(ver)}${summarizeSources(e.sources)}<br>${escapeHtml(e.pkg)}</div>
          </div>
        </div>
        ${e.installed
          ? `<span class="repo-actions">${e.hasUpdate
              ? `<button class="btn-primary" onclick="installExt('${safeApk}', this, '${safeJar}')">${escapeHtml(t("ext.update"))}</button>`
              : `<button class="btn-primary" disabled>${escapeHtml(t("ext.installed"))}</button>`
            }<button class="btn-danger" onclick="uninstallExt('${safePkg}', this)">${escapeHtml(t("ext.uninstall"))}</button></span>`
          : `<button class="btn-primary" onclick="installExt('${safeApk}', this, '${safeJar}')">${escapeHtml(t("ext.install"))}</button>`}
      </div>`;
    }).join("")}
  `).join("");
}

function filterRepo() {
  renderRepo(window.__repo || [], $("#repoSearch")?.value || "", $("#repoLang")?.value || "");
}

async function installExt(apk, btn, jar) {
  btn.disabled = true;
  btn.textContent = t("ext.installing");
  try {
    const res = await fetch(`${api}/extensions/install`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ repoUrl: REPOS[activeRepo] || "", apk, jar: jar || "" }),
    });
    const data = await res.json().catch(() => ({}));
    if (data.ok) {
      btn.textContent = t("ext.installed");
      loadSources();
      if (extTab === "repos" && $("#modalBox #repoList")) loadRepo();
      if (state.currentView === "home") renderHome();
      else if (state.currentView === "browse") renderBrowseList();
    } else {
      btn.textContent = "Error";
      btn.disabled = false;
      alert(t("ext.installError", data.error || t("common.unknown")));
    }
  } catch (e) {
    btn.textContent = "Error";
    btn.disabled = false;
    alert(t("common.error", e.message));
  }
}

async function uninstallExt(pkg, btn, fromInfo) {
  if (!confirm(t("ext.confirmUninstall", pkg))) return;
  btn.disabled = true;
  btn.textContent = t("ext.uninstalling");
  try {
    const res = await fetch(`${api}/extensions/uninstall`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ pkg }),
    });
    const data = await res.json().catch(() => ({}));
    if (data.ok) {
      loadSources();
      if (fromInfo) {
        openExtensions("installed");
      } else if ($("#modalBox #extBody")) {
        if (extTab === "installed") renderInstalledTab();
        else loadRepo();
      }
      if (state.currentView === "home") renderHome();
      else if (state.currentView === "browse") renderBrowseList();
    } else {
      btn.textContent = t("ext.uninstall");
      btn.disabled = false;
      alert(t("ext.uninstallError", data.error || t("common.unknown")));
    }
  } catch (e) {
    btn.textContent = t("ext.uninstall");
    btn.disabled = false;
    alert(t("common.error", e.message));
  }
}

/* ---------------- Global search ---------------- */

function globalSearchGo() {
  const q = $("#globalSearch")?.value.trim();
  if (!q) { goHome(); return; }
  if (state.activeSource) {
    const input = $("#searchInput");
    if (input) input.value = q;
    doSearch();
  } else {
    const first = enabledSources("manga")[0] || enabledSources("anime")[0];
    if (first) {
      openSource(first);
      const input = $("#searchInput");
      if (input) input.value = q;
      doSearch();
    }
  }
}

/* ---------------- Modal helpers ---------------- */

function openModal() { $("#modal").classList.remove("hidden"); }
function closeModal() {
  state.prefReturnFn = null;
  state.editingPrefSource = null;
  $("#modal").classList.add("hidden");
}

/* ---------------- Update banner ---------------- */

async function checkUpdate() {
  try {
    const d = await getJSON(`${api}/update`);
    if (!d || !d.available) return;
    let banner = document.getElementById("updateBanner");
    if (!banner) {
      banner = document.createElement("div");
      banner.id = "updateBanner";
      banner.className = "update-banner";
      document.body.appendChild(banner);
    }
    const ver = d.latestVersion || "";
    const hint = d.downloaded
      ? `<span class="ub-hint">${escapeHtml(t("update.restart"))}</span>`
      : (d.url ? `<a class="ub-hint" href="${escapeHtml(d.url)}" target="_blank">${escapeHtml(t("update.openUrl"))}</a>` : "");
    banner.innerHTML =
      `<span class="ub-icon">⬆</span>` +
      `<span class="ub-text"><b>${escapeHtml(t("update.title"))}</b> ${escapeHtml(t("update.msg", ver))} ${hint}</span>` +
      `<button class="ub-close" onclick="dismissUpdate()">${escapeHtml(t("update.dismiss"))}</button>`;
  } catch (e) { }
}

function dismissUpdate() {
  const b = document.getElementById("updateBanner");
  if (b) b.remove();
}

/* ---------------- Boot ---------------- */

async function logout() {
  try { await fetch(`${api}/auth/logout`, { method: "POST" }); } catch (e) { }
  location.replace("/login.html");
}

async function changePassword() {
  const cur = $("#curPassInput")?.value || "";
  const nw = $("#newPassInput")?.value || "";
  const msg = $("#authPassMsg");
  if (!cur || !nw) { if (msg) msg.textContent = t("auth.fillBoth"); return; }
  try {
    const res = await fetch(`${api}/auth/password`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ currentPassword: cur, newPassword: nw }),
    });
    const d = await res.json().catch(() => ({}));
    if (res.ok && d.ok) {
      if ($("#curPassInput")) $("#curPassInput").value = "";
      if ($("#newPassInput")) $("#newPassInput").value = "";
      if (msg) msg.textContent = t("auth.passUpdated");
    } else {
      if (msg) msg.textContent = d.error || t("common.unknown");
    }
  } catch (e) {
    if (msg) msg.textContent = e.message;
  }
}

async function loadAdminUsers() {
  const wrap = $("#usersList");
  if (!wrap) return;
  try {
    const d = await getJSON(`${api}/users`);
    const cb = $("#allowSignupCb");
    if (cb) cb.checked = !!d.allowSignup;
    if (state.auth) state.auth.allowSignup = !!d.allowSignup;
    wrap.innerHTML = (d.users || []).map((u) => {
      const nextRole = u.role === "admin" ? "user" : "admin";
      const roleLbl = u.role === "admin" ? t("auth.roleAdmin") : t("auth.roleUser");
      return `
        <div class="user-row">
          <div class="user-row-info">
            <b>${escapeHtml(u.username)}</b>
            <span class="role-badge ${u.role === "admin" ? "" : "user"}">${escapeHtml(roleLbl)}</span>
            ${u.isSelf ? `<span style="color:var(--muted);font-size:12px">(${escapeHtml(t("auth.you"))})</span>` : ""}
          </div>
          <div class="user-row-actions">
            ${!u.isSelf ? `<button onclick="toggleUserRoleAdmin(${u.id}, '${nextRole}')">${escapeHtml(nextRole === "admin" ? t("auth.makeAdmin") : t("auth.makeUser"))}</button>` : ""}
            <button onclick="resetUserPasswordAdmin(${u.id}, decodeURIComponent('${encodeURIComponent(u.username)}'))">${escapeHtml(t("auth.resetPass"))}</button>
            ${!u.isSelf ? `<button class="btn-danger" onclick="deleteUserAdmin(${u.id}, decodeURIComponent('${encodeURIComponent(u.username)}'))">${escapeHtml(t("cat.delete"))}</button>` : ""}
          </div>
        </div>`;
    }).join("");
  } catch (e) {
    wrap.innerHTML = `<div class="error">${escapeHtml(e.message)}</div>`;
  }
}

async function toggleAllowSignup(allow) {
  const msg = $("#adminUserMsg");
  try {
    const res = await fetch(`${api}/auth/settings`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ allowSignup: !!allow }),
    });
    const d = await res.json().catch(() => ({}));
    if (res.ok && d.ok) {
      if (state.auth) state.auth.allowSignup = !!allow;
    } else if (msg) {
      msg.textContent = d.error || t("common.unknown");
    }
  } catch (e) {
    if (msg) msg.textContent = e.message;
  }
}

async function createUserAdmin() {
  const uEl = $("#newUsernameInput");
  const pEl = $("#newUserPassInput");
  const rEl = $("#newUserRoleSelect");
  const msg = $("#adminUserMsg");
  const username = (uEl?.value || "").trim();
  const password = pEl?.value || "";
  const role = rEl?.value || "user";
  if (!username || !password) { if (msg) msg.textContent = t("auth.fillBoth"); return; }
  if (msg) msg.textContent = "";
  try {
    const res = await fetch(`${api}/users`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username, password, role }),
    });
    const d = await res.json().catch(() => ({}));
    if (res.ok && d.ok) {
      if (uEl) uEl.value = "";
      if (pEl) pEl.value = "";
      loadAdminUsers();
    } else if (msg) {
      msg.textContent = d.error || t("common.unknown");
    }
  } catch (e) {
    if (msg) msg.textContent = e.message;
  }
}

async function resetUserPasswordAdmin(id, username) {
  const nw = prompt(t("auth.resetPassPrompt", username));
  if (nw === null) return;
  const msg = $("#adminUserMsg");
  try {
    const res = await fetch(`${api}/users/${id}/password`, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ newPassword: nw }),
    });
    const d = await res.json().catch(() => ({}));
    if (res.ok && d.ok) {
      if (msg) msg.textContent = t("auth.passUpdated");
    } else if (msg) {
      msg.textContent = d.error || t("common.unknown");
    }
  } catch (e) {
    if (msg) msg.textContent = e.message;
  }
}

async function toggleUserRoleAdmin(id, role) {
  const msg = $("#adminUserMsg");
  try {
    const res = await fetch(`${api}/users/${id}/role`, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ role }),
    });
    const d = await res.json().catch(() => ({}));
    if (res.ok && d.ok) loadAdminUsers();
    else if (msg) msg.textContent = d.error || t("common.unknown");
  } catch (e) {
    if (msg) msg.textContent = e.message;
  }
}

async function deleteUserAdmin(id, username) {
  if (!confirm(t("auth.confirmDeleteUser", username))) return;
  const msg = $("#adminUserMsg");
  try {
    const res = await fetch(`${api}/users/${id}`, { method: "DELETE" });
    const d = await res.json().catch(() => ({}));
    if (res.ok && d.ok) loadAdminUsers();
    else if (msg) msg.textContent = d.error || t("common.unknown");
  } catch (e) {
    if (msg) msg.textContent = e.message;
  }
}

(async function boot() {
  try {
    const a = await fetch(`${api}/auth/status`).then((r) => r.json());
    state.auth = a;
    if (a && a.enabled && !a.authenticated) {
      location.replace("/login.html");
      return;
    }
    const ub = $("#userBadge");
    if (ub && a && a.enabled && a.username) {
      ub.textContent = a.username;
      ub.style.display = "inline-block";
    }
    const lb = $("#logoutBtn");
    if (lb && a && a.enabled) lb.style.display = "flex";
  } catch (e) { }
  handleAniListHash();
  await loadI18n(currentLang());
  const sel = $("#langSelect");
  if (sel) sel.value = currentLang();
  const contentEl = $("#content");
  if (contentEl) contentEl.addEventListener("scroll", onContentScroll);
  checkUpdate();
  try {
    await Promise.all([loadSources(), loadCategories()]);
    setTypeFilter("all");
    renderHome();
  } catch (e) {
    $("#srcList").innerHTML = `<div class="error">${escapeHtml(t("api.error", e.message))}</div>`;
  }
})();
