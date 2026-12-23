// Koreplay Official Website — Minimal, High-Craft Runtime
// Android open-source repo: ingriddaleusag-dotcom/Koreplay (888 Stars unlocks PC source)
// Public site & desktop releases repo: ingriddaleusag-dotcom/Koreplay-site

const ANDROID_REPO = "ingriddaleusag-dotcom/Koreplay";
const SITE_REPO = "ingriddaleusag-dotcom/Koreplay-site";
const PC_UNLOCK_GOAL = 888;

const LINKS = {
  pcReleases: `https://github.com/${SITE_REPO}/releases`,
  apiSiteReleases: `https://api.github.com/repos/${SITE_REPO}/releases?per_page=10`,
  androidRepo: `https://github.com/${ANDROID_REPO}`,
  androidReleases: `https://github.com/${ANDROID_REPO}/releases`,
  androidLatestRelease: `https://github.com/${ANDROID_REPO}/releases/latest`,
  androidIssues: `https://github.com/${ANDROID_REPO}/issues`,
};

const PLUGINS_META = {
  ui: { name: "界面插件", kind: "ui", desc: "主界面模块；仅本体时以文件管理模式启动" },
  media3: { name: "Media3 播放器", kind: "player", desc: "基于 ExoPlayer 与杜比视界组件，首选内核" },
  ijk: { name: "IJK 播放器", kind: "player", desc: "基于 IjkPlayer，适合补充特殊格式兼容" },
  java: { name: "Java 运行时", kind: "runtime", desc: "运行 JAR 爬虫等 Java 接口扩展" },
  quickjs: { name: "QuickJS 运行时", kind: "runtime", desc: "轻量级 JavaScript 脚本接口运行环境" },
  python: { name: "Python 运行时", kind: "runtime", desc: "运行 Python 编写的自定义站源" },
  node: { name: "Node.js 运行时", kind: "runtime", desc: "支持 index.js.md5 接口与本地 Node 项目" },
  zhuiju: { name: "追剧扩展", kind: "extension", desc: "推荐、追更周历、剧评与 Trakt 双向同步" },
};

const GROUPS = [
  { kind: "ui", title: "界面", note: "必需" },
  { kind: "player", title: "播放内核", note: "至少安装一个" },
  { kind: "runtime", title: "脚本运行时", note: "按所用接口选择" },
  { kind: "extension", title: "扩展插件", note: "按需安装" },
];

const EXP_GROUPS = {
  appearance: [
    { label: "主题与外观", src: "./assets/screens/appearance.webp", alt: "Koreplay 主题与外观设置截图" },
    { label: "底部导航栏", src: "./assets/screens/navigation.webp", alt: "Koreplay 底部导航栏设置截图" },
  ],
  playback: [
    { label: "播放设置", src: "./assets/screens/player-settings.webp", alt: "Koreplay 播放与解码设置截图" },
    { label: "弹幕外观", src: "./assets/screens/danmaku.webp", alt: "Koreplay 弹幕外观定制截图" },
  ],
  storage: [
    { label: "存储与缓存", src: "./assets/screens/storage.webp", alt: "Koreplay 存储与缓存统计截图" },
    { label: "设置中心", src: "./assets/screens/settings.webp", alt: "Koreplay 设置中心截图" },
  ],
};

const ABI_KEY = "koreplay.abi";
const STAR_CACHE_PREFIX = "koreplay.star.";
const PC_CACHE_KEY = "koreplay.pub.pc.v1";

const reducedMotion = () => matchMedia("(prefers-reduced-motion: reduce)").matches;

const store = {
  get(key) {
    try { return localStorage.getItem(key); } catch (_) { return null; }
  },
  set(key, val) {
    try { localStorage.setItem(key, val); } catch (_) { /* ignore */ }
  },
  getJson(key, maxAge) {
    try {
      const raw = localStorage.getItem(key);
      if (!raw) return null;
      const obj = JSON.parse(raw);
      if (!obj || Date.now() - obj.ts > maxAge) return null;
      return obj.data;
    } catch (_) {
      return null;
    }
  },
  setJson(key, data) {
    try { localStorage.setItem(key, JSON.stringify({ ts: Date.now(), data })); } catch (_) { /* ignore */ }
  },
};

const state = {
  os: detectOS(),
  abi: store.get(ABI_KEY) === "armeabi-v7a" ? "armeabi-v7a" : "arm64-v8a",
  manifest: null,
  manifestError: "",
};

/* ==========================================================================
   Utilities
   ========================================================================== */

function detectOS() {
  const ua = navigator.userAgent || "";
  const plat = navigator.userAgentData?.platform || navigator.platform || "";
  if (/Android/i.test(ua)) return "android";
  if (/Win/i.test(plat) || /Windows/i.test(ua)) return "windows";
  if (/Mac|iPhone|iPad/i.test(plat) || /Mac OS X/i.test(ua)) return "macos";
  if (/Linux/i.test(plat) || /Linux/i.test(ua)) return "linux";
  return "windows";
}

function formatSize(bytes) {
  if (!Number.isFinite(bytes) || bytes <= 0) return "";
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function formatDate(iso) {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "";
  return `${d.getFullYear()} 年 ${d.getMonth() + 1} 月 ${d.getDate()} 日`;
}

let toastTimer = 0;
function toast(msg) {
  const node = document.getElementById("toast");
  if (!node) return;
  node.textContent = msg;
  node.classList.add("is-visible");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => node.classList.remove("is-visible"), 1900);
}

async function copyText(text, msg = "已复制") {
  try {
    await navigator.clipboard.writeText(text);
    toast(msg);
  } catch (_) {
    toast("无法访问剪贴板，请手动复制");
  }
}

function el(tag, attrs, ...children) {
  const node = document.createElement(tag);
  if (attrs) {
    for (const [k, v] of Object.entries(attrs)) {
      if (v == null || v === false) continue;
      if (k === "class") node.className = v;
      else if (k.startsWith("on") && typeof v === "function") node.addEventListener(k.slice(2).toLowerCase(), v);
      else if (v === true) node.setAttribute(k, "");
      else node.setAttribute(k, String(v));
    }
  }
  for (const child of children.flat(Infinity)) {
    if (child == null || child === false) continue;
    node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return node;
}

/* ==========================================================================
   Navigation & Scroll Reveal
   ========================================================================== */

function initNav() {
  const nav = document.getElementById("site-nav");
  const btn = document.getElementById("menu-btn");
  const menu = document.getElementById("mobile-menu");

  const onScroll = () => nav?.classList.toggle("is-scrolled", window.scrollY > 12);
  onScroll();
  window.addEventListener("scroll", onScroll, { passive: true });

  if (btn && menu) {
    const toggle = (open) => {
      menu.hidden = !open;
      btn.setAttribute("aria-expanded", String(open));
    };
    btn.addEventListener("click", () => toggle(menu.hidden));
    menu.querySelectorAll("a").forEach((a) => a.addEventListener("click", () => toggle(false)));
    document.addEventListener("keydown", (e) => {
      if (e.key === "Escape" && !menu.hidden) toggle(false);
    });
  }

  const links = [...document.querySelectorAll(".nav-links a[href^='#']")];
  const pairs = links.map((a) => ({ a, sec: document.querySelector(a.getAttribute("href")) })).filter((x) => x.sec);
  if ("IntersectionObserver" in window && pairs.length) {
    const spy = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (!entry.isIntersecting) continue;
          pairs.forEach((p) => p.a.classList.toggle("is-active", p.sec === entry.target));
        }
      },
      { rootMargin: "-35% 0px -55% 0px" },
    );
    pairs.forEach((p) => spy.observe(p.sec));
  }
}

function revealIn(root) {
  if (!root) return;
  if (root.classList?.contains("reveal")) root.classList.add("is-visible");
  root.querySelectorAll?.(".reveal").forEach((n) => n.classList.add("is-visible"));
}

function initReveals() {
  const nodes = [...document.querySelectorAll(".reveal")];
  if (reducedMotion() || !("IntersectionObserver" in window)) {
    nodes.forEach((n) => n.classList.add("is-visible"));
    return;
  }
  const io = new IntersectionObserver(
    (entries) => {
      for (const entry of entries) {
        if (!entry.isIntersecting) continue;
        entry.target.classList.add("is-visible");
        io.unobserve(entry.target);
      }
    },
    { threshold: 0.01, rootMargin: "0px 0px 80px 0px" },
  );
  nodes.forEach((n) => io.observe(n));

  // Ensure anchor jumps reveal target section immediately with no dim flash
  document.querySelectorAll('a[href^="#"]').forEach((a) => {
    a.addEventListener("click", () => {
      const id = a.getAttribute("href");
      if (id && id.length > 1) revealIn(document.querySelector(id));
    });
  });
}

/* ==========================================================================
   Optical Liquid Glass Cinema Canvas (Hero Centerpiece)
   Refracts Koreplay's authentic Cobalt / Vermilion / Amber light spectrum
   through an interactive floating optical glass capsule lens.
   ========================================================================== */

function initOpticsCanvas() {
  const frame = document.getElementById("cinema-frame");
  const canvas = document.getElementById("optics-canvas");
  if (!frame || !canvas) return;
  const ctx = canvas.getContext("2d");
  if (!ctx) return;

  let w = 0;
  let h = 0;
  let dpr = 1;
  let raf = 0;
  let visible = true;
  let hovering = false;

  const lens = { x: 0.5, y: 0.48, tx: 0.5, ty: 0.48 };

  function resize() {
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    dpr = Math.min(window.devicePixelRatio || 1, 2);
    w = rect.width;
    h = rect.height;
    canvas.width = Math.round(w * dpr);
    canvas.height = Math.round(h * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  function roundedRectPath(c, x, y, rw, rh, r) {
    const rad = Math.min(r, rw / 2, rh / 2);
    c.beginPath();
    c.moveTo(x + rad, y);
    c.arcTo(x + rw, y, x + rw, y + rh, rad);
    c.arcTo(x + rw, y + rh, x, y + rh, rad);
    c.arcTo(x, y + rh, x, y, rad);
    c.arcTo(x, y, x + rw, y, rad);
    c.closePath();
  }

  function drawScene(c, t, scale = 1, offsetX = 0, offsetY = 0) {
    c.save();
    c.translate(w / 2 + offsetX, h / 2 + offsetY);
    c.scale(scale, scale);
    c.translate(-w / 2, -h / 2);

    // Pure cinema black field
    c.fillStyle = "#000000";
    c.fillRect(-w * 0.25, -h * 0.25, w * 1.5, h * 1.5);

    // Subtle precision optical light bands inspired by Koreplay's 3-element mark
    const ribbons = [
      { cx: w * 0.36 + Math.sin(t * 0.7) * 55, cy: h * 0.44 + Math.cos(t * 0.5) * 28, rx: w * 0.36, color: "rgba(36, 71, 255, 0.78)" },
      { cx: w * 0.62 + Math.cos(t * 0.6) * 50, cy: h * 0.42 + Math.sin(t * 0.65) * 32, rx: w * 0.28, color: "rgba(243, 82, 50, 0.54)" },
      { cx: w * 0.52 + Math.sin(t * 0.45 + 1.6) * 65, cy: h * 0.56 + Math.cos(t * 0.55) * 22, rx: w * 0.26, color: "rgba(245, 183, 24, 0.42)" },
    ];

    c.globalCompositeOperation = "screen";
    for (const r of ribbons) {
      const grad = c.createRadialGradient(r.cx, r.cy, 0, r.cx, r.cy, r.rx);
      grad.addColorStop(0, r.color);
      grad.addColorStop(0.5, r.color.replace(/[\d.]+\)$/, "0.14)"));
      grad.addColorStop(1, "rgba(0, 0, 0, 0)");
      c.fillStyle = grad;
      c.fillRect(-w * 0.2, -h * 0.2, w * 1.4, h * 1.4);
    }

    // Razor-sharp optical calibration lines (dramatically distorted inside the glass lens)
    c.globalCompositeOperation = "source-over";
    c.strokeStyle = "rgba(255, 255, 255, 0.11)";
    c.lineWidth = 1;
    const count = 9;
    for (let i = 0; i < count; i++) {
      const y = h * (0.2 + (i / (count - 1)) * 0.58);
      c.beginPath();
      for (let x = 0; x <= w; x += 28) {
        const wave = Math.sin(x * 0.0055 + t * 0.9 + i * 0.45) * (10 + i * 1.4);
        if (x === 0) c.moveTo(x, y + wave);
        else c.lineTo(x, y + wave);
      }
      c.stroke();
    }

    // Crisp central geometric Koreplay-inspired light planes
    c.fillStyle = "rgba(255, 255, 255, 0.06)";
    roundedRectPath(c, w * 0.28, h * 0.28, w * 0.44, h * 0.42, 20);
    c.fill();
    c.strokeStyle = "rgba(255, 255, 255, 0.14)";
    c.stroke();

    c.restore();
  }

  function render(ms) {
    const t = ms * 0.00075;
    const isNarrow = w < 540;
    if (!hovering) {
      lens.tx = 0.5 + Math.sin(t * 0.72) * (isNarrow ? 0.08 : 0.17);
      lens.ty = (isNarrow ? 0.34 : 0.45) + Math.cos(t * 0.56) * (isNarrow ? 0.04 : 0.07);
    }
    lens.x += (lens.tx - lens.x) * 0.08;
    lens.y += (lens.ty - lens.y) * 0.08;

    // 1. Draw unrefracted cinema background
    drawScene(ctx, t, 1, 0, 0);

    // 2. Optical Liquid Glass Capsule Lens (magnified & refracted core + RGB chromatic rim)
    const lw = isNarrow ? Math.min(w * 0.74, 240) : Math.min(w * 0.42, 340);
    const lh = isNarrow ? 76 : Math.min(h * 0.32, 130);
    const lx = lens.x * w - lw / 2;
    const ly = lens.y * h - lh / 2;
    const lr = lh / 2;

    // Subtle elevation shadow beneath glass lens
    ctx.save();
    ctx.shadowColor = "rgba(0, 0, 0, 0.55)";
    ctx.shadowBlur = 38;
    ctx.shadowOffsetY = 18;
    ctx.fillStyle = "rgba(0, 0, 0, 0.15)";
    roundedRectPath(ctx, lx, ly, lw, lh, lr);
    ctx.fill();
    ctx.restore();

    // Clipped refracted interior (magnified 1.18x + slight optical shift)
    ctx.save();
    roundedRectPath(ctx, lx, ly, lw, lh, lr);
    ctx.clip();

    const shiftX = (0.5 - lens.x) * 34;
    const shiftY = (0.5 - lens.y) * 24;
    drawScene(ctx, t, 1.18, shiftX, shiftY);

    // Subtle frosted luminous glass glaze inside lens
    const glaze = ctx.createLinearGradient(lx, ly, lx, ly + lh);
    glaze.addColorStop(0, "rgba(255, 255, 255, 0.18)");
    glaze.addColorStop(0.28, "rgba(255, 255, 255, 0.04)");
    glaze.addColorStop(0.75, "rgba(255, 255, 255, 0.02)");
    glaze.addColorStop(1, "rgba(255, 255, 255, 0.12)");
    ctx.fillStyle = glaze;
    ctx.fillRect(lx, ly, lw, lh);

    // Internal chromatic dispersion edge (Cobalt left, Vermilion/Amber right)
    const disp = ctx.createLinearGradient(lx, ly, lx + lw, ly + lh);
    disp.addColorStop(0, "rgba(88, 128, 255, 0.24)");
    disp.addColorStop(0.22, "rgba(255, 255, 255, 0)");
    disp.addColorStop(0.78, "rgba(255, 255, 255, 0)");
    disp.addColorStop(1, "rgba(255, 118, 72, 0.22)");
    ctx.strokeStyle = disp;
    ctx.lineWidth = 6;
    roundedRectPath(ctx, lx + 2, ly + 2, lw - 4, lh - 4, lr - 2);
    ctx.stroke();

    // Clean minimal lens inner label
    ctx.fillStyle = "rgba(255, 255, 255, 0.92)";
    ctx.font = isNarrow
      ? '600 12px -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", sans-serif'
      : '600 13px -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", sans-serif';
    ctx.textAlign = "center";
    ctx.textBaseline = "middle";
    ctx.fillText(isNarrow ? "Liquid Glass · 实时折射" : "Optical Liquid Glass · SDF 实时折射", lx + lw / 2, ly + lh / 2);

    ctx.restore();

    // Specular outer glass rim
    ctx.save();
    const rim = ctx.createLinearGradient(lx, ly, lx + lw, ly + lh);
    rim.addColorStop(0, "rgba(255, 255, 255, 0.62)");
    rim.addColorStop(0.35, "rgba(180, 205, 255, 0.22)");
    rim.addColorStop(0.7, "rgba(255, 255, 255, 0.14)");
    rim.addColorStop(1, "rgba(255, 210, 150, 0.44)");
    ctx.strokeStyle = rim;
    ctx.lineWidth = 1.25;
    roundedRectPath(ctx, lx, ly, lw, lh, lr);
    ctx.stroke();
    ctx.restore();

    if (visible && !reducedMotion()) {
      raf = requestAnimationFrame(render);
    }
  }

  resize();
  window.addEventListener("resize", resize, { passive: true });

  frame.addEventListener("pointermove", (e) => {
    const rect = frame.getBoundingClientRect();
    hovering = true;
    lens.tx = Math.min(0.84, Math.max(0.16, (e.clientX - rect.left) / rect.width));
    lens.ty = Math.min(0.74, Math.max(0.24, (e.clientY - rect.top) / rect.height));
  });
  frame.addEventListener("pointerleave", () => {
    hovering = false;
  });

  if (reducedMotion()) {
    render(0);
    return;
  }

  if ("IntersectionObserver" in window) {
    const io = new IntersectionObserver((entries) => {
      visible = entries[0]?.isIntersecting ?? true;
      if (visible && !raf) raf = requestAnimationFrame(render);
      else if (!visible && raf) {
        cancelAnimationFrame(raf);
        raf = 0;
      }
    });
    io.observe(frame);
  }
  raf = requestAnimationFrame(render);
}

/* ==========================================================================
   3. Experience Gallery (Real Screenshots + Isolated Interactive Trakt)
   ========================================================================== */

function initExperience() {
  const tabs = [...document.querySelectorAll("[data-exp]")];
  const phonePanel = document.getElementById("exp-phone-panel");
  const traktPanel = document.getElementById("trakt");
  const subPills = document.getElementById("exp-sub-pills");
  const img = document.getElementById("exp-screen-img");
  const scrollBox = document.getElementById("exp-phone-scroll");

  function showImage(item) {
    if (!img) return;
    img.classList.add("is-fade");
    setTimeout(() => {
      img.src = item.src;
      img.alt = item.alt;
      if (scrollBox) scrollBox.scrollTop = 0;
      img.onload = () => img.classList.remove("is-fade");
      if (img.complete) img.classList.remove("is-fade");
    }, 110);
  }

  function selectExp(key) {
    tabs.forEach((b) => {
      const on = b.dataset.exp === key;
      b.classList.toggle("is-active", on);
      b.setAttribute("aria-selected", String(on));
    });

    const isTrakt = key === "trakt";
    if (phonePanel) phonePanel.hidden = isTrakt;
    if (traktPanel) traktPanel.hidden = !isTrakt;
    if (isTrakt) return;

    const list = EXP_GROUPS[key] || EXP_GROUPS.appearance;
    if (subPills) {
      subPills.replaceChildren(
        ...list.map((item, idx) =>
          el(
            "button",
            {
              class: `sub-pill${idx === 0 ? " is-active" : ""}`,
              type: "button",
              onclick: (e) => {
                subPills.querySelectorAll(".sub-pill").forEach((p) => p.classList.remove("is-active"));
                e.currentTarget.classList.add("is-active");
                showImage(item);
              },
            },
            item.label,
          ),
        ),
      );
    }
    showImage(list[0]);
  }

  tabs.forEach((btn) => btn.addEventListener("click", () => selectExp(btn.dataset.exp)));
  selectExp("appearance");

  // Interactive Trakt Widget
  const traktBtns = [...document.querySelectorAll("[data-trakt-view]")];
  const weekView = document.getElementById("trakt-view-week");
  const cardView = document.getElementById("trakt-view-card");
  const statusEl = document.getElementById("trakt-status");

  const now = new Date();
  const todayIdx = (now.getDay() + 6) % 7;
  const monday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - todayIdx);
  const wdLabels = ["一", "二", "三", "四", "五", "六", "日"];

  const shows = [
    { id: "a", day: todayIdx, name: "示例连载剧集", code: "S2 · E07", time: "20:00", watched: false },
    { id: "b", day: todayIdx, name: "示例科幻动画", code: "S1 · E12", time: "22:30", watched: true },
    { id: "c", day: (todayIdx + 1) % 7, name: "示例悬疑剧", code: "S3 · E09", time: "21:00", watched: false },
    { id: "d", day: (todayIdx + 3) % 7, name: "示例纪录片", code: "S1 · E04", time: "19:30", watched: false },
  ];
  const eps = Array.from({ length: 12 }, (_, i) => ({ ep: i + 1, aired: i < 8, watched: i < 6 }));

  let selectedDay = todayIdx;
  let syncTimer = 0;
  function pulse(msg) {
    if (!statusEl) return;
    statusEl.textContent = "同步中…";
    clearTimeout(syncTimer);
    syncTimer = setTimeout(() => { statusEl.textContent = msg; }, 420);
  }

  function renderWeek() {
    const daysEl = document.getElementById("tk-days");
    const listEl = document.getElementById("tk-list");
    if (!daysEl || !listEl) return;

    daysEl.replaceChildren(
      ...wdLabels.map((lbl, idx) => {
        const d = new Date(monday.getFullYear(), monday.getMonth(), monday.getDate() + idx);
        const has = shows.some((s) => s.day === idx);
        const on = idx === selectedDay;
        return el(
          "button",
          {
            class: `tk-day${on ? " is-active" : ""}`,
            type: "button",
            role: "tab",
            "aria-selected": String(on),
            onclick: () => { selectedDay = idx; renderWeek(); },
          },
          el("small", null, idx === todayIdx ? "今" : lbl),
          el("strong", null, String(d.getDate())),
          el("i", { class: `tk-dot${has ? "" : " is-none"}` }),
        );
      }),
    );

    const items = shows.filter((s) => s.day === selectedDay);
    if (!items.length) {
      listEl.replaceChildren(el("div", { class: "tk-empty" }, "这一天暂无排期"));
      return;
    }
    listEl.replaceChildren(
      ...items.map((item) =>
        el(
          "div",
          { class: "tk-row" },
          el("div", null, el("strong", null, item.name), el("small", null, `${item.code} · ${item.time}`)),
          el(
            "button",
            {
              class: `tk-toggle${item.watched ? " is-on" : ""}`,
              type: "button",
              onclick: () => {
                item.watched = !item.watched;
                if (item.id === "a") {
                  eps[6].watched = item.watched;
                  renderCard();
                }
                renderWeek();
                pulse(item.watched ? `已标记 ${item.code}` : `已取消 ${item.code}`);
              },
            },
            item.watched ? "已看" : "标为已看",
          ),
        ),
      ),
    );
  }

  function renderCard() {
    const grid = document.getElementById("tk-eps");
    const countEl = document.getElementById("tk-count");
    const fill = document.getElementById("tk-progress-fill");
    if (!grid) return;

    const aired = eps.filter((e) => e.aired).length;
    const done = eps.filter((e) => e.aired && e.watched).length;
    if (countEl) countEl.textContent = `${done} / ${aired} 集`;
    if (fill) fill.style.width = `${Math.round((done / aired) * 100)}%`;

    grid.replaceChildren(
      ...eps.map((item) =>
        el(
          "button",
          {
            class: `tk-ep${item.watched ? " is-on" : ""}`,
            type: "button",
            disabled: !item.aired,
            onclick: () => {
              item.watched = !item.watched;
              if (item.ep === 7) {
                const a = shows.find((s) => s.id === "a");
                if (a) a.watched = item.watched;
                renderWeek();
              }
              renderCard();
              pulse(`已同步 E${String(item.ep).padStart(2, "0")}`);
            },
          },
          `E${String(item.ep).padStart(2, "0")}`,
        ),
      ),
    );
  }

  function switchTraktView(view) {
    traktBtns.forEach((b) => {
      const on = b.dataset.traktView === view;
      b.classList.toggle("is-active", on);
      b.setAttribute("aria-selected", String(on));
    });
    if (weekView) weekView.hidden = view !== "week";
    if (cardView) cardView.hidden = view !== "card";
  }

  traktBtns.forEach((b) => b.addEventListener("click", () => switchTraktView(b.dataset.traktView)));
  renderWeek();
  renderCard();

  // Preserve README deep links (?trakt=week / ?trakt=card)
  const param = new URLSearchParams(location.search).get("trakt");
  if (param === "week" || param === "card") {
    selectExp("trakt");
    switchTraktView(param);
    const expSec = document.getElementById("experience");
    revealIn(expSec);
    requestAnimationFrame(() => {
      expSec?.scrollIntoView({ behavior: reducedMotion() ? "auto" : "smooth" });
    });
  }
}

/* ==========================================================================
   4. Unified Download Center (Strictly Public Repository Koreplay-site)
   ========================================================================== */

function selectDownloadTab(tab) {
  const btns = [...document.querySelectorAll("[data-dl-tab]")];
  const desk = document.getElementById("dl-panel-desktop");
  const andr = document.getElementById("dl-panel-android");
  btns.forEach((b) => {
    const on = b.dataset.dlTab === tab;
    b.classList.toggle("is-active", on);
    b.setAttribute("aria-selected", String(on));
  });
  if (desk) desk.hidden = tab !== "desktop";
  if (andr) andr.hidden = tab !== "android";
}

function initDownloadUI() {
  const isAndroid = state.os === "android";
  const ctaNames = {
    windows: "下载 Windows 版",
    macos: "下载 macOS 版",
    linux: "下载 Linux 版",
    android: "下载 Android 版",
  };
  const lbl = document.getElementById("hero-dl-label");
  if (lbl) lbl.textContent = ctaNames[state.os] || "下载 Koreplay";

  const heroRel = document.getElementById("hero-release-btn");
  if (heroRel) {
    heroRel.href = isAndroid ? LINKS.androidLatestRelease : LINKS.pcReleases;
    heroRel.textContent = isAndroid ? "Android 发布页" : "前往发布页";
  }

  selectDownloadTab(isAndroid ? "android" : "desktop");

  if (!isAndroid) {
    const card = document.querySelector(`[data-os="${state.os}"]`);
    if (card) {
      card.classList.add("is-current");
      const tag = card.querySelector(".os-tag");
      if (tag) tag.hidden = false;
    }
  }

  document.querySelectorAll("[data-dl-tab]").forEach((b) => {
    b.addEventListener("click", () => selectDownloadTab(b.dataset.dlTab));
  });
  document.querySelectorAll("[data-jump-dl]").forEach((a) => {
    a.addEventListener("click", () => selectDownloadTab(a.dataset.jumpDl));
  });

  const abiBtns = [...document.querySelectorAll("[data-abi]")];
  const syncAbi = () => {
    abiBtns.forEach((b) => {
      const on = b.dataset.abi === state.abi;
      b.classList.toggle("is-active", on);
      b.setAttribute("aria-selected", String(on));
    });
  };
  syncAbi();
  abiBtns.forEach((b) => {
    b.addEventListener("click", () => {
      state.abi = b.dataset.abi;
      store.set(ABI_KEY, state.abi);
      syncAbi();
      renderAndroidCatalog();
    });
  });
}

function applyPublicDesktopAssets(releases) {
  if (!Array.isArray(releases)) return;
  // Find the newest public release in Koreplay-site that contains desktop assets
  const pcRel = releases.find((r) =>
    Array.isArray(r.assets) && r.assets.some((a) => /-(windows-x64|macos-arm64|macos-x64|linux-x64)\./i.test(a.name || "")),
  );
  if (!pcRel) return;

  const tagEl = document.getElementById("pc-tag");
  const dateEl = document.getElementById("pc-date");
  if (tagEl && pcRel.tag_name) tagEl.textContent = pcRel.tag_name;
  if (dateEl && pcRel.published_at) {
    dateEl.textContent = `发布于 ${formatDate(pcRel.published_at)} · 所有平台均内置脚本运行环境`;
  }

  const bind = (linkId, szId, suffix) => {
    const asset = pcRel.assets.find((a) => a.name && a.name.endsWith(suffix));
    if (!asset) return null;
    const aEl = document.getElementById(linkId);
    const sEl = document.getElementById(szId);
    if (aEl && asset.browser_download_url) aEl.href = asset.browser_download_url;
    if (sEl && asset.size) sEl.textContent = formatSize(asset.size);
    return asset;
  };

  bind("pc-win-setup", "pc-win-setup-sz", "-windows-x64-setup.exe");
  bind("pc-win-portable", "pc-win-portable-sz", "-windows-x64-portable.7z");
  bind("pc-mac-arm", "pc-mac-arm-sz", "-macos-arm64.dmg");
  bind("pc-mac-x64", "pc-mac-x64-sz", "-macos-x64.dmg");
  const deb = bind("pc-linux-deb", "pc-linux-deb-sz", "-linux-x64.deb");

  if (deb?.name) {
    const cmdBtn = document.getElementById("pc-linux-cmd");
    if (cmdBtn) {
      const cmd = `sudo apt install ./${deb.name}`;
      cmdBtn.dataset.copy = cmd;
      const code = cmdBtn.querySelector("code");
      if (code) code.textContent = cmd;
    }
  }

  const sha = pcRel.assets.find((a) => a.name === "SHA256SUMS.txt");
  const shaLink = document.getElementById("pc-sha-link");
  if (sha?.browser_download_url && shaLink) {
    shaLink.href = sha.browser_download_url;
    shaLink.textContent = "SHA256SUMS.txt";
  }
}

async function loadPublicReleases() {
  const cached = store.getJson(PC_CACHE_KEY, 5 * 60 * 1000);
  if (cached) applyPublicDesktopAssets(cached);
  try {
    const res = await fetch(LINKS.apiSiteReleases, { headers: { Accept: "application/vnd.github+json" } });
    if (!res.ok) return;
    const data = await res.json();
    if (Array.isArray(data)) {
      store.setJson(PC_CACHE_KEY, data);
      applyPublicDesktopAssets(data);
    }
  } catch (_) {
    // Silent fallback: all links already point cleanly to Koreplay-site/releases
  }
}

function registerDynamicExtensions(packages) {
  for (const pkg of packages) {
    if (pkg.id === "host" || Object.hasOwn(PLUGINS_META, pkg.id)) continue;
    PLUGINS_META[pkg.id] = {
      name: pkg.name || pkg.id,
      kind: pkg.kind === "extension" ? "extension" : "runtime",
      desc: pkg.description || "独立安装的插件组件",
    };
  }
}

function renderAndroidCatalog() {
  const wrap = document.getElementById("android-catalog");
  if (!wrap) return;
  if (!state.manifest) {
    wrap.replaceChildren(el("div", { class: "catalog-state" }, state.manifestError || "暂时无法读取清单，请前往发布页查看。"));
    return;
  }

  const pkgs = state.manifest.packages.filter((p) => p.id !== "host" && p.abi === state.abi);
  const groups = [];

  for (const g of GROUPS) {
    const items = pkgs.filter((p) => (PLUGINS_META[p.id]?.kind || "runtime") === g.kind);
    if (!items.length) continue;

    groups.push(
      el(
        "div",
        { class: "cat-group" },
        el("h4", null, g.title, el("span", null, g.note)),
        el(
          "div",
          { class: "cat-list" },
          ...items.map((pkg) => {
            const meta = PLUGINS_META[pkg.id] || { name: pkg.id, desc: "独立插件" };
            return el(
              "div",
              { class: "cat-row" },
              el("div", { class: "cat-name" }, el("strong", null, meta.name), el("small", null, meta.desc)),
              el("span", { class: "cat-ver" }, `v${pkg.version} · ${formatSize(pkg.size)}`),
              el(
                "button",
                {
                  class: "cat-sha",
                  type: "button",
                  title: `点击复制 SHA-256：${pkg.sha256}`,
                  onclick: () => copyText(pkg.sha256, `已复制 ${meta.name} SHA-256`),
                },
                `SHA-256 ${pkg.sha256.slice(0, 10)}…`,
              ),
              el(
                "a",
                { class: "cat-dl", href: LINKS.androidLatestRelease, target: "_blank", rel: "noreferrer" },
                "前往发布页",
              ),
            );
          }),
        ),
      ),
    );
  }

  wrap.replaceChildren(...groups);
}

async function loadAndroidManifest() {
  try {
    const res = await fetch("./data/latest.json", { cache: "no-store" });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const data = await res.json();
    if (!Array.isArray(data?.packages)) throw new Error("清单格式无效");

    registerDynamicExtensions(data.packages);
    state.manifest = data;

    const host = data.packages.find((p) => p.id === "host");
    const tagEl = document.getElementById("and-tag");
    const dateEl = document.getElementById("and-date");
    const hostMeta = document.getElementById("and-host-meta");
    const hostSha = document.getElementById("and-host-sha");
    const shaLink = document.getElementById("and-sha-link");
    const heroMeta = document.getElementById("hero-meta");

    if (tagEl && data.releaseTag) tagEl.textContent = data.releaseTag;
    if (dateEl && data.publishedAt) {
      dateEl.textContent = `发布于 ${formatDate(data.publishedAt)} · Host API v${data.hostApi ?? 1}`;
    }
    if (shaLink && data.checksums) shaLink.href = data.checksums;

    if (host) {
      if (hostMeta) hostMeta.textContent = `v${host.version} · ${formatSize(host.size)} · ARM64 / ARM32 通用`;
      if (heroMeta) heroMeta.textContent = `Windows · macOS · Linux · Android v${host.version}`;
      if (hostSha && host.sha256) {
        hostSha.hidden = false;
        hostSha.textContent = `SHA-256 ${host.sha256.slice(0, 10)}…`;
        hostSha.title = `点击复制完整 SHA-256：${host.sha256}`;
        hostSha.onclick = () => copyText(host.sha256, "已复制本体 APK SHA-256");
      }
    }

    renderAndroidCatalog();
  } catch (err) {
    state.manifestError = `无法读取版本清单（${err?.message || "网络错误"}）`;
    renderAndroidCatalog();
  }
}

/* ==========================================================================
   Live Public Repository Stars (Shields.io + GitHub API Race)
   ========================================================================== */

async function fetchStars(repo) {
  const cached = store.getJson(STAR_CACHE_PREFIX + repo, 60 * 1000);
  if (cached && typeof cached.count === "number") return cached;

  // Prefer GitHub REST API for exact integer stargazers_count; fall back to Shields.io
  // only when the visitor's IP hits GitHub's unauthenticated rate limit.
  try {
    const res = await fetch(`https://api.github.com/repos/${repo}`, {
      headers: { Accept: "application/vnd.github+json" },
      cache: "no-store",
    });
    if (res.ok) {
      const data = await res.json();
      if (typeof data?.stargazers_count === "number" && Number.isFinite(data.stargazers_count)) {
        const result = { count: data.stargazers_count, exact: true, display: data.stargazers_count.toLocaleString("zh-CN") };
        store.setJson(STAR_CACHE_PREFIX + repo, result);
        return result;
      }
    }
  } catch (_) {
    // Fall through to Shields.io live mirror
  }

  const res = await fetch(`https://img.shields.io/github/stars/${repo}.json`, { cache: "no-store" });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const data = await res.json();
  const raw = String(data?.value ?? data?.message ?? "").trim();
  const m = raw.toLowerCase().replace(/,/g, "").match(/^([\d.]+)\s*([km])?$/);
  if (!m) throw new Error("Invalid star payload");
  const suffix = m[2];
  const mul = suffix === "m" ? 1e6 : suffix === "k" ? 1e3 : 1;
  const count = Math.round(Number(m[1]) * mul);
  const exact = !suffix;
  const result = { count, exact, display: exact ? count.toLocaleString("zh-CN") : `${raw}+` };
  store.setJson(STAR_CACHE_PREFIX + repo, result);
  return result;
}

function updateStarStrip(starData) {
  const strip = document.getElementById("star-strip");
  const textEl = document.getElementById("star-strip-text");
  const fillEl = document.getElementById("star-strip-fill");
  const countEl = document.getElementById("star-strip-count");
  const linkEl = document.getElementById("star-strip-link");
  if (!strip || !starData || typeof starData.count !== "number") return;

  const { count, display } = starData;
  const unlocked = count >= PC_UNLOCK_GOAL;
  const pct = Math.min(100, Math.max(0, (count / PC_UNLOCK_GOAL) * 100));
  strip.classList.toggle("is-unlocked", unlocked);
  if (fillEl) fillEl.style.width = `${pct.toFixed(1)}%`;
  if (countEl) countEl.textContent = `${display} / ${PC_UNLOCK_GOAL}`;

  if (unlocked) {
    if (textEl) textEl.innerHTML = "已达成 <strong>888 Star</strong> · PC 端源码开源已解锁";
    if (linkEl) linkEl.textContent = "查看源码仓库";
  } else {
    const left = PC_UNLOCK_GOAL - count;
    if (textEl) {
      textEl.innerHTML = `Android 端已开源 · 源码仓库满 <strong>${PC_UNLOCK_GOAL} Star</strong> 解锁 PC 端开源（还差 ${left.toLocaleString("zh-CN")}）`;
    }
    if (linkEl) linkEl.textContent = "点亮 Star";
  }
}

function initStars() {
  const starPromiseByRepo = new Map();
  const loadRepo = (repo) => {
    if (!starPromiseByRepo.has(repo)) {
      starPromiseByRepo.set(repo, fetchStars(repo));
    }
    return starPromiseByRepo.get(repo);
  };

  loadRepo(ANDROID_REPO)
    .then((data) => updateStarStrip(data))
    .catch(() => {});

  document.querySelectorAll("[data-star]").forEach((node) => {
    const repo = node.dataset.star;
    const goal = Number(node.dataset.starGoal || 0);
    loadRepo(repo)
      .then((data) => {
        node.textContent = goal > 0
          ? `★ ${data.display} / ${goal} →`
          : `★ ${data.display} →`;
      })
      .catch(() => {});
  });
}

/* ==========================================================================
   Boot
   ========================================================================== */

function boot() {
  initNav();
  initReveals();
  initOpticsCanvas();
  initExperience();
  initDownloadUI();

  document.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-copy]");
    if (!btn) return;
    copyText(btn.dataset.copy, btn.dataset.copyMsg || "已复制");
  });

  loadAndroidManifest();
  loadPublicReleases();
  initStars();
}

boot();
