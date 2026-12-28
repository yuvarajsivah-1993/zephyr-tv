// remote.js — keyboard & TV-remote navigation.
// TV remotes send arrow keys, Enter, Back, number keys, CH+/CH-, Info, and
// Media Play/Pause. Interactive elements are natively focusable (links,
// buttons, inputs, cards with tabindex=0) and Enter activates them. This file
// adds spatial arrow-key focus movement, an entry point when nothing is
// focused, a Back action on player pages, and Set-Top Box remote shortcuts
// wired through window.JioTVSTB when loaded.
(function () {
  if (window.__remoteNavListenerRegistered) return;
  window.__remoteNavListenerRegistered = true;

  const FOCUSABLE =
    'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), iframe, [tabindex]:not([tabindex="-1"])';

  // Controls that need arrows for their native value/caret behaviour.
  // Text inputs use arrows for spatial remote navigation. Enter still opens
  // native select menus; only controls with essential arrow value/caret use
  // retain native arrows.
  function keepsArrowKeys(el) {
    if (!el) return false;
    if (el.tagName === "TEXTAREA" || el.tagName === "SELECT") return true;
    return el.tagName === "INPUT" && ["number", "range"].includes(el.type);
  }

  // Controls where typing digits or letters should go to the input itself
  // rather than triggering TV remote shortcuts.
  function isEditableElement(el) {
    if (!el) return false;
    if (el.tagName === "INPUT" || el.tagName === "TEXTAREA" || el.tagName === "SELECT") {
      return true;
    }
    return Boolean(el.isContentEditable);
  }

  const KEY_DIRS = {
    ArrowUp: "up",
    ArrowDown: "down",
    ArrowLeft: "left",
    ArrowRight: "right",
  };

  // Legacy Android TV WebView keyCode fallbacks when e.key is missing/"Unidentified"
  function normalizeKey(e) {
    const k = e.key;
    if (k && k !== "Unidentified") return k;
    switch (e.keyCode) {
      case 4:
        return "Back";
      case 13:
      case 23:
        return "Select";
      case 19:
        return "ArrowUp";
      case 20:
        return "ArrowDown";
      case 21:
        return "ArrowLeft";
      case 22:
        return "ArrowRight";
      case 33:
      case 166:
      case 427:
        return "ChannelUp";
      case 34:
      case 167:
      case 428:
        return "ChannelDown";
      case 85:
        return "MediaPlayPause";
      case 126:
        return "MediaPlay";
      case 127:
        return "MediaPause";
      case 165:
        return "Info";
      default:
        if (e.keyCode >= 48 && e.keyCode <= 57) {
          return String(e.keyCode - 48);
        }
        if (e.keyCode >= 96 && e.keyCode <= 105) {
          return String(e.keyCode - 96);
        }
        return k || "";
    }
  }

  function isVisible(el) {
    if (typeof el.checkVisibility === "function") {
      return el.checkVisibility();
    }
    const r = el.getBoundingClientRect();
    return r.width > 0 || r.height > 0;
  }

  // While a dialog is open, navigation stays trapped inside it.
  function getFocusables() {
    const scope = document.querySelector("dialog[open]") || document;
    return Array.from(scope.querySelectorAll(FOCUSABLE)).filter(isVisible);
  }

  function center(el) {
    const r = el.getBoundingClientRect();
    return { x: r.left + r.width / 2, y: r.top + r.height / 2 };
  }

  // Nearest candidate in the pressed direction: it must lie along that
  // axis, and off-axis drift is penalised 3x so a same-row/column neighbour wins.
  // Controls nested inside the focused element (e.g. a card's favorite
  // button) are skipped — they stay reachable via Tab.
  function pickNext(current, dir, candidates) {
    const c = center(current);
    const cur = current.getBoundingClientRect();
    let best = null;
    let bestScore = Infinity;
    for (const el of candidates) {
      if (el === current) continue;
      const b = center(el);
      if (
        b.x >= cur.left &&
        b.x <= cur.right &&
        b.y >= cur.top &&
        b.y <= cur.bottom
      ) {
        continue;
      }
      const dx = b.x - c.x;
      const dy = b.y - c.y;
      let primary;
      let off;
      if (dir === "right") {
        primary = dx;
        off = Math.abs(dy);
      } else if (dir === "left") {
        primary = -dx;
        off = Math.abs(dy);
      } else if (dir === "down") {
        primary = dy;
        off = Math.abs(dx);
      } else {
        primary = -dy;
        off = Math.abs(dx);
      }
      // Stay inside a 45° cone. This keeps toolbar D-pad navigation on
      // its row instead of diving into a card action diagonally below.
      if (primary <= 0 || off > primary) continue;
      const score = primary + off * 3;
      if (score < bestScore) {
        bestScore = score;
        best = el;
      }
    }
    return best;
  }

  function focusElement(el) {
    el.focus({ preventScroll: true });
    if (typeof el.scrollIntoView === "function") {
      el.scrollIntoView({ block: "nearest", inline: "nearest", behavior: "smooth" });
    }
  }

  function togglePlayerMedia(action) {
    const iframe = document.getElementById("playerIframe");
    if (!iframe) return false;

    try {
      const video = iframe.contentDocument && iframe.contentDocument.querySelector("video");
      if (video) {
        if (action === "play") {
          video.play && video.play();
        } else if (action === "pause") {
          video.pause && video.pause();
        } else if (video.paused) {
          video.play && video.play();
        } else {
          video.pause && video.pause();
        }
        return true;
      }
    } catch (_) {
      // Cross-origin iframe fallback below
    }

    try {
      if (iframe.contentWindow && typeof iframe.contentWindow.postMessage === "function") {
        iframe.contentWindow.postMessage({ type: "jiotv-media-command", action }, "*");
        return true;
      }
    } catch (_) {
      // Ignore messaging errors
    }
    return false;
  }

  document.addEventListener("keydown", (e) => {
    if (e.ctrlKey || e.altKey || e.metaKey || e.shiftKey) return;

    const key = normalizeKey(e);
    const active = document.activeElement;
    const stb = window.JioTVSTB;
    const dialogOpen = Boolean(document.querySelector("dialog[open]"));

    const isBackKey =
      key === "Escape" ||
      key === "Backspace" ||
      key === "BrowserBack" ||
      key === "GoBack" ||
      key === "Back";

    if (isBackKey) {
      // Dialogs handle Escape natively; don't fight them.
      if (dialogOpen) return;

      // Cancel numeric channel entry overlay first if active
      if (stb && stb.isNumericInputActive && stb.isNumericInputActive()) {
        if (key === "Backspace" && isEditableElement(active)) return;
        e.preventDefault();
        stb.cancelNumericInput();
        return;
      }

      if (keepsArrowKeys(active)) return;
      if (key === "Backspace" && active !== document.body && active !== document.getElementById("playerIframe")) {
        return;
      }

      // Close STB side channel menu first if open
      if (stb && stb.isGuideDrawerOpen && stb.isGuideDrawerOpen()) {
        e.preventDefault();
        stb.closeGuideDrawer();
        return;
      }

      // Close STB bottom info overlay next on player pages
      if (stb && stb.isInfoOverlayVisible && stb.isInfoOverlayVisible()) {
        e.preventDefault();
        stb.hideInfoOverlay();
        return;
      }

      // Player pages: Back returns to the previous page, like a TV remote.
      if (document.getElementById("playerIframe")) {
        e.preventDefault();
        window.history.back();
      }
      return;
    }

    // Confirm numeric channel entry on OK / Enter / Select
    if (
      (key === "Enter" || key === "Select") &&
      !dialogOpen &&
      stb &&
      stb.isNumericInputActive &&
      stb.isNumericInputActive()
    ) {
      e.preventDefault();
      stb.commitNumericInput();
      return;
    }

    // On player page with nothing interactive focused, OK/Enter/Select opens the side channel menu
    if (
      (key === "Enter" || key === "Select") &&
      !dialogOpen &&
      stb &&
      typeof stb.isPlayerPage === "function" &&
      stb.isPlayerPage() &&
      (!active || active === document.body || active === document.getElementById("playerIframe")) &&
      !(stb.isGuideDrawerOpen && stb.isGuideDrawerOpen())
    ) {
      e.preventDefault();
      stb.openGuideDrawer();
      return;
    }

    // Some TV remotes identify the OK key as Select instead of Enter.
    if (key === "Select" && active instanceof HTMLElement) {
      e.preventDefault();
      active.click();
      return;
    }

    // Ignore Set-Top Box shortcuts while dialogs are open or typing in inputs
    if (!dialogOpen && !isEditableElement(active)) {
      // Numeric channel input (0-9)
      if (/^[0-9]$/.test(key) && stb && typeof stb.handleDigit === "function") {
        e.preventDefault();
        stb.handleDigit(key);
        return;
      }

      // Channel Up / Down hardware remote keys + PageUp/PageDown shortcuts
      const isChannelUp =
        key === "ChannelUp" ||
        key === "CH+" ||
        key === "MediaTrackNext" ||
        key === "PageUp";
      const isChannelDown =
        key === "ChannelDown" ||
        key === "CH-" ||
        key === "MediaTrackPrevious" ||
        key === "PageDown";

      if (isChannelUp && stb && typeof stb.channelUp === "function") {
        e.preventDefault();
        stb.channelUp();
        return;
      }
      if (isChannelDown && stb && typeof stb.channelDown === "function") {
        e.preventDefault();
        stb.channelDown();
        return;
      }

      // Side channel menu drawer toggle (Guide / Menu / ChannelList / 'g' / 'G')
      if (
        (key === "Guide" || key === "TVGuide" || key === "Menu" || key === "ChannelList" || key === "g" || key === "G") &&
        stb &&
        typeof stb.isPlayerPage === "function" &&
        stb.isPlayerPage()
      ) {
        e.preventDefault();
        stb.toggleGuideDrawer();
        return;
      }

      // Channel info overlay toggle (Info / ContextMenu / 'i')
      if (
        (key === "Info" || key === "ContextMenu" || key === "i" || key === "I") &&
        stb &&
        typeof stb.isPlayerPage === "function" &&
        stb.isPlayerPage()
      ) {
        e.preventDefault();
        stb.toggleInfoOverlay();
        return;
      }

      // Full-screen DTH TV mode toggle ('f' / 'F')
      if (
        (key === "f" || key === "F") &&
        stb &&
        typeof stb.toggleTVFullscreen === "function" &&
        stb.isPlayerPage()
      ) {
        e.preventDefault();
        stb.toggleTVFullscreen();
        return;
      }

      // Media Play / Pause buttons
      if (key === "MediaPlayPause" || key === "MediaPlay" || key === "MediaPause" || key === "Pause") {
        const action =
          key === "MediaPlay" ? "play" : key === "MediaPause" || key === "Pause" ? "pause" : "toggle";
        if (togglePlayerMedia(action)) {
          e.preventDefault();
        }
        return;
      }
    }

    const dir = KEY_DIRS[key];
    if (!dir) return;

    if (keepsArrowKeys(active)) return;

    // On player pages, when watching video directly (nothing interactive focused),
    // treat ArrowUp/ArrowDown like DTH CH+/CH- and ArrowLeft/ArrowRight to reveal
    // and focus the bottom channel info overlay Prev/Next buttons.
    const onPlayer =
      Boolean(document.getElementById("playerIframe")) &&
      !dialogOpen &&
      !(stb && stb.isGuideDrawerOpen && stb.isGuideDrawerOpen()) &&
      (!active || active === document.body || active === document.getElementById("playerIframe"));

    if (onPlayer && stb && typeof stb.channelUp === "function") {
      if (dir === "up") {
        e.preventDefault();
        stb.channelUp();
        return;
      }
      if (dir === "down") {
        e.preventDefault();
        stb.channelDown();
        return;
      }
      if (dir === "left" || dir === "right") {
        e.preventDefault();
        stb.focusInfoButton(dir === "left" ? "prev" : "next");
        return;
      }
    }

    const candidates = getFocusables();
    if (candidates.length === 0) return;

    let next = null;
    if (active && active !== document.body && candidates.includes(active)) {
      next = pickNext(active, dir, candidates);
    } else {
      // Nothing focused yet: enter at the first element (last for up/left).
      next =
        dir === "up" || dir === "left"
          ? candidates[candidates.length - 1]
          : candidates[0];
    }
    if (next) {
      e.preventDefault();
      focusElement(next);
    }
  });
})();
