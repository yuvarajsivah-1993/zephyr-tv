// stb.js — Set-Top Box (DTH) channel numbering, numeric remote entry,
// CH+/CH- switching, and bottom channel information overlay for JioTV Go.
(function () {
  if (window.__jiotvStbInitialized) return;
  window.__jiotvStbInitialized = true;

  const CHANNELS_CACHE_KEY = "jiotv_stb_channels_cache_v1";
  const TV_FULLSCREEN_KEY = "jiotv_stb_tv_fullscreen_v1";
  const LAST_CHANNEL_KEY = "jiotv_stb_last_channel_v1";
  const AUTO_PLAY_KEY = "jiotv_stb_autoplay_v1";
  const CHANNELS_CACHE_TTL_MS = 60 * 60 * 1000; // 1 hour
  const NUMERIC_COMMIT_DELAY_MS = 1800;
  const NUMERIC_ERROR_HIDE_MS = 1700;
  const INFO_OVERLAY_TIMEOUT_MS = 5000;
  const MAX_NUMERIC_DIGITS = 4;
  const CHANNEL_SWITCH_DEBOUNCE_MS = 250;

  const state = {
    channelMap: null, // { list, byNumber, byId, indexById, usedLCN }
    loadingPromise: null,
    epgData: null,
    numericBuffer: "",
    numericTimer: null,
    numericErrorTimer: null,
    numericActive: false,
    infoTimer: null,
    infoVisible: false,
    infoInteracting: false,
    tvFullscreen: true,
    guideOpen: false,
    guideFilter: "",
    lastSwitchAt: 0,
    isSwitching: false,
  };

  function formatChannelNumber(num) {
    const n = Number(num);
    if (!Number.isFinite(n) || n <= 0) return "---";
    return String(Math.floor(n)).padStart(3, "0");
  }

  function extractLCN(channel) {
    if (!channel || typeof channel !== "object") return null;
    const candidates = [
      channel.lcn,
      channel.channel_number,
      channel.channelNumber,
      channel.chno,
    ];
    for (const raw of candidates) {
      const parsed = Number.parseInt(String(raw ?? "").trim(), 10);
      if (Number.isInteger(parsed) && parsed > 0) {
        return parsed;
      }
    }
    return null;
  }

  function resolveLogoUrl(channel) {
    if (!channel || !channel.logoUrl) return "";
    const logo = String(channel.logoUrl).trim();
    if (!logo) return "";
    if (logo.startsWith("http://") || logo.startsWith("https://") || logo.startsWith("/")) {
      return logo;
    }
    return "/jtvimage/" + logo;
  }

  /**
   * Build a stable, duplicate-free bidirectional channel numbering map.
   * Preserves valid unique official LCN numbers if present in API response;
   * otherwise assigns sequential numbers 001, 002, 003, ... based on the
   * canonical ordering returned by /channels.
   */
  function buildChannelMap(rawChannels) {
    const list = [];
    const byNumber = new Map();
    const byId = new Map();
    const indexById = new Map();
    const seenIds = new Set();
    let usedLCN = false;

    const input = Array.isArray(rawChannels) ? rawChannels : [];
    const reservedNumbers = new Set();

    // Pass 1: preserve valid unique LCN numbers if API supplies them
    const lcnAssignments = new Array(input.length).fill(null);
    for (let i = 0; i < input.length; i++) {
      const ch = input[i];
      if (!ch || ch.channel_id === undefined || ch.channel_id === null) continue;
      const id = String(ch.channel_id);
      if (seenIds.has(id)) continue;
      seenIds.add(id);

      const lcn = extractLCN(ch);
      if (lcn !== null && !reservedNumbers.has(lcn)) {
        reservedNumbers.add(lcn);
        lcnAssignments[i] = lcn;
        usedLCN = true;
      }
    }

    // Pass 2: build final ordered list with unique numbers
    seenIds.clear();
    let nextSeq = 1;
    for (let i = 0; i < input.length; i++) {
      const ch = input[i];
      if (!ch || ch.channel_id === undefined || ch.channel_id === null) continue;
      const id = String(ch.channel_id);
      if (seenIds.has(id)) continue;
      seenIds.add(id);

      let num = lcnAssignments[i];
      if (num === null) {
        while (reservedNumbers.has(nextSeq)) {
          nextSeq++;
        }
        num = nextSeq;
        reservedNumbers.add(num);
        nextSeq++;
      }

      const entry = {
        ...ch,
        channel_id: id,
        channelNumber: num,
        channelNumberFormatted: formatChannelNumber(num),
      };

      const listIndex = list.length;
      list.push(entry);
      byNumber.set(num, entry);
      byId.set(id, entry);
      indexById.set(id, listIndex);
    }

    return { list, byNumber, byId, indexById, usedLCN };
  }

  function readCachedChannels() {
    try {
      const raw = sessionStorage.getItem(CHANNELS_CACHE_KEY);
      if (!raw) return null;
      const parsed = JSON.parse(raw);
      if (!parsed || !Array.isArray(parsed.result)) return null;
      if (Date.now() - Number(parsed.timestamp || 0) > CHANNELS_CACHE_TTL_MS) {
        return null;
      }
      return parsed.result;
    } catch (_) {
      return null;
    }
  }

  function writeCachedChannels(channels) {
    try {
      sessionStorage.setItem(
        CHANNELS_CACHE_KEY,
        JSON.stringify({ timestamp: Date.now(), result: channels })
      );
    } catch (_) {
      // Ignore storage quota errors
    }
  }

  function getCurrentChannelIdFromPage() {
    // 1. Direct match from /play/<id> or /catchup/<id>
    const match = window.location.pathname.match(/^\/(play|catchup)\/([^/?#]+)\/?$/);
    if (match && match[2] && !["play", "render", "stream"].includes(match[2])) {
      try {
        return decodeURIComponent(match[2]);
      } catch (_) {
        return match[2];
      }
    }
    // 2. Fallback to focused channel card on list page
    const active = document.activeElement;
    if (active && active.getAttribute && active.getAttribute("data-channel-id")) {
      return active.getAttribute("data-channel-id");
    }
    return null;
  }

  function isPlayerPage() {
    return Boolean(
      document.getElementById("playerIframe") ||
        /^\/play\/[^/?#]+/.test(window.location.pathname)
    );
  }

  function buildPlayUrl(channelId) {
    const id = encodeURIComponent(String(channelId));
    let quality = "";
    try {
      const params = new URLSearchParams(window.location.search);
      quality = params.get("q") || "";
      if (!quality) {
        const stored = localStorage.getItem("quality");
        if (stored) {
          const parsed = JSON.parse(stored);
          if (parsed && parsed !== "auto") quality = String(parsed);
        }
      }
    } catch (_) {
      // Ignore parse errors
    }
    if (quality && quality !== "auto") {
      return `/play/${id}?q=${encodeURIComponent(quality)}`;
    }
    return `/play/${id}`;
  }

  function readFallbackChannelsFromDOM() {
    const cards = document.querySelectorAll("a.card[data-channel-id]");
    const list = [];
    cards.forEach((card) => {
      const id = card.getAttribute("data-channel-id");
      if (!id) return;
      const nameEl = card.querySelector(".font-bold, .font-semibold");
      const imgEl = card.querySelector("img");
      list.push({
        channel_id: id,
        channel_name: nameEl ? nameEl.textContent.trim() : id,
        logoUrl: imgEl ? imgEl.getAttribute("src") || "" : "",
        isHD: false,
      });
    });
    return list;
  }

  async function loadChannels(forceRefresh = false) {
    if (state.channelMap && !forceRefresh) return state.channelMap;
    if (state.loadingPromise && !forceRefresh) return state.loadingPromise;

    state.loadingPromise = (async () => {
      if (!forceRefresh) {
        const cached = readCachedChannels();
        if (cached && cached.length > 0) {
          state.channelMap = buildChannelMap(cached);
          applyChannelListBadges();
          updateInfoOverlayContent();
          if (state.guideOpen) renderGuideList(state.guideFilter);
          return state.channelMap;
        }
      }

      try {
        const fetcher =
          typeof getJSON === "function"
            ? getJSON("/channels")
            : fetch("/channels").then((r) => {
                if (!r.ok) throw new Error(`HTTP ${r.status}`);
                return r.json();
              });
        const data = await fetcher;
        const result = data && Array.isArray(data.result) ? data.result : [];
        if (result.length > 0) {
          writeCachedChannels(result);
          state.channelMap = buildChannelMap(result);
          applyChannelListBadges();
          updateInfoOverlayContent();
          if (state.guideOpen) renderGuideList(state.guideFilter);
          return state.channelMap;
        }
      } catch (err) {
        console.warn("[STB] Unable to load /channels, checking DOM fallback:", err);
      }

      const domChannels = readFallbackChannelsFromDOM();
      if (domChannels.length > 0) {
        state.channelMap = buildChannelMap(domChannels);
        applyChannelListBadges();
      }
      return state.channelMap;
    })();

    try {
      return await state.loadingPromise;
    } finally {
      state.loadingPromise = null;
    }
  }

  function applyChannelListBadges() {
    const cards = document.querySelectorAll("a.card[data-channel-id]");
    if (cards.length === 0) return;

    // If map isn't loaded yet, seed immediate visual badges from DOM order
    // so the user sees numbers right away; once /channels resolves, stable
    // canonical numbers replace them cleanly.
    const map = state.channelMap;
    cards.forEach((card, idx) => {
      const id = card.getAttribute("data-channel-id");
      if (!id) return;
      const entry = map ? map.byId.get(id) : null;
      const num = entry ? entry.channelNumber : idx + 1;
      const formatted = entry ? entry.channelNumberFormatted : formatChannelNumber(num);

      card.setAttribute("data-channel-number", formatted);
      card.setAttribute("data-channel-number-raw", String(num));

      let badge = card.querySelector(":scope > .stb-channel-badge");
      if (!badge) {
        badge = document.createElement("span");
        badge.className = "stb-channel-badge";
        badge.setAttribute("aria-label", `Channel ${formatted}`);
        card.appendChild(badge);
      } else {
        badge.setAttribute("aria-label", `Channel ${formatted}`);
      }
      badge.textContent = formatted;
    });
  }

  function getChannelByNumber(num) {
    if (!state.channelMap) return null;
    const parsed = Number.parseInt(String(num).trim(), 10);
    if (!Number.isInteger(parsed) || parsed <= 0) return null;
    return state.channelMap.byNumber.get(parsed) || null;
  }

  function getChannelById(id) {
    if (!state.channelMap || id === null || id === undefined) return null;
    return state.channelMap.byId.get(String(id)) || null;
  }

  function getAdjacentChannel(currentId, delta) {
    const map = state.channelMap;
    if (!map || map.list.length === 0) return null;

    const total = map.list.length;
    const step = delta >= 0 ? 1 : -1;

    if (currentId !== null && currentId !== undefined) {
      const idx = map.indexById.get(String(currentId));
      if (idx !== undefined) {
        const nextIdx = (idx + step + total) % total;
        return map.list[nextIdx];
      }
    }

    return step > 0 ? map.list[0] : map.list[total - 1];
  }

  // --- Numeric Input Overlay ---

  function ensureNumericOverlay() {
    let el = document.getElementById("stb-num-overlay");
    if (el) return el;

    el = document.createElement("div");
    el.id = "stb-num-overlay";
    el.className = "stb-num-overlay";
    el.setAttribute("role", "status");
    el.setAttribute("aria-live", "polite");

    const label = document.createElement("div");
    label.id = "stb-num-label";
    label.className = "stb-num-label";
    label.textContent = "Channel";

    const digits = document.createElement("div");
    digits.id = "stb-num-digits";
    digits.className = "stb-num-digits";

    const preview = document.createElement("div");
    preview.id = "stb-num-preview";
    preview.className = "stb-num-preview";
    preview.style.display = "none";

    const previewImg = document.createElement("img");
    previewImg.id = "stb-num-preview-logo";
    previewImg.alt = "";
    previewImg.onerror = function () {
      previewImg.style.display = "none";
    };

    const previewName = document.createElement("span");
    previewName.id = "stb-num-preview-name";

    preview.appendChild(previewImg);
    preview.appendChild(previewName);

    const hint = document.createElement("div");
    hint.id = "stb-num-hint";
    hint.className = "stb-num-hint";
    hint.textContent = "OK to switch • Back to cancel";

    el.appendChild(label);
    el.appendChild(digits);
    el.appendChild(preview);
    el.appendChild(hint);

    document.body.appendChild(el);
    return el;
  }

  function clearNumericTimers() {
    if (state.numericTimer) {
      clearTimeout(state.numericTimer);
      state.numericTimer = null;
    }
    if (state.numericErrorTimer) {
      clearTimeout(state.numericErrorTimer);
      state.numericErrorTimer = null;
    }
  }

  function hideNumericOverlay() {
    clearNumericTimers();
    state.numericBuffer = "";
    state.numericActive = false;
    const el = document.getElementById("stb-num-overlay");
    if (el) {
      el.classList.remove("stb-visible", "stb-error");
    }
  }

  function showNumericOverlay(digitsText, options = {}) {
    const el = ensureNumericOverlay();
    const label = document.getElementById("stb-num-label");
    const digits = document.getElementById("stb-num-digits");
    const preview = document.getElementById("stb-num-preview");
    const previewImg = document.getElementById("stb-num-preview-logo");
    const previewName = document.getElementById("stb-num-preview-name");
    const hint = document.getElementById("stb-num-hint");

    el.classList.toggle("stb-error", Boolean(options.error));
    if (label) label.textContent = options.label || "Channel";
    if (digits) digits.textContent = digitsText;

    if (options.channel) {
      const logo = resolveLogoUrl(options.channel);
      if (previewImg) {
        if (logo) {
          previewImg.src = logo;
          previewImg.style.display = "block";
        } else {
          previewImg.style.display = "none";
        }
      }
      if (previewName) previewName.textContent = options.channel.channel_name || "";
      if (preview) preview.style.display = "flex";
    } else if (options.message) {
      if (previewImg) previewImg.style.display = "none";
      if (previewName) previewName.textContent = options.message;
      if (preview) preview.style.display = "flex";
    } else {
      if (preview) preview.style.display = "none";
    }

    if (hint) {
      hint.textContent =
        options.hint !== undefined
          ? options.hint
          : "OK to switch • Back to cancel";
    }

    el.classList.add("stb-visible");
  }

  function switchToChannel(channel) {
    if (!channel || !channel.channel_id) return false;
    const now = Date.now();
    if (state.isSwitching && now - state.lastSwitchAt < CHANNEL_SWITCH_DEBOUNCE_MS) {
      return false;
    }
    state.isSwitching = true;
    state.lastSwitchAt = now;

    saveLastChannelId(channel.channel_id);
    const targetUrl = buildPlayUrl(channel.channel_id);
    showNumericOverlay(channel.channelNumberFormatted || formatChannelNumber(channel.channelNumber), {
      label: "Switching to",
      channel,
      hint: "",
    });

    window.location.href = targetUrl;
    return true;
  }

  function commitNumericInput() {
    if (!state.numericBuffer) {
      hideNumericOverlay();
      return false;
    }
    const raw = state.numericBuffer;
    clearNumericTimers();
    state.numericActive = false;

    const parsed = Number.parseInt(raw, 10);
    const channel = getChannelByNumber(parsed);

    if (channel) {
      state.numericBuffer = "";
      return switchToChannel(channel);
    }

    const displayNum = formatChannelNumber(parsed || raw);
    state.numericBuffer = "";
    showNumericOverlay(displayNum, {
      label: "Unavailable",
      message: `Channel ${displayNum} not found`,
      hint: "",
      error: true,
    });
    state.numericErrorTimer = setTimeout(hideNumericOverlay, NUMERIC_ERROR_HIDE_MS);
    return false;
  }

  function handleDigit(digit) {
    const d = String(digit);
    if (!/^[0-9]$/.test(d)) return false;

    // Ensure channels are loading in the background
    if (!state.channelMap && !state.loadingPromise) {
      loadChannels();
    }

    clearNumericTimers();
    if (state.numericBuffer.length >= MAX_NUMERIC_DIGITS) {
      state.numericBuffer = d;
    } else {
      state.numericBuffer += d;
    }
    state.numericActive = true;

    const parsed = Number.parseInt(state.numericBuffer, 10);
    const match = Number.isInteger(parsed) && parsed > 0 ? getChannelByNumber(parsed) : null;

    showNumericOverlay(state.numericBuffer, {
      label: "Enter Channel",
      channel: match || undefined,
      message:
        !match && state.channelMap
          ? `No channel #${formatChannelNumber(parsed || 0)}`
          : undefined,
      hint: "OK to switch • Back to cancel",
    });

    state.numericTimer = setTimeout(() => {
      commitNumericInput();
    }, NUMERIC_COMMIT_DELAY_MS);
    return true;
  }

  function cancelNumericInput() {
    if (!state.numericActive && !state.numericBuffer) return false;
    hideNumericOverlay();
    return true;
  }

  function isNumericInputActive() {
    return state.numericActive;
  }

  // --- Channel Up / Down ---

  async function stepChannel(delta) {
    const now = Date.now();
    if (now - state.lastSwitchAt < CHANNEL_SWITCH_DEBOUNCE_MS) return false;

    if (!state.channelMap) {
      await loadChannels();
    }
    const currentId = getCurrentChannelIdFromPage();
    const nextChannel = getAdjacentChannel(currentId, delta);
    if (!nextChannel) return false;
    return switchToChannel(nextChannel);
  }

  function channelUp() {
    return stepChannel(1);
  }

  function channelDown() {
    return stepChannel(-1);
  }

  // --- DTH Bottom Channel Information Overlay ---

  function formatProgrammeTime(epoch) {
    const ms = Number(epoch);
    if (!Number.isFinite(ms) || ms <= 0) return "";
    try {
      return new Date(ms).toLocaleTimeString([], {
        hour: "2-digit",
        minute: "2-digit",
      });
    } catch (_) {
      return "";
    }
  }

  function getCurrentAndNextProgramme(epgData) {
    if (!epgData || !Array.isArray(epgData.epg)) {
      return { current: null, next: null };
    }
    const now = Date.now();
    let currentIndex = -1;
    for (let i = 0; i < epgData.epg.length; i++) {
      const show = epgData.epg[i];
      if (!show) continue;
      const start = Number(show.startEpoch);
      const end = Number(show.endEpoch);
      if (start <= now && now < end) {
        currentIndex = i;
        break;
      }
    }
    if (currentIndex === -1) return { current: null, next: null };
    return {
      current: epgData.epg[currentIndex] || null,
      next: epgData.epg[currentIndex + 1] || null,
    };
  }

  function clearInfoTimer() {
    if (state.infoTimer) {
      clearTimeout(state.infoTimer);
      state.infoTimer = null;
    }
  }

  function scheduleInfoHide() {
    clearInfoTimer();
    if (state.infoInteracting) return;
    state.infoTimer = setTimeout(() => {
      hideInfoOverlay();
    }, INFO_OVERLAY_TIMEOUT_MS);
  }

  function ensureInfoOverlay() {
    let el = document.getElementById("stb-info-overlay");
    if (el) return el;

    el = document.createElement("div");
    el.id = "stb-info-overlay";
    el.className = "stb-info-overlay";
    el.setAttribute("role", "region");
    el.setAttribute("aria-label", "Channel information");
    el.setAttribute("aria-hidden", "true");

    const row = document.createElement("div");
    row.className = "stb-info-row";

    // Logo
    const logoWrap = document.createElement("div");
    logoWrap.className = "stb-info-logo-wrap";
    logoWrap.id = "stb-info-logo-wrap";
    const logoImg = document.createElement("img");
    logoImg.id = "stb-info-logo";
    logoImg.className = "stb-info-logo";
    logoImg.alt = "";
    logoImg.onerror = function () {
      logoWrap.style.display = "none";
    };
    logoWrap.appendChild(logoImg);

    // Main text area
    const main = document.createElement("div");
    main.className = "stb-info-main";

    const header = document.createElement("div");
    header.className = "stb-info-header";

    const numberBadge = document.createElement("span");
    numberBadge.id = "stb-info-number";
    numberBadge.className = "stb-info-number";
    numberBadge.textContent = "---";

    const channelName = document.createElement("span");
    channelName.id = "stb-info-channel-name";
    channelName.className = "stb-info-channel-name";
    channelName.textContent = "Loading channel...";

    const hdPill = document.createElement("span");
    hdPill.id = "stb-info-hd";
    hdPill.className = "stb-info-pill";
    hdPill.textContent = "HD";
    hdPill.style.display = "none";

    const livePill = document.createElement("span");
    livePill.className = "stb-info-pill stb-info-pill-live";
    livePill.textContent = "LIVE";

    header.appendChild(numberBadge);
    header.appendChild(channelName);
    header.appendChild(hdPill);
    header.appendChild(livePill);

    const nowTitle = document.createElement("div");
    nowTitle.id = "stb-info-now";
    nowTitle.className = "stb-info-now";

    const meta = document.createElement("div");
    meta.id = "stb-info-meta";
    meta.className = "stb-info-meta";

    const progressTrack = document.createElement("div");
    progressTrack.id = "stb-info-progress-track";
    progressTrack.className = "stb-info-progress-track";
    progressTrack.style.display = "none";
    const progressFill = document.createElement("div");
    progressFill.id = "stb-info-progress-fill";
    progressFill.className = "stb-info-progress-fill";
    progressTrack.appendChild(progressFill);

    const nextTitle = document.createElement("div");
    nextTitle.id = "stb-info-next";
    nextTitle.className = "stb-info-next";

    main.appendChild(header);
    main.appendChild(nowTitle);
    main.appendChild(meta);
    main.appendChild(progressTrack);
    main.appendChild(nextTitle);

    // Previous / Next channel switching buttons
    const actions = document.createElement("div");
    actions.className = "stb-info-actions";

    const prevBtn = document.createElement("button");
    prevBtn.id = "stb-prev-btn";
    prevBtn.type = "button";
    prevBtn.className = "stb-btn";
    prevBtn.setAttribute("aria-label", "Previous channel");
    prevBtn.textContent = "◀ Prev";
    prevBtn.addEventListener("click", (e) => {
      e.preventDefault();
      e.stopPropagation();
      channelDown();
    });

    const nextBtn = document.createElement("button");
    nextBtn.id = "stb-next-btn";
    nextBtn.type = "button";
    nextBtn.className = "stb-btn";
    nextBtn.setAttribute("aria-label", "Next channel");
    nextBtn.textContent = "Next ▶";
    nextBtn.addEventListener("click", (e) => {
      e.preventDefault();
      e.stopPropagation();
      channelUp();
    });

    const tvBtn = document.createElement("button");
    tvBtn.id = "stb-tv-mode-btn";
    tvBtn.type = "button";
    tvBtn.className = "stb-btn";
    tvBtn.setAttribute("aria-label", "Toggle full-screen TV mode");
    tvBtn.textContent = state.tvFullscreen ? "Details" : "Full TV";
    tvBtn.addEventListener("click", (e) => {
      e.preventDefault();
      e.stopPropagation();
      toggleTVFullscreen();
    });

    const guideBtn = document.createElement("button");
    guideBtn.id = "stb-guide-btn";
    guideBtn.type = "button";
    guideBtn.className = "stb-btn";
    guideBtn.setAttribute("aria-label", "Open channel menu");
    guideBtn.textContent = "☰ Channels";
    guideBtn.addEventListener("click", (e) => {
      e.preventDefault();
      e.stopPropagation();
      toggleGuideDrawer();
    });

    actions.appendChild(prevBtn);
    actions.appendChild(nextBtn);
    actions.appendChild(guideBtn);
    actions.appendChild(tvBtn);

    row.appendChild(logoWrap);
    row.appendChild(main);
    row.appendChild(actions);
    el.appendChild(row);

    // Keep overlay alive while hovered or focused
    el.addEventListener("mouseenter", () => {
      state.infoInteracting = true;
      clearInfoTimer();
    });
    el.addEventListener("mouseleave", () => {
      state.infoInteracting = false;
      if (state.infoVisible) scheduleInfoHide();
    });
    el.addEventListener("focusin", () => {
      state.infoInteracting = true;
      clearInfoTimer();
    });
    el.addEventListener("focusout", (e) => {
      if (!el.contains(e.relatedTarget)) {
        state.infoInteracting = false;
        if (state.infoVisible) scheduleInfoHide();
      }
    });

    document.body.appendChild(el);
    return el;
  }

  function updateInfoOverlayContent() {
    const el = document.getElementById("stb-info-overlay");
    if (!el) return;

    const currentId = getCurrentChannelIdFromPage();
    const channel = getChannelById(currentId);

    const logoWrap = document.getElementById("stb-info-logo-wrap");
    const logoImg = document.getElementById("stb-info-logo");
    const numberBadge = document.getElementById("stb-info-number");
    const channelName = document.getElementById("stb-info-channel-name");
    const hdPill = document.getElementById("stb-info-hd");
    const nowTitle = document.getElementById("stb-info-now");
    const meta = document.getElementById("stb-info-meta");
    const progressTrack = document.getElementById("stb-info-progress-track");
    const progressFill = document.getElementById("stb-info-progress-fill");
    const nextTitle = document.getElementById("stb-info-next");

    if (channel) {
      if (numberBadge) numberBadge.textContent = channel.channelNumberFormatted;
      if (channelName) channelName.textContent = channel.channel_name || channel.channel_id;
      if (hdPill) hdPill.style.display = channel.isHD ? "inline-flex" : "none";
      const logoUrl = resolveLogoUrl(channel);
      if (logoImg && logoWrap) {
        if (logoUrl) {
          logoImg.src = logoUrl;
          logoImg.alt = channel.channel_name || "";
          logoWrap.style.display = "flex";
        } else {
          logoWrap.style.display = "none";
        }
      }
    } else if (currentId) {
      if (numberBadge) numberBadge.textContent = "---";
      if (channelName) channelName.textContent = `Channel ${currentId}`;
      if (logoWrap) logoWrap.style.display = "none";
      if (hdPill) hdPill.style.display = "none";
    }

    const { current, next } = getCurrentAndNextProgramme(state.epgData);
    if (current) {
      if (nowTitle) nowTitle.textContent = current.showname || "";
      const startStr = formatProgrammeTime(current.startEpoch);
      const endStr = formatProgrammeTime(current.endEpoch);
      if (meta) {
        meta.textContent = startStr && endStr ? `${startStr} – ${endStr}` : "";
      }
      const start = Number(current.startEpoch);
      const end = Number(current.endEpoch);
      if (progressTrack && progressFill && end > start) {
        const pct = Math.max(0, Math.min(100, ((Date.now() - start) / (end - start)) * 100));
        progressFill.style.width = `${pct.toFixed(1)}%`;
        progressTrack.style.display = "block";
      } else if (progressTrack) {
        progressTrack.style.display = "none";
      }
    } else {
      const domShow = document.getElementById("showname");
      const domShowText = domShow ? domShow.textContent.trim() : "";
      if (nowTitle) nowTitle.textContent = domShowText || "Programme information unavailable";
      if (meta) meta.textContent = "";
      if (progressTrack) progressTrack.style.display = "none";
    }

    if (next && next.showname) {
      const nextStart = formatProgrammeTime(next.startEpoch);
      if (nextTitle) {
        nextTitle.textContent = nextStart
          ? `Next: ${next.showname} (${nextStart})`
          : `Next: ${next.showname}`;
      }
    } else if (nextTitle) {
      nextTitle.textContent = "";
    }
  }

  function showInfoOverlay(autoHide = true) {
    if (!isPlayerPage()) return false;
    ensureInfoOverlay();
    updateInfoOverlayContent();
    const el = document.getElementById("stb-info-overlay");
    if (!el) return false;

    el.classList.add("stb-visible");
    el.setAttribute("aria-hidden", "false");
    state.infoVisible = true;

    if (!state.channelMap && !state.loadingPromise) {
      loadChannels();
    }

    if (autoHide) {
      scheduleInfoHide();
    } else {
      clearInfoTimer();
    }
    return true;
  }

  function hideInfoOverlay() {
    clearInfoTimer();
    const el = document.getElementById("stb-info-overlay");
    if (el) {
      if (el.contains(document.activeElement) && document.activeElement instanceof HTMLElement) {
        document.activeElement.blur();
      }
      el.classList.remove("stb-visible");
      el.setAttribute("aria-hidden", "true");
    }
    state.infoVisible = false;
    state.infoInteracting = false;
  }

  function toggleInfoOverlay() {
    if (state.infoVisible) {
      hideInfoOverlay();
      return false;
    }
    return showInfoOverlay(true);
  }

  function isInfoOverlayVisible() {
    return state.infoVisible;
  }

  function setEPGData(epgData) {
    state.epgData = epgData;
    if (document.getElementById("stb-info-overlay")) {
      updateInfoOverlayContent();
    }
  }

  function focusInfoButton(which = "next") {
    showInfoOverlay(true);
    const id = which === "prev" ? "stb-prev-btn" : "stb-next-btn";
    const btn = document.getElementById(id);
    if (btn) {
      btn.focus({ preventScroll: true });
      return true;
    }
    return false;
  }

  function injectPlayerInfoButton() {
    if (!isPlayerPage()) return;
    if (document.getElementById("stb-info-toggle-btn")) return;

    const aspectBtn = document.getElementById("aspect-43-toggle");
    if (!aspectBtn || !aspectBtn.parentElement) return;

    const container = aspectBtn.parentElement;
    container.classList.add("gap-2");

    const infoBtn = document.createElement("button");
    infoBtn.id = "stb-info-toggle-btn";
    infoBtn.type = "button";
    infoBtn.className = "btn btn-ghost border border-base-300 hover:border-primary stb-focus-ring";
    infoBtn.setAttribute("aria-label", "Show channel info overlay");
    infoBtn.textContent = "Channel Info";
    infoBtn.addEventListener("click", (e) => {
      e.preventDefault();
      toggleInfoOverlay();
    });

    container.appendChild(infoBtn);
  }

  function readTVFullscreenPref() {
    try {
      const raw = localStorage.getItem(TV_FULLSCREEN_KEY);
      if (raw === null) return true; // Default to DTH full-screen on /play/<id>
      return raw === "true";
    } catch (_) {
      return true;
    }
  }

  function applyTVFullscreen(enabled) {
    state.tvFullscreen = Boolean(enabled);
    if (document.body) {
      document.body.classList.toggle("stb-tv-fullscreen", state.tvFullscreen);
    }
    const tvBtn = document.getElementById("stb-tv-mode-btn");
    if (tvBtn) {
      tvBtn.textContent = state.tvFullscreen ? "Details" : "Full TV";
      tvBtn.setAttribute(
        "aria-label",
        state.tvFullscreen ? "Exit full-screen TV mode" : "Enter full-screen TV mode"
      );
    }
    try {
      localStorage.setItem(TV_FULLSCREEN_KEY, state.tvFullscreen ? "true" : "false");
    } catch (_) {
      // Ignore storage quota errors
    }
  }

  function toggleTVFullscreen() {
    if (!isPlayerPage()) return false;
    const next = !state.tvFullscreen;
    applyTVFullscreen(next);
    if (next) {
      showInfoOverlay(true);
    }
    return next;
  }

  function isTVFullscreen() {
    return state.tvFullscreen;
  }

  function ensureTVHotspot() {
    if (document.getElementById("stb-tv-hotspot")) return;
    const spot = document.createElement("div");
    spot.id = "stb-tv-hotspot";
    spot.className = "stb-tv-hotspot";
    spot.addEventListener("mousemove", () => {
      if (state.tvFullscreen && !state.infoVisible) {
        showInfoOverlay(true);
      }
    });
    spot.addEventListener("click", () => {
      if (state.tvFullscreen) {
        toggleInfoOverlay();
      }
    });
    document.body.appendChild(spot);
  }

  function getLastChannelId() {
    try {
      const id = localStorage.getItem(LAST_CHANNEL_KEY);
      return id ? String(id).trim() : null;
    } catch (_) {
      return null;
    }
  }

  function saveLastChannelId(channelId) {
    if (!channelId) return;
    try {
      localStorage.setItem(LAST_CHANNEL_KEY, String(channelId));
    } catch (_) {
      // Ignore storage quota errors
    }
  }

  function isAutoPlayEnabled() {
    try {
      const raw = localStorage.getItem(AUTO_PLAY_KEY);
      if (raw === null) return true; // Default: boot straight into live TV like DTH
      return raw === "true";
    } catch (_) {
      return true;
    }
  }

  function isLoginDialogVisible() {
    const loginModal = document.querySelector("dialog[open]");
    if (loginModal) return true;
    const bodyText = (document.body && document.body.textContent) || "";
    if (/login with otp|please login/i.test(bodyText)) return true;
    return false;
  }

  function shouldAutoStartPlayback() {
    if (!isAutoPlayEnabled()) return false;
    if (isPlayerPage()) return false;
    if (window.location.pathname !== "/") return false;
    const params = new URLSearchParams(window.location.search);
    if (params.get("browse") === "1" || params.get("grid") === "1") return false;
    if (params.get("search") || params.get("category") || params.get("language")) return false;
    if (isLoginDialogVisible()) return false;
    return true;
  }

  async function maybeAutoStartChannel() {
    if (!shouldAutoStartPlayback()) return false;
    const map = await loadChannels();
    if (!map || !map.list || map.list.length === 0) return false;
    if (!shouldAutoStartPlayback()) return false;
    // Hand over to the full-screen DTH-style TV interface (/static/tv/).
    window.location.replace("/static/tv/index.html");
    return true;
  }

  // On the classic grid (/?browse=1) show a way back to the TV interface.
  function injectTVModeButton() {
    if (document.getElementById("stb-tv-mode-link")) return;
    const a = document.createElement("a");
    a.id = "stb-tv-mode-link";
    a.href = "/static/tv/index.html";
    a.textContent = "\uD83D\uDCFA TV Mode";
    a.setAttribute("style",
      "position:fixed;right:16px;bottom:16px;z-index:9999;padding:12px 20px;border-radius:12px;" +
      "background:#ff6a2b;color:#1a0a02;font-weight:800;font-size:16px;text-decoration:none;" +
      "box-shadow:0 4px 18px rgba(0,0,0,.5)");
    document.body.appendChild(a);
  }

  // --- Side Channel Menu Drawer (DTH style) ---

  function ensureGuideHotspot() {
    if (document.getElementById("stb-guide-hotspot")) return;
    const spot = document.createElement("div");
    spot.id = "stb-guide-hotspot";
    spot.className = "stb-guide-hotspot";
    spot.addEventListener("mouseenter", () => {
      if (state.tvFullscreen && !state.guideOpen) {
        openGuideDrawer();
      }
    });
    spot.addEventListener("click", () => {
      if (state.tvFullscreen) {
        toggleGuideDrawer();
      }
    });
    document.body.appendChild(spot);
  }

  function ensureGuideDrawer() {
    let drawer = document.getElementById("stb-guide-drawer");
    if (drawer) return drawer;

    drawer = document.createElement("aside");
    drawer.id = "stb-guide-drawer";
    drawer.className = "stb-guide-drawer";
    drawer.setAttribute("role", "dialog");
    drawer.setAttribute("aria-label", "Channels menu");
    drawer.setAttribute("aria-hidden", "true");

    const header = document.createElement("div");
    header.className = "stb-guide-header";

    const titleWrap = document.createElement("div");
    const title = document.createElement("span");
    title.className = "stb-guide-title";
    title.textContent = "Channels";
    const count = document.createElement("span");
    count.id = "stb-guide-count";
    count.className = "stb-guide-count";
    titleWrap.appendChild(title);
    titleWrap.appendChild(count);

    const closeBtn = document.createElement("button");
    closeBtn.id = "stb-guide-close";
    closeBtn.type = "button";
    closeBtn.className = "stb-guide-close";
    closeBtn.setAttribute("aria-label", "Close channels menu");
    closeBtn.textContent = "✕";
    closeBtn.addEventListener("click", (e) => {
      e.preventDefault();
      closeGuideDrawer();
    });

    header.appendChild(titleWrap);
    header.appendChild(closeBtn);

    const searchWrap = document.createElement("div");
    searchWrap.className = "stb-guide-search-wrap";
    const searchInput = document.createElement("input");
    searchInput.id = "stb-guide-search";
    searchInput.type = "text";
    searchInput.className = "stb-guide-search";
    searchInput.placeholder = "Search name or channel #";
    searchInput.setAttribute("autocomplete", "off");
    searchInput.addEventListener("input", () => {
      state.guideFilter = searchInput.value || "";
      renderGuideList(state.guideFilter);
    });
    searchInput.addEventListener("keydown", (e) => {
      if (e.key === "ArrowDown") {
        const first = drawer.querySelector(".stb-guide-item");
        if (first) {
          e.preventDefault();
          first.focus();
        }
      } else if (e.key === "Escape") {
        e.preventDefault();
        closeGuideDrawer();
      }
    });
    searchWrap.appendChild(searchInput);

    const list = document.createElement("div");
    list.id = "stb-guide-list";
    list.className = "stb-guide-list";
    list.setAttribute("role", "list");

    const footer = document.createElement("div");
    footer.className = "stb-guide-footer";
    const gridLink = document.createElement("a");
    gridLink.id = "stb-guide-grid-link";
    gridLink.className = "stb-guide-footer-link";
    gridLink.href = "/?browse=1";
    gridLink.textContent = "All Channels Grid";
    footer.appendChild(gridLink);

    drawer.appendChild(header);
    drawer.appendChild(searchWrap);
    drawer.appendChild(list);
    drawer.appendChild(footer);

    // Arrow key navigation within the side channel list
    drawer.addEventListener("keydown", (e) => {
      if (e.key === "ArrowDown" || e.key === "ArrowUp") {
        const items = Array.from(drawer.querySelectorAll(".stb-guide-item"));
        const idx = items.indexOf(document.activeElement);
        if (idx !== -1) {
          e.preventDefault();
          e.stopPropagation();
          const nextIdx =
            e.key === "ArrowDown"
              ? Math.min(items.length - 1, idx + 1)
              : Math.max(0, idx - 1);
          if (items[nextIdx]) {
            items[nextIdx].focus();
          }
        }
      } else if (e.key === "ArrowRight" && document.activeElement !== searchInput) {
        e.preventDefault();
        e.stopPropagation();
        closeGuideDrawer();
      }
    });

    document.body.appendChild(drawer);
    return drawer;
  }

  function renderGuideList(filterText = "") {
    const list = document.getElementById("stb-guide-list");
    const countEl = document.getElementById("stb-guide-count");
    if (!list) return;

    while (list.firstChild) {
      list.removeChild(list.firstChild);
    }

    const map = state.channelMap;
    if (!map || !map.list || map.list.length === 0) {
      const empty = document.createElement("div");
      empty.className = "stb-guide-empty";
      empty.textContent = "Loading channels...";
      list.appendChild(empty);
      if (countEl) countEl.textContent = "";
      return;
    }

    const q = String(filterText || "").trim().toLowerCase();
    const currentId = getCurrentChannelIdFromPage();
    const matches = map.list.filter((ch) => {
      if (!q) return true;
      const name = String(ch.channel_name || "").toLowerCase();
      return (
        name.includes(q) ||
        ch.channelNumberFormatted.includes(q) ||
        String(ch.channelNumber).includes(q)
      );
    });

    if (countEl) countEl.textContent = `(${matches.length})`;

    if (matches.length === 0) {
      const empty = document.createElement("div");
      empty.className = "stb-guide-empty";
      empty.textContent = "No matching channels";
      list.appendChild(empty);
      return;
    }

    const frag = document.createDocumentFragment();
    matches.forEach((ch) => {
      const item = document.createElement("button");
      item.type = "button";
      item.className = "stb-guide-item";
      item.setAttribute("role", "listitem");
      item.setAttribute("data-channel-id", ch.channel_id);
      if (currentId && ch.channel_id === currentId) {
        item.classList.add("stb-current");
        item.setAttribute("aria-current", "true");
      }

      const num = document.createElement("span");
      num.className = "stb-guide-num";
      num.textContent = ch.channelNumberFormatted;

      const logoUrl = resolveLogoUrl(ch);
      const logo = document.createElement("img");
      logo.className = "stb-guide-logo";
      logo.alt = "";
      logo.loading = "lazy";
      if (logoUrl) {
        logo.src = logoUrl;
        logo.onerror = function () {
          logo.style.visibility = "hidden";
        };
      } else {
        logo.style.visibility = "hidden";
      }

      const name = document.createElement("span");
      name.className = "stb-guide-name";
      name.textContent = ch.channel_name || ch.channel_id;

      item.appendChild(num);
      item.appendChild(logo);
      item.appendChild(name);

      if (ch.isHD) {
        const hd = document.createElement("span");
        hd.className = "stb-guide-hd";
        hd.textContent = "HD";
        item.appendChild(hd);
      }

      item.addEventListener("click", (e) => {
        e.preventDefault();
        e.stopPropagation();
        closeGuideDrawer();
        switchToChannel(ch);
      });

      frag.appendChild(item);
    });
    list.appendChild(frag);
  }

  function openGuideDrawer() {
    if (!isPlayerPage()) return false;
    const drawer = ensureGuideDrawer();
    if (!state.channelMap && !state.loadingPromise) {
      loadChannels();
    }
    renderGuideList(state.guideFilter);
    drawer.classList.add("stb-open");
    drawer.setAttribute("aria-hidden", "false");
    state.guideOpen = true;
    clearInfoTimer();

    const target =
      drawer.querySelector(".stb-guide-item.stb-current") ||
      drawer.querySelector(".stb-guide-item");
    if (target) {
      if (typeof target.scrollIntoView === "function") {
        target.scrollIntoView({ block: "center" });
      }
      target.focus({ preventScroll: true });
    }
    return true;
  }

  function closeGuideDrawer() {
    const drawer = document.getElementById("stb-guide-drawer");
    if (drawer) {
      if (drawer.contains(document.activeElement) && document.activeElement instanceof HTMLElement) {
        document.activeElement.blur();
      }
      drawer.classList.remove("stb-open");
      drawer.setAttribute("aria-hidden", "true");
    }
    state.guideOpen = false;
    return true;
  }

  function toggleGuideDrawer() {
    if (state.guideOpen) {
      closeGuideDrawer();
      return false;
    }
    return openGuideDrawer();
  }

  function isGuideDrawerOpen() {
    return state.guideOpen;
  }

  function init() {
    applyChannelListBadges();

    if (isPlayerPage()) {
      const currentId = getCurrentChannelIdFromPage();
      if (currentId) saveLastChannelId(currentId);
      loadChannels();
      ensureTVHotspot();
      ensureGuideHotspot();
      applyTVFullscreen(readTVFullscreenPref());
      injectPlayerInfoButton();
      // Briefly show DTH channel banner on channel load, then auto-hide
      showInfoOverlay(true);
    } else {
      loadChannels();
      // Boot straight into the TV interface on `/` like a real DTH box
      if (window.location.pathname === "/") injectTVModeButton();
      maybeAutoStartChannel();
    }
  }

  // Expose public API for remote.js, epg.js, channels.js, and tests
  window.JioTVSTB = {
    formatChannelNumber,
    buildChannelMap,
    loadChannels,
    getChannelMap: () => state.channelMap,
    getChannelByNumber,
    getChannelById,
    getAdjacentChannel,
    getCurrentChannelId: getCurrentChannelIdFromPage,
    buildPlayUrl,
    switchToChannel,
    channelUp,
    channelDown,
    handleDigit,
    commitNumericInput,
    cancelNumericInput,
    isNumericInputActive,
    showInfoOverlay,
    hideInfoOverlay,
    toggleInfoOverlay,
    isInfoOverlayVisible,
    focusInfoButton,
    setEPGData,
    refreshChannelBadges: applyChannelListBadges,
    toggleTVFullscreen,
    isTVFullscreen,
    openGuideDrawer,
    closeGuideDrawer,
    toggleGuideDrawer,
    isGuideDrawerOpen,
    getLastChannelId,
    saveLastChannelId,
    shouldAutoStartPlayback,
    isPlayerPage,
  };

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();
