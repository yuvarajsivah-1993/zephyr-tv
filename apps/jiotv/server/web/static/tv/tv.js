/* JioTVz TV screens.
 *
 * The Android side owns the video and the remote: it plays streams with ExoPlayer behind this
 * transparent page and passes every key straight to window.tvKey(name, repeat). Nothing here relies
 * on browser focus or on the TV's keyboard. S.mode says which screen has the remote, and each screen
 * has one key function. tvKey returns false only when Back should close the app.
 */
(function () {
  'use strict';

  var X = window.JioTVzExo || null;          // the Android side; missing in a desktop browser (development)
  var d = document;
  function $(id) { return d.getElementById(id); }
  function el(tag, cls, text) {
    var n = d.createElement(tag);
    if (cls) n.className = cls;
    if (text !== undefined) n.textContent = text;
    return n;
  }
  function txt(n, s) { if (n.textContent !== s) n.textContent = s; }          // no needless redraws
  function show(id, on) { $(id).classList.toggle('hidden', !on); }
  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  function pad3(n) { n = String(n); while (n.length < 3) n = '0' + n; return n; }
  function get(k, def) { try { var v = localStorage.getItem(k); return v === null ? def : v; } catch (e) { return def; } }
  function put(k, v) { try { localStorage.setItem(k, v); } catch (e) { /* storage full or off */ } }
  function del(k) { try { localStorage.removeItem(k); } catch (e) { /* storage off */ } }
  function getJSON(k, def) { try { var v = JSON.parse(get(k, 'null')); return v === null ? def : v; } catch (e) { return def; } }

  var K = { last: 'tv_last_v1', prev: 'tv_prev_v1', fav: 'tv_fav_v1', recent: 'tv_recent_v1', cache: 'tv_channels_v1',
    aspect: 'tv_aspect_v1', plan: 'tv_plan_v1', planDone: 'tv_plan_done_v1', langs: 'tv_langs_v1', voice: 'tv_voice_v1', zap: 'tv_zap_v1', quality: 'tv_quality_v1', bootFav: 'tv_boot_fav_v1', boost: 'tv_vol_stab_v1' };
  var CAT = { 5: 'Entertainment', 6: 'Movies', 7: 'Kids', 8: 'Sports', 9: 'Lifestyle', 10: 'Infotainment', 12: 'News',
    13: 'Music', 15: 'Devotional', 16: 'Business', 17: 'Educational', 18: 'Shopping', 19: 'JioDarshan' };
  var LANG = { 1: 'Hindi', 2: 'Marathi', 3: 'Punjabi', 4: 'Urdu', 5: 'Bengali', 6: 'English', 7: 'Malayalam', 8: 'Tamil',
    9: 'Gujarati', 10: 'Odia', 11: 'Telugu', 12: 'Bhojpuri', 13: 'Kannada', 14: 'Assamese', 15: 'Nepali', 16: 'French', 18: 'Other languages' };

  function fit() { d.documentElement.style.fontSize = Math.max(6, Math.min(window.innerWidth / 80, window.innerHeight / 45)) + 'px'; }
  fit();
  window.addEventListener('resize', fit);

  var S = {
    mode: 'boot',                 // boot | login | watch | guide | sheet | goto
    signedIn: false, map: null, cur: null, prev: null,
    favs: getJSON(K.fav, {}) || {}, recent: getJSON(K.recent, []) || [],
    plan: getJSON(K.plan, {}) || {},      // what Jio really answered: 1 plays, 0 refused
    langs: getJSON(K.langs, []) || [],    // the languages chosen as "My channels"
    voice: getJSON(K.voice, {}) || {},    // the audio language picked for a channel
    voiceSeq: 0,
    zapKey: 'all', zapGenre: 'all',       // the guide list that Up/Down steps through
    aspect: get(K.aspect, 'fit'), quality: get(K.quality, 'auto'),
    seq: 0, playing: false, loadAt: 0, retries: 0, paused: false, audio: [],
    asleep: false, sleepMin: 0, lastBack: 0, lastZap: 0
  };

  /* ------------------------------------------------------------ channels */
  function logoUrl(c) {
    var l = c.logoUrl ? String(c.logoUrl).trim() : '';
    if (!l || /^(https?:)?\/\//.test(l) || l.charAt(0) === '/') return l;
    return '/jtvimage/' + l;
  }
  function buildMap(raw, pinned) {
    var seen = {}, used = {}, list = [], byNum = {}, byId = {};
    raw.forEach(function (c) {
      if (!c || c.channel_id === undefined || c.channel_id === null || seen[c.channel_id]) return;
      seen[c.channel_id] = true;
      var id = String(c.channel_id), name = String(c.channel_name || id), num = 0;
      [pinned[id], pinned[name.toLowerCase()], c.lcn, c.channel_number, c.channelNumber, c.chno].some(function (v) {
        var n = parseInt(v, 10);
        if (n > 0 && n < 10000 && !used[n]) { num = n; used[n] = true; return true; }
        return false;
      });
      list.push({ id: id, name: name, num: num, logo: logoUrl(c), hd: !!c.isHD, plan: !!c.requiresSubscription,
        cat: c.channelCategoryId, lang: c.channelLanguageId });
    });
    var seq = 1;
    list.forEach(function (c) {
      if (!c.num) { while (used[seq]) seq++; c.num = seq; used[seq] = true; }
      c.numStr = pad3(c.num); byNum[c.num] = c; byId[c.id] = c;
    });
    list.sort(function (a, b) { return a.num - b.num; });
    return { list: list, byNum: byNum, byId: byId };
  }
  // Jio marks paid channels, but only its answer is final, so that is remembered per channel.
  function locked(c) { var p = S.plan[c.id]; return p === 0 || (p !== 1 && c.plan); }
  function learnPlan(c, ok) {
    var v = ok ? 1 : 0;
    if (S.plan[c.id] === v || (S.plan[c.id] === undefined && ok && !c.plan)) return;
    S.plan[c.id] = v; put(K.plan, JSON.stringify(S.plan));
  }
  // Asks Jio about each paid channel, slowly and one at a time, so the ones this number has join the lists.
  // By itself it runs once after signing in, asks only what is still unanswered, and so can be interrupted.
  var P = { run: 0, on: false, i: 0, n: 0 };
  function checkPlan(all) {
    var run = ++P.run, bad = 0;
    var todo = S.map.list.filter(function (c) { return all ? c.plan || S.plan[c.id] === 0 : c.plan && S.plan[c.id] === undefined; });
    P.on = true; P.i = 0; P.n = todo.length;
    function end(done) {
      P.on = false;
      if (done) {
        put(K.planDone, '1');
        var mine = S.map.list.filter(function (c) { return c.plan && !locked(c); }).length;
        if (mine) toast(mine + (mine === 1 ? ' paid channel is' : ' paid channels are') + ' in your Jio plan', 4000);
        else if (all) toast('Your Jio plan has no paid channels', 4000);
      } else if (all) toast('Couldn’t finish checking your plan. Try again later.', 4000);
      planRow();
    }
    function next() {
      if (run !== P.run) return;
      if (!S.signedIn) { P.on = false; return; }
      if (S.asleep || d.hidden || S.loadAt) { setTimeout(next, 1500); return; }        // the channel being opened goes first
      if (P.i >= todo.length) { end(true); return; }
      var c = todo[P.i];
      fetch('/api/stream/' + encodeURIComponent(c.id) + '?q=auto').then(function (r) { return r.json(); }).then(function (a) {
        if (run !== P.run) return;
        if (a.checked) { learnPlan(c, a.reason !== 'plan'); bad = 0; } else bad++;
      }, function () { bad++; }).then(function () {
        if (run !== P.run) return;
        if (bad >= 4) { end(false); return; }                                          // Jio or the internet is not answering
        P.i++; planRow();
        setTimeout(next, 500);
      });
    }
    next();
  }
  function planRow() { if (S.mode === 'sheet' && H.menu) paintSheet(); }         // keeps the open menu up to date
  function forgetPlan() { P.run++; P.on = false; S.plan = {}; del(K.plan); del(K.planDone); }
  function inCategory(key, genre) {
    var list = S.map ? S.map.list : [];
    if (key === 'fav') list = list.filter(function (c) { return S.favs[c.id]; });
    else if (key === 'recent') list = S.recent.map(function (id) { return S.map.byId[id]; }).filter(Boolean);
    else if (key === 'find') return search(F.q);
    else if (key === 'plan') list = list.filter(locked);
    else list = list.filter(function (c) {
      return !locked(c) && (key === 'all' || (key === 'mine' ? S.langs.indexOf(c.lang) >= 0 : String(c.lang) === key.slice(1)));
    });
    return genre && genre !== 'all' ? list.filter(function (c) { return String(c.cat) === genre; }) : list;
  }
  // The list Up/Down steps through: the one the channel was picked from. Kept for the next start.
  function follow(key, genre) { S.zapKey = key; S.zapGenre = genre || 'all'; put(K.zap, JSON.stringify([S.zapKey, S.zapGenre])); }
  function followed() {                                // [list, name] that Up/Down really uses for this channel
    var ok = S.zapKey !== 'recent' && S.zapKey !== 'plan', list = ok ? inCategory(S.zapKey, S.zapGenre).filter(function (c) { return !locked(c); }) : [];
    if (list.length < 2 || list.indexOf(S.cur) < 0) return [inCategory('all'), 'All channels'];
    var name = { all: 'All channels', mine: 'My channels', fav: 'Favourites' }[S.zapKey] || LANG[S.zapKey.slice(1)];
    return [list, name + (S.zapGenre !== 'all' ? ', ' + CAT[S.zapGenre] : '')];
  }
  function homeKey() { return S.langs.length ? 'mine' : 'all'; }
  // Names that start with the letters first, then names with a word that does, then the rest.
  function search(q) {
    q = q.trim().toLowerCase();
    if (!q || !S.map) return [];
    var hit = [[], [], []];
    S.map.list.forEach(function (c) {
      var n = c.name.toLowerCase(), i = n.indexOf(q);
      if (i >= 0) hit[i === 0 ? 0 : n.indexOf(' ' + q) >= 0 ? 1 : 2].push(c);
    });
    return hit[0].concat(hit[1], hit[2]);
  }
  function kindOf(ch) {
    var a = [];
    if (LANG[ch.lang]) a.push(LANG[ch.lang]);
    if (CAT[ch.cat]) a.push(CAT[ch.cat]);
    if (ch.hd) a.push('HD');
    if (locked(ch)) a.push('Not in your plan');
    return a.join('  ·  ');
  }
  function toggleFav(ch) {
    if (!ch) return;
    if (S.favs[ch.id]) delete S.favs[ch.id]; else S.favs[ch.id] = true;
    put(K.fav, JSON.stringify(S.favs));
    toast(S.favs[ch.id] ? ch.name + ' added to favourites' : ch.name + ' removed from favourites');
  }
  function setLogo(img, ch) {
    var u = ch && ch.logo || '';
    if (img.getAttribute('data-s') === u) return;
    img.setAttribute('data-s', u);
    img.style.visibility = 'hidden';
    img.onload = function () { img.style.visibility = 'visible'; };
    if (u) img.src = u; else img.removeAttribute('src');
  }

  /* ----------------------------------------------------- programme guide */
  var epg = {}, epgBusy = 0, epgQueue = [];
  function ms(x) { x = Number(x); return x > 0 && x < 1e12 ? x * 1000 : x; }
  // Four requests at a time, newest first, so fast scrolling never floods the TV.
  function pump() {
    while (epgBusy < 4 && epgQueue.length) epgQueue.pop()();
  }
  function getEPG(id) {
    var c = epg[id];
    if (c && Date.now() - c.t < 300000) return c.p;
    var p = new Promise(function (done) {
      epgQueue.push(function () {
        epgBusy++;
        fetch('/epg/' + encodeURIComponent(id) + '/0').then(function (r) { return r.ok ? r.json() : null; })
          .then(function (j) { return j && Array.isArray(j.epg) ? j.epg : []; }, function () { return []; })
          .then(function (list) { epgBusy--; if (!list.length) delete epg[id]; done(list); pump(); });
      });
    });
    epg[id] = { t: Date.now(), p: p };
    pump();
    return p;
  }
  function nowOn(list) {
    var t = Date.now();
    for (var i = 0; i < list.length; i++) {
      var s = ms(list[i].startEpoch), e = ms(list[i].endEpoch);
      if (s <= t && t < e) return { show: list[i], s: s, e: e, part: (t - s) / (e - s), later: list.slice(i + 1, i + 5) };
    }
    return null;
  }
  function hm(t) {
    var x = new Date(ms(t)), h = x.getHours(), m = x.getMinutes();
    return (h % 12 || 12) + ':' + (m < 10 ? '0' : '') + m + (h < 12 ? ' am' : ' pm');
  }

  /* ----------------------------------------------- toast, clock, status */
  var toastT = 0, statusT = 0;
  function toast(msg, dur) {
    $('toast').textContent = msg; show('toast', true);
    clearTimeout(toastT);
    toastT = setTimeout(function () { show('toast', false); }, dur || 2400);
  }
  function clock() { var t = hm(Date.now()); txt($('b-clock'), t); txt($('g-clock'), t); }
  setInterval(clock, 10000);
  clock();
  function status(kind, title, sub) {
    clearTimeout(statusT);
    $('status').className = kind === 'err' ? 'err' : '';
    $('status-title').textContent = title || '';
    $('status-sub').textContent = sub || '';
    if (kind !== 'err') show('status', false);
    if (kind === 'wait') statusT = setTimeout(function () { show('status', true); }, 600);   // no flash on quick changes
  }

  /* ------------------------------------------------------------- playing */
  function abs(u) { return !u || /^https?:\/\//i.test(u) ? u : location.origin + (u.charAt(0) === '/' ? '' : '/') + u; }
  function native(name, a, b) { if (X && typeof X[name] === 'function') { try { b === undefined ? (a === undefined ? X[name]() : X[name](a)) : X[name](a, b); } catch (e) { /* older app */ } } }

  function tune(ch, opts) {
    if (!ch) return;
    opts = opts || {};
    toWatch();
    if (!S.signedIn) { openLogin('Sign in to watch ' + ch.name); return; }
    if (!opts.force && S.cur && S.cur.id === ch.id && S.playing) { showBar(); return; }
    if (S.cur && S.cur.id !== ch.id) { S.prev = S.cur; put(K.prev, S.prev.id); }
    S.cur = ch; put(K.last, ch.id);
    S.playing = false; S.retries = 0; S.paused = false; S.audio = [];
    var seq = ++S.seq;
    status('wait');
    showBar();
    clearTimeout(S.tuneT);
    S.tuneT = setTimeout(function () { load(ch, seq); }, opts.now ? 0 : 350);        // lets you flick past channels
  }
  // First the usual stream, then a fresh copy of it, then the channel's second stream when it has one.
  function load(ch, seq) {
    var tryNo = S.retries;
    S.loadAt = Date.now();
    fetch('/api/stream/' + encodeURIComponent(ch.id) + '?q=' + encodeURIComponent(S.quality) + (tryNo ? '&fresh=1' : ''))
      .then(function (r) { return r.json(); }).then(function (s) {
        if (seq !== S.seq) return;
        if (s.reason === 'plan') { refused(ch); return; }
        if (!s.url) { fail('no stream'); return; }
        S.loadAt = Date.now();
        if (tryNo === 2 && s.hls) native('play', abs(s.hls), '');
        else native('play', abs(s.url), abs(s.license || ''));
      }).catch(function () { if (seq === S.seq) fail('no answer'); });
  }
  function refused(ch) {
    learnPlan(ch, false);
    native('stop');
    S.playing = false; S.loadAt = 0;
    status('err', ch.name + ' isn’t in your Jio plan', 'Press Up or Down for the next channel, or Left for all channels.');
    paintVid();
  }
  function remember(ch) {
    S.recent = [ch.id].concat(S.recent.filter(function (id) { return id !== ch.id; })).slice(0, 15);
    put(K.recent, JSON.stringify(S.recent));
  }
  function fail(why) {
    if (!S.cur || S.asleep) return;
    S.playing = false;
    if (S.retries < 2) {
      S.retries++; S.loadAt = 0;
      status('wait', 'Reconnecting');
      var seq = S.seq;
      setTimeout(function () { if (seq === S.seq) load(S.cur, seq); }, 700);
      return;
    }
    S.loadAt = 0;
    status('err', S.cur.name + ' isn’t playing', 'It may be off air. Try another channel, or check the internet connection. (' + why + ')');
    paintVid();
  }
  setInterval(function () { if (!S.asleep && S.cur && !S.playing && S.loadAt && Date.now() - S.loadAt > 25000) fail('timed out'); }, 4000);

  // Called by the Android side.
  window.onExoPlaying = function () {
    S.playing = true; S.retries = 0; S.loadAt = 0; status(null);
    if (S.cur) { remember(S.cur); learnPlan(S.cur, true); }
    paintVid();
  };
  window.onExoBuffering = function () { if (S.playing) status('wait'); };
  window.onExoError = function (code) { fail('error ' + code); };
  window.onExoTracks = function (list) {
    S.audio = list || [];
    var want = S.cur && S.voice[S.cur.id];
    if (want && S.audio.length > 1 && S.voiceSeq !== S.seq) {           // once per channel start
      S.voiceSeq = S.seq;
      S.audio.some(function (a) { if (a.name === want && !a.on) speak(a); return a.name === want; });
    }
    planRow();
  };
  function speak(a) {
    S.audio.forEach(function (b) { b.on = b === a; });
    native('selectAudio', a.id);
  }
  window.tvResume = function () { if (S.signedIn && S.cur && !S.asleep && S.mode !== 'login') tune(S.cur, { now: true, force: true }); };

  function zap(step) {
    var now = Date.now();
    if (!S.map || now - S.lastZap < 120) return;
    S.lastZap = now;
    var list = followed()[0], at = list.indexOf(S.cur);
    if (!list.length) return;
    if (at < 0) {                                      // a channel outside the list: carry on from its number
      at = list.findIndex(function (c) { return c.num > S.cur.num; });
      if (at < 0) at = list.length;
      if (step > 0) at--;
    }
    tune(list[(at + step + list.length) % list.length]);
  }

  /* ----------------------------------------------------- information bar */
  var B = { on: false, t: 0 };
  function showBar() {
    var ch = S.cur;
    if (!ch) return;
    B.on = true;
    setLogo($('b-logo'), ch);
    $('b-num').textContent = ch.numStr; $('b-name').textContent = ch.name; $('b-meta').textContent = kindOf(ch);
    txt($('b-list'), followed()[1]);
    paintBarShow(null);
    show('bar', true);
    keepBar();
    getEPG(ch.id).then(function (list) { if (S.cur === ch && B.on) paintBarShow(nowOn(list), true); });
  }
  function paintBarShow(n, done) {
    $('b-now').textContent = n ? n.show.showname || '' : done ? S.cur.name : ' ';
    $('b-start').textContent = n ? hm(n.s) : ''; $('b-end').textContent = n ? hm(n.e) : '';
    $('b-fill').style.transform = 'scaleX(' + (n ? n.part : 0) + ')';
    $('b-next').textContent = n && n.later[0] ? 'Next at ' + hm(n.later[0].startEpoch) + ': ' + (n.later[0].showname || '') : done && !n ? 'No programme details for this channel' : '';
  }
  function keepBar() { clearTimeout(B.t); B.t = setTimeout(hideBar, 5000); }
  function hideBar() { clearTimeout(B.t); B.on = false; show('bar', false); }
  function toWatch() {
    if (S.mode === 'login') return;
    showGuide(false); show('sheet', false); show('goto', false);
    S.mode = 'watch';
  }
  function watchKey(key, rep) {
    if (E.buf && key === 'Enter') { entryGo(); return; }
    if (!S.cur && key !== 'ContextMenu') { openGuide(); return; }
    switch (key) {
      case 'ArrowUp': case 'ChannelUp': zap(1); break;
      case 'ArrowDown': case 'ChannelDown': zap(-1); break;
      case 'ArrowLeft': case 'Guide': openGuide(); break;
      case 'ArrowRight': case 'ContextMenu': if (!rep) openSettings(); break;
      case 'Enter': case 'Info': if (!rep) { if (B.on) hideBar(); else showBar(); } break;
      case 'MediaPlayPause': case 'MediaPlay': case 'MediaPause':
        S.paused = key === 'MediaPause' || (key === 'MediaPlayPause' && !S.paused);
        native('setPaused', S.paused); toast(S.paused ? 'Paused' : 'Playing'); break;
    }
  }

  /* --------------------------------------------------------------- guide */
  // Zones: rail (lists) or pad (find letters) | chips (genres) above rows (channels) | acts (Watch, favourite).
  var G = { zone: 'rows', cats: [], ci: 0, key: 'all', genre: 'all', chips: [], gi: 0, items: [], ri: 0, ai: 0, pool: [], rowH: 0, listT: 0, epgT: 0 };
  var F = { q: '', i: 0, keys: 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789'.split('').concat(['Space', '⌫', 'Clear']) };
  function showGuide(on) {
    show('guide', on);
    if (!on) { native('setWindow', '0,0,1,1'); return; }
    var r = $('vid').getBoundingClientRect(), w = window.innerWidth, h = window.innerHeight;
    native('setWindow', [r.left / w, r.top / h, r.width / w, r.height / h].map(function (v) { return v.toFixed(4); }).join(','));
    paintVid();
  }
  function paintVid() {
    if (S.mode !== 'guide') return;
    $('guide').classList.toggle('novid', !S.playing);
    setLogo($('v-logo'), S.cur);
    txt($('v-cap'), !S.cur ? 'Sign in to start watching' : (S.playing ? 'Playing ' : S.loadAt ? 'Loading ' : 'Not playing: ') + S.cur.name);
  }
  function openGuide() {
    if (!S.map) return;
    hideBar(); toWatch(); entryHide();
    S.mode = 'guide';
    showGuide(true);
    buildRail();
    var key = S.zapKey, genre = S.zapGenre;
    if (!G.cats.some(function (c) { return c.k === key; }) || (S.cur && inCategory(key, genre).indexOf(S.cur) < 0)) {
      genre = 'all'; key = homeKey();
      if (S.cur && inCategory(key).indexOf(S.cur) < 0 && !locked(S.cur)) key = 'all';
    }
    G.ci = 0;
    G.cats.forEach(function (c, i) { if (c.k === key) G.ci = i; });
    G.zone = 'rows'; G.key = key; G.genre = genre;
    buildChips();
    G.items = inCategory(key, G.genre);
    G.ri = Math.max(0, G.items.indexOf(S.cur));
    if (!G.pool.length) buildRows();
    paintRail(); paintRows();
  }
  function ranked(o) { return Object.keys(o).sort(function (a, b) { return o[b] - o[a]; }); }
  function buildRail() {
    var count = {}, shut = 0, box = $('rail-in');
    S.map.list.forEach(function (c) { if (locked(c)) shut++; else if (LANG[c.lang]) count[c.lang] = (count[c.lang] || 0) + 1; });
    box.textContent = '';
    G.cats = [];
    function add(k, t) { var c = { k: k, t: t, el: el('div', 'rl', t) }; box.appendChild(c.el); G.cats.push(c); }
    add('find', 'Find a channel');
    if (S.langs.length) add('mine', 'My channels');
    add('all', 'All channels'); add('fav', 'Favourites');
    if (S.recent.length) add('recent', 'Recent');
    box.appendChild(el('div', 'rl-h', 'Languages'));
    ranked(count).sort(function (a, b) { return (S.langs.indexOf(+b) >= 0) - (S.langs.indexOf(+a) >= 0); }).forEach(function (l) { add('l' + l, LANG[l]); });
    if (shut) { box.appendChild(el('div', 'rl-h', 'More')); add('plan', 'Not in your plan'); }
  }
  function paintRail() {
    var pad = G.key === 'find' && G.zone !== 'rail';
    show('rail', !pad); show('find', pad);
    if (pad) { paintPad(); return; }
    G.cats.forEach(function (c, i) { c.el.className = 'rl' + (i === G.ci ? (G.zone === 'rail' ? ' f' : ' on') : ''); });
    var e = G.cats[G.ci].el, view = $('rail').clientHeight, all = $('rail-in').offsetHeight;
    var y = clamp(e.offsetTop + e.offsetHeight / 2 - view / 2, 0, Math.max(0, all - view));
    $('rail-in').style.transform = 'translateY(' + -Math.round(y) + 'px)';
  }
  function paintPad() {
    var box = $('f-pad');
    if (!box.children.length) F.keys.forEach(function (k) { box.appendChild(el('div', '', k)); });
    F.keys.forEach(function (k, i) { box.children[i].className = 'fk' + (k.length > 1 ? ' w' : '') + (G.zone === 'pad' && i === F.i ? ' f' : ''); });
    txt($('f-q'), F.q || 'Channel name'); $('f-q').className = F.q ? '' : 'ph';
  }
  function padKey(key, rep) {
    var row = Math.floor(F.i / 5), col = F.i % 5, last = F.keys.length - 1;
    if (key === 'ArrowLeft') { if (col) F.i--; else { G.zone = 'rail'; } }
    else if (key === 'ArrowRight') { if (col < 4 && F.i < last) F.i++; else if (G.items.length) { G.zone = 'rows'; paintRows(); } }
    else if (key === 'ArrowUp') { if (row) F.i -= 5; }
    else if (key === 'ArrowDown') { if (F.i + 5 <= last) F.i += 5; else if (row < Math.floor(last / 5)) F.i = last; }
    else if (key === 'Enter' && !rep) {
      var k = F.keys[F.i];
      F.q = k === 'Clear' ? '' : k === '⌫' ? F.q.slice(0, -1) : F.q.length < 14 ? F.q + (k === 'Space' ? (F.q ? ' ' : '') : k) : F.q;
      G.items = inCategory('find'); G.ri = 0;
      paintRows();
    }
    paintRail();
  }
  // Genres inside the chosen list, so "Tamil" can become "Tamil movies".
  function buildChips() {
    var count = {}, box = $('chips-in');
    if (G.key !== 'find') inCategory(G.key).forEach(function (c) { if (CAT[c.cat]) count[c.cat] = (count[c.cat] || 0) + 1; });
    var keys = ranked(count);
    G.chips = keys.length > 1 ? ['all'].concat(keys) : [];
    if (G.chips.indexOf(G.genre) < 0) G.genre = 'all';
    G.gi = Math.max(0, G.chips.indexOf(G.genre));
    box.textContent = '';
    G.chips.forEach(function (k) { box.appendChild(el('div', 'chip', k === 'all' ? 'Everything' : CAT[k])); });
  }
  function paintChips() {
    var box = $('chips-in'), kids = box.children, i;
    for (i = 0; i < kids.length; i++) kids[i].className = 'chip' + (i === G.gi ? (G.zone === 'chips' ? ' f' : ' on') : '');
    var c = kids[G.gi], view = $('chips').clientWidth;
    box.style.transform = c ? 'translateX(' + -Math.round(clamp(c.offsetLeft + c.offsetWidth / 2 - view / 2, 0, Math.max(0, box.scrollWidth - view))) + 'px)' : '';
  }
  function pickChip(i) {
    G.gi = clamp(i, 0, G.chips.length - 1);
    paintChips();
    clearTimeout(G.listT);
    G.listT = setTimeout(applyChip, 140);
  }
  function applyChip() {
    clearTimeout(G.listT);
    if (G.zone !== 'chips' || G.genre === G.chips[G.gi]) return;
    G.genre = G.chips[G.gi]; G.items = inCategory(G.key, G.genre); G.ri = 0;
    paintRows();
  }
  function buildRows() {
    var box = $('rows'), n = 8;
    G.rowH = Math.floor(box.clientHeight / n);
    for (var i = 0; i < n; i++) {
      var r = el('div', 'row'), lg = el('div', 'logo'), m = el('div', 'r-main'), pr = el('div', 'r-prog');
      r.style.top = i * G.rowH + 'px'; r.style.height = G.rowH - 4 + 'px';
      r._num = el('div', 'r-num'); r._img = el('img'); r._name = el('div', 'r-name'); r._now = el('div', 'r-now'); r._tag = el('div', 'r-tag');
      r._prog = pr; r._fill = el('div'); pr.appendChild(r._fill);
      lg.appendChild(r._img); m.appendChild(r._name); m.appendChild(r._now);
      [r._num, lg, m, r._tag, pr].forEach(function (x) { r.appendChild(x); });
      box.appendChild(r); G.pool.push(r);
    }
  }
  function paintShow(r) {
    var c = r._ch, t = Date.now(), on = c.showEnd > t;
    txt(r._now, on ? c.showNow : '');
    r._prog.style.visibility = on ? 'visible' : 'hidden';
    if (on) r._fill.style.transform = 'scaleX(' + ((t - c.showStart) / (c.showEnd - c.showStart)).toFixed(3) + ')';
  }
  function keepShow(c, n) { c.showNow = n ? n.show.showname || '' : ''; c.showStart = n ? n.s : 0; c.showEnd = n ? n.e : 0; }
  function paintRows() {
    var n = G.items.length, none = !n;
    txt($('g-title'), G.cats[G.ci].t);
    txt($('g-count'), n ? n + (n === 1 ? ' channel' : ' channels') : '');
    paintChips();
    show('rows', !none); show('g-empty', none); show('detail', !none);
    if (none) {
      txt($('g-empty'), G.key === 'fav' ? 'No favourites yet.\nPick a channel, press Right, then Add favourite.'
        : G.key === 'find' ? (F.q.trim() ? 'No channel called “' + F.q.trim() + '”.' : 'Pick letters to find a channel by name.') : 'No channels here.');
      return;
    }
    G.ri = clamp(G.ri, 0, n - 1);
    var from = clamp(G.ri - 3, 0, Math.max(0, n - G.pool.length));
    G.pool.forEach(function (r, i) {
      var c = G.items[from + i], cls;
      r.style.display = c ? '' : 'none';
      cls = 'row' + (c === S.cur ? ' cur' : '') + (from + i === G.ri ? (G.zone === 'rows' ? ' f' : G.zone === 'acts' ? ' sel' : '') : '');
      if (r.className !== cls) r.className = cls;
      r._ch = c;
      if (!c) return;
      txt(r._num, c.numStr); txt(r._name, c.name);
      setLogo(r._img, c); paintShow(r);
      var tag = locked(c) && G.key !== 'plan' ? 'Not in plan' : S.favs[c.id] ? '★' : '';
      txt(r._tag, tag); r._tag.className = tag === '★' ? 'r-tag st' : 'r-tag';
    });
    paintDetail(null);
    clearTimeout(G.epgT);
    G.epgT = setTimeout(fillEPG, 200);
  }
  function fillEPG() {
    if (S.mode !== 'guide') return;
    var pick = G.items[G.ri];
    G.pool.forEach(function (r) {
      var c = r._ch;
      if (!c || c === pick) return;
      getEPG(c.id).then(function (list) { keepShow(c, nowOn(list)); if (r._ch === c) paintShow(r); });
    });
    if (!pick) return;
    getEPG(pick.id).then(function (list) {             // asked last, so it is fetched first
      var n = nowOn(list);
      keepShow(pick, n);
      if (S.mode !== 'guide' || G.items[G.ri] !== pick) return;
      G.pool.forEach(function (r) { if (r._ch === pick) paintShow(r); });
      paintDetail(n, true);
    });
  }
  function paintDetail(n, done) {
    var c = G.items[G.ri], box = $('d-next');
    setLogo($('d-logo'), c);
    txt($('d-name'), c.name); txt($('d-meta'), kindOf(c));
    txt($('d-now'), n ? n.show.showname || '' : done ? 'No programme details' : c.showEnd > Date.now() ? c.showNow : ' ');
    txt($('d-time'), n ? hm(n.s) + ' to ' + hm(n.e) + '  ·  ' + Math.max(1, Math.round((n.e - Date.now()) / 60000)) + ' min left' : ' ');
    $('d-fill').style.transform = 'scaleX(' + (n ? n.part : 0) + ')';
    txt($('d-desc'), n ? n.show.description || '' : '');
    if (box.firstChild) box.textContent = '';
    if (n) n.later.slice(0, 2).forEach(function (s) {
      var r = el('div', 'nx');
      r.appendChild(el('b', '', hm(s.startEpoch))); r.appendChild(el('span', '', s.showname || ''));
      box.appendChild(r);
    });
    paintActs();
  }
  function paintActs() {
    var c = G.items[G.ri], box = $('d-acts');
    if (!box.children.length) { box.appendChild(el('div')); box.appendChild(el('div')); }
    ['Watch', S.favs[c.id] ? 'Remove favourite' : 'Add favourite'].forEach(function (t, i) {
      txt(box.children[i], t); box.children[i].className = 'pill' + (G.zone === 'acts' && G.ai === i ? ' f' : '');
    });
  }
  function pickCat(i) {
    G.ci = clamp(i, 0, G.cats.length - 1);
    paintRail();
    clearTimeout(G.listT);
    G.listT = setTimeout(applyCat, 140);               // the list follows once the highlight settles
  }
  function applyCat() {
    clearTimeout(G.listT);
    if (G.key === G.cats[G.ci].k) return;
    G.key = G.cats[G.ci].k; G.genre = 'all'; G.ri = 0;
    buildChips();
    G.items = inCategory(G.key);
    paintRows();
  }
  function watchPicked() {
    var ch = G.items[G.ri], find = G.key === 'find';
    follow(find ? homeKey() : G.key, find ? 'all' : G.genre);
    tune(ch, { now: true });
  }
  function guideKey(key, rep) {
    var n = G.items.length;
    if (key === 'Guide' || key === 'ContextMenu') { closeGuide(); return; }
    if (G.zone === 'pad') { padKey(key, rep); return; }
    if (G.zone === 'rail') {
      if (key === 'ArrowUp') pickCat(G.ci - 1);
      else if (key === 'ArrowDown') pickCat(G.ci + 1);
      else if (key === 'ArrowRight' || (key === 'Enter' && !rep)) {
        applyCat();
        if (G.key === 'find') { G.zone = 'pad'; paintRail(); } else if (n || G.items.length) { G.zone = 'rows'; paintRail(); paintRows(); }
      }
      return;
    }
    if (G.zone === 'chips') {
      if (key === 'ArrowLeft') { if (G.gi) pickChip(G.gi - 1); else { G.zone = 'rail'; paintRail(); paintChips(); } }
      else if (key === 'ArrowRight') pickChip(G.gi + 1);
      else if (key === 'ArrowDown' || (key === 'Enter' && !rep)) { applyChip(); G.zone = 'rows'; paintRows(); }
      return;
    }
    if (G.zone === 'acts') {
      if (key === 'ArrowLeft') { if (G.ai) { G.ai = 0; paintActs(); } else { G.zone = 'rows'; paintRows(); } }
      else if (key === 'ArrowRight') { G.ai = 1; paintActs(); }
      else if (key === 'ArrowUp' || key === 'ArrowDown') { G.zone = 'rows'; guideKey(key, rep); }
      else if (key === 'Enter' && !rep) {
        if (!G.ai) { watchPicked(); return; }
        toggleFav(G.items[G.ri]);
        if (G.key === 'fav') { G.items = inCategory('fav', G.genre); G.zone = G.items.length ? 'rows' : 'rail'; paintRail(); }
        paintRows();
      }
      return;
    }
    switch (key) {
      case 'ArrowUp': if (G.ri > 0) G.ri--; else if (G.chips.length && !rep) G.zone = 'chips'; paintRows(); break;
      case 'ArrowDown': if (G.ri < n - 1) G.ri++; else if (!rep) G.ri = 0; paintRows(); break;
      case 'ChannelUp': G.ri -= 8; paintRows(); break;
      case 'ChannelDown': G.ri += 8; paintRows(); break;
      case 'ArrowLeft': G.zone = G.key === 'find' ? 'pad' : 'rail'; paintRail(); paintRows(); break;
      case 'ArrowRight': G.zone = 'acts'; G.ai = 0; paintRows(); break;
      case 'Enter': if (!rep) watchPicked(); break;
    }
  }
  function closeGuide() {
    clearTimeout(G.listT); clearTimeout(G.epgT);
    toWatch();
    if (!S.cur) openLogin();                           // looking around without signing in
  }

  /* --------------------------------------------------------------- sheet */
  var H = { items: [], i: 0, build: null };
  // build() returns the rows, so a changed value or a finished action repaints from the truth.
  function openSheet(title, text, build, at) {
    hideBar(); showGuide(false); show('goto', false);
    S.mode = 'sheet'; H.menu = false;
    $('s-title').textContent = title; $('s-text').textContent = text || '';
    H.build = build; H.i = at || 0;
    paintSheet(); show('sheet', true);
  }
  function paintSheet() {
    H.items = H.build();
    var box = $('s-rows');
    box.textContent = '';
    H.items.forEach(function (it, i) {
      var r = el('div', 'sr' + (it.sep ? ' sep' : '') + (i === H.i ? ' f' : ''));
      r.appendChild(el('span', '', it.t));
      if (it.v !== undefined) r.appendChild(el('em', '', (it.step && i === H.i ? '‹  ' : '') + (typeof it.v === 'function' ? it.v() : it.v) + (it.step && i === H.i ? '  ›' : '')));
      box.appendChild(r);
    });
    var f = box.children[H.i], over = box.scrollHeight - $('s-view').clientHeight;      // a long list follows the highlight
    box.style.transform = f && over > 0 ? 'translateY(' + -clamp(f.offsetTop + f.offsetHeight / 2 - $('s-view').clientHeight / 2, 0, over) + 'px)' : '';
  }
  function sheetKey(key, rep) {
    var n = H.items.length, it = H.items[H.i];
    if (key === 'ArrowUp') H.i = (H.i + n - 1) % n;
    else if (key === 'ArrowDown') H.i = (H.i + 1) % n;
    else if (key === 'ArrowLeft' && it.step) it.step(-1);
    else if (key === 'ArrowRight' && it.step) it.step(1);
    else if (key === 'Enter' && !rep) { if (it.step) it.step(1); else { it.go(); if (S.mode !== 'sheet') return; } }
    else return;
    paintSheet();
  }
  function choice(t, vals, names, cur, set) {
    return { t: t, v: function () { return names[Math.max(0, vals.indexOf(cur()))]; },
      step: function (dir) { set(vals[(Math.max(0, vals.indexOf(cur())) + dir + vals.length) % vals.length]); } };
  }
  // Right: everything in one place. First what belongs to this channel, then picture and sound, then the app.
  function openSettings(at) {
    var quality = S.quality;
    openSheet('Menu', '', function () {
      var ch = S.cur, rows = [], first;
      function add(list) { list[0].sep = rows.length > 0; rows = rows.concat(list); }
      if (ch) {
        first = [{ t: S.favs[ch.id] ? 'Remove from favourites' : 'Add to favourites', v: S.favs[ch.id] ? '★' : '', go: function () { toggleFav(ch); } }];
        if (S.prev && S.prev !== ch) first.push({ t: 'Previous channel', v: S.prev.name, go: function () { tune(S.prev, { now: true }); } });
        if (S.audio.length > 1) first.push(choice('Audio language', S.audio, S.audio.map(function (a) { return a.name; }),
          function () { return S.audio.filter(function (a) { return a.on; })[0]; },
          function (a) { S.voice[ch.id] = a.name; put(K.voice, JSON.stringify(S.voice)); S.voiceSeq = S.seq; speak(a); }));
        first.push({ t: 'Go to channel number', go: openGoto });
        add(first);
      }
      add([
        choice('Picture size', ['fit', 'zoom', 'stretch'], ['Original', 'Zoom', 'Stretch'], function () { return S.aspect; },
          function (v) { S.aspect = v; put(K.aspect, v); native('setResizeMode', v); }),
        choice('Video quality', ['auto', 'high', 'medium', 'low'], ['Automatic', 'High', 'Medium', 'Low'], function () { return S.quality; },
          function (v) { S.quality = v; put(K.quality, v); }),
        choice('Louder sound', ['off', 'on'], ['Off', 'On'], function () { return get(K.boost, 'off'); },
          function (v) { put(K.boost, v); native('setVolumeStabilizer', v === 'on'); }),
        choice('Sleep timer', [0, 30, 60, 90, 120], ['Off', '30 minutes', '1 hour', '1½ hours', '2 hours'], function () { return S.sleepMin; }, setSleep)
      ].filter(Boolean));
      add([
        { t: 'My languages', v: S.langs.length ? S.langs.map(function (l) { return LANG[l]; }).slice(0, 2).join(', ') + (S.langs.length > 2 ? ' +' + (S.langs.length - 2) : '') : 'All',
          go: function () { var f = H.leave, i = H.i; openLangs(function () { if (f) f(); openSettings(i); }); } },
        choice('Start with', ['off', 'on'], ['Last channel', 'Favourites'], function () { return get(K.bootFav, 'off'); }, function (v) { put(K.bootFav, v); }),
        { t: 'Check my plan', v: P.on ? P.i + ' of ' + P.n : '', go: function () {
          if (!S.signedIn) { toast('Sign in first'); return; }
          if (!P.on) checkPlan(true);
        } },
        { t: 'Refresh channel list', go: function () { del(K.cache); toWatch(); boot(); } },
        S.signedIn ? { t: 'Sign out', go: askSignOut } : { t: 'Sign in', go: function () { toWatch(); openLogin(); } }
      ]);
      return rows;
    }, at);
    H.menu = true;
    H.leave = function () { if (S.quality !== quality && S.cur) tune(S.cur, { now: true, force: true }); };
  }
  // The languages picked here become "My channels", the list the guide opens on and Up/Down steps through.
  function openLangs(then) {
    put(K.langs, JSON.stringify(S.langs));             // asked once, whatever is chosen
    var count = {};
    S.map.list.forEach(function (c) { if (LANG[c.lang] && !locked(c)) count[c.lang] = (count[c.lang] || 0) + 1; });
    var all = Object.keys(count).map(Number).sort(function (a, b) { return count[b] - count[a]; });
    openSheet('Your languages', 'Press OK on each language you watch, then Back. They become My channels.', function () {
      return all.map(function (l) {
        return { t: LANG[l], v: S.langs.indexOf(l) >= 0 ? '✓' : count[l] + '', go: function () {
          var i = S.langs.indexOf(l);
          if (i >= 0) S.langs.splice(i, 1); else S.langs.push(l);
          put(K.langs, JSON.stringify(S.langs));
          follow(homeKey());
        } };
      });
    });
    H.leave = then || null;
  }
  function askSignOut() {
    openSheet('Sign out?', 'You’ll need your Jio number and a new OTP to watch again. Favourites stay on this TV.', function () {
      return [{ t: 'Stay signed in', go: function () { openSettings(); } }, { t: 'Sign out', go: function () {
        native('stop'); S.seq++; S.cur = null; S.playing = false; S.loadAt = 0; status(null);
        fetch('/logout', { redirect: 'manual' }).catch(function () { /* checked next */ }).then(function () { return signedIn(); }).then(function (still) {
          S.signedIn = still; toWatch();
          if (still) { toast('Couldn’t sign out. Try again.'); openSettings(); } else openLogin();
        });
      } }];
    });
  }
  function closeSheet() { var f = H.leave; H.leave = null; toWatch(); if (f) f(); }
  function setSleep(min) {
    S.sleepMin = min; clearTimeout(S.sleepT);
    if (min) S.sleepT = setTimeout(function () {
      S.asleep = true; S.sleepMin = 0; S.seq++; S.playing = false; S.loadAt = 0;
      hideBar(); entryHide(); toWatch();
      native('stop'); native('setAwake', false);
      status('err', 'Sleep timer finished', 'Press any button to keep watching.');
    }, min * 60000);
  }
  function wake() { S.asleep = false; native('setAwake', true); status(null); if (S.cur) tune(S.cur, { now: true, force: true }); }

  /* ------------------------------------------------------ channel number */
  var E = { buf: '', t: 0 };                           // typed on a remote with number keys
  function entryHide() { clearTimeout(E.t); E.buf = ''; show('entry', false); }
  function entryDigit(k) {
    if (!S.map) return;
    E.buf = E.buf.length >= 4 ? k : E.buf + k;
    var ch = S.map.byNum[parseInt(E.buf, 10)];
    $('e-digits').textContent = E.buf; $('e-preview').textContent = ch ? ch.name : '';
    show('entry', true);
    clearTimeout(E.t); E.t = setTimeout(entryGo, 1600);
  }
  function entryGo() {
    var n = E.buf, ch = S.map.byNum[parseInt(n, 10)];
    entryHide();
    if (ch) tune(ch, { now: true }); else toast('No channel ' + n);
  }

  var DIG = ['1', '2', '3', '4', '5', '6', '7', '8', '9', '⌫', '0', 'OK'];
  function drawPad(box, keys, at) {
    if (box.children.length !== keys.length) { box.textContent = ''; keys.forEach(function () { box.appendChild(el('div')); }); }
    keys.forEach(function (k, i) { var n = box.children[i]; n.textContent = k; n.className = 'pk' + (/^\d$/.test(k) ? '' : ' w') + (i === at ? ' f' : ''); });
  }
  // Moves inside a 3 x 4 keypad; -1 means the key would leave it.
  function padMove(at, key) {
    var r = Math.floor(at / 3), c = at % 3;
    if (key === 'ArrowUp') r--; else if (key === 'ArrowDown') r++; else if (key === 'ArrowLeft') c--; else if (key === 'ArrowRight') c++;
    return r < 0 || r > 3 || c < 0 || c > 2 ? -1 : r * 3 + c;
  }
  var N = { buf: '', i: 0 };
  function openGoto() { hideBar(); toWatch(); S.mode = 'goto'; N.buf = ''; N.i = 0; paintGoto(); show('goto', true); }
  function paintGoto() {
    var ch = S.map.byNum[parseInt(N.buf, 10)];
    $('n-digits').textContent = N.buf; $('n-preview').textContent = ch ? ch.name : N.buf ? 'No channel with this number' : 'Enter a channel number';
    drawPad($('n-pad'), DIG, N.i);
  }
  function gotoKey(key, rep) {
    var k = /^\d$/.test(key) ? key : key === 'Enter' && !rep ? DIG[N.i] : '';
    if (k === '⌫') N.buf = N.buf.slice(0, -1);
    else if (k === 'OK') { var ch = S.map.byNum[parseInt(N.buf, 10)]; if (ch) { follow(homeKey()); tune(ch, { now: true }); return; } }
    else if (k) { if (N.buf.length < 4) N.buf += k; }
    else { var m = padMove(N.i, key); if (m >= 0) N.i = m; }
    paintGoto();
  }

  /* ------------------------------------------------------------- sign in */
  var J = { step: 'num', num: '', otp: '', zone: 'pad', pi: 0, ai: 0, busy: false, acts: [], again: 0, tick: 0 };
  var JPAD = ['1', '2', '3', '4', '5', '6', '7', '8', '9', 'Clear', '0', '⌫'];
  function openLogin(why) {
    hideBar(); toWatch(); status(null);
    S.mode = 'login';
    show('login', true); show('splash', false);
    J.why = why || '';
    loginStep('num');
  }
  function loginStep(step, note) {
    J.step = step; J.otp = ''; J.zone = 'pad'; J.pi = 0; J.ai = 0;
    clearInterval(J.tick);
    if (step === 'otp') J.tick = setInterval(function () { if (S.mode === 'login') paintLogin(); }, 1000);
    loginMsg(note || '', !!note);
    paintLogin();
  }
  function loginMsg(t, ok) { $('lg-msg').textContent = t; $('lg-msg').className = ok ? 'ok' : ''; }
  function paintLogin() {
    var otp = J.step === 'otp', wait = Math.ceil((J.again - Date.now()) / 1000), f = $('lg-field'), i;
    $('lg-title').textContent = otp ? 'Enter the 6-digit code' : 'Sign in with your Jio number';
    $('lg-sub').textContent = otp ? 'Jio sent it by SMS to +91 ' + J.num.slice(0, 5) + ' ' + J.num.slice(5) + '.'
      : J.why || 'Jio will send a one-time code by SMS. Use the arrows and OK to type.';
    f.textContent = '';
    if (otp) for (i = 0; i < 6; i++) f.appendChild(el('div', 'fd-otp' + (i === J.otp.length ? ' at' : ''), J.otp.charAt(i)));
    else {
      var box = el('div', 'fd-num');
      box.appendChild(el('i', '', '+91')); box.appendChild(d.createTextNode(J.num)); box.appendChild(el('u', '', '0000000000'.slice(J.num.length)));
      f.appendChild(box);
    }
    J.acts = otp ? [{ t: J.busy ? 'Checking' : 'Sign in', go: verify },
      { t: wait > 0 ? 'Resend in ' + wait + 's' : 'Resend code', off: wait > 0, go: sendOTP }, { t: 'Change number', go: function () { loginStep('num'); } }]
      : [{ t: J.busy ? 'Sending' : 'Send OTP', go: sendOTP }, { t: 'Look around first', go: lookAround }];
    var a = $('lg-acts');
    a.textContent = '';
    J.acts.forEach(function (it, n) { a.appendChild(el('div', 'pill' + (it.off ? ' off' : '') + (J.zone === 'acts' && J.ai === n ? ' f' : ''), it.t)); });
    drawPad($('lg-pad'), JPAD, J.zone === 'pad' ? J.pi : -1);
  }
  function loginDigit(k) {
    var otp = J.step === 'otp', max = otp ? 6 : 10, v = otp ? J.otp : J.num;
    if (J.busy) return;
    if (k === 'Clear') v = ''; else if (k === '⌫') v = v.slice(0, -1); else if (v.length < max) v += k;
    if (otp) J.otp = v; else J.num = v;
    loginMsg('');
    if (v.length === max && /^\d$/.test(k)) { J.zone = 'acts'; J.ai = 0; }                  // done typing: straight to the button
    paintLogin();
    if (otp && v.length === 6 && /^\d$/.test(k)) verify();
  }
  function loginKey(key, rep) {
    if (/^\d$/.test(key)) { loginDigit(key); return; }
    if (key === 'Backspace') { loginDigit('⌫'); return; }
    if (J.zone === 'pad') {
      if (key === 'Enter') { if (!rep) loginDigit(JPAD[J.pi]); return; }
      var m = padMove(J.pi, key);
      if (m >= 0) J.pi = m; else if (key === 'ArrowLeft') { J.zone = 'acts'; J.ai = 0; }
    } else if (key === 'ArrowRight') { if (J.ai < J.acts.length - 1) J.ai++; else J.zone = 'pad'; }
    else if (key === 'ArrowLeft') J.ai = Math.max(0, J.ai - 1);
    else if (key === 'ArrowUp') J.zone = 'pad';
    else if (key === 'Enter') { if (!rep && !J.busy && !J.acts[J.ai].off) J.acts[J.ai].go(); return; }
    paintLogin();
  }
  function post(url, body) {
    return fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
      .then(function (r) { return r.json().catch(function () { return {}; }).then(function (j) { return { ok: r.ok, j: j || {} }; }); });
  }
  function reason(res) {
    var t = String(res.j.message || res.j.error || ''), code = (t.match(/status code: (\d+)/) || [])[1];
    if (/x509|certificate|tls:/i.test(t)) return 'Couldn’t make a secure connection to Jio. Check the date and time on this TV.';
    if (/timeout|dial|lookup|no route|network/i.test(t)) return 'Couldn’t reach Jio. Check this TV’s internet connection.';
    return code ? ' (Jio answered ' + code + ')' : '';
  }
  function sendOTP() {
    if (J.busy) return;
    if (J.num.length !== 10) { loginMsg('Enter all 10 digits of your Jio number.'); J.zone = 'pad'; paintLogin(); return; }
    J.busy = true; loginMsg('Asking Jio to send the code', true); paintLogin();
    post('/login/sendOTP', { number: '+91' + J.num }).then(function (res) {
      J.busy = false;
      if (res.ok) { J.again = Date.now() + 30000; loginStep('otp'); return; }
      var why = reason(res);
      loginMsg(why.charAt(0) === ' ' || !why ? 'Jio didn’t send a code. Check that this is an active Jio number.' + why : why);
      paintLogin();
    }, function () { J.busy = false; loginMsg('The app’s player service didn’t answer. Close JioTV+ and open it again.'); paintLogin(); });
  }
  function verify() {
    if (J.busy) return;
    if (J.otp.length !== 6) { loginMsg('Enter all 6 digits of the code.'); J.zone = 'pad'; paintLogin(); return; }
    J.busy = true; loginMsg('Checking the code', true); paintLogin();
    post('/login/verifyOTP', { number: '+91' + J.num, otp: J.otp }).then(function (res) {
      J.busy = false;
      if (res.ok && res.j.status === 'success') {
        clearInterval(J.tick); J.num = J.otp = ''; S.signedIn = true;
        forgetPlan();                                  // another number can have another plan
        show('login', false); S.mode = 'boot'; boot();
        return;
      }
      var why = reason(res);
      J.otp = ''; J.zone = 'pad'; J.pi = 0;
      loginMsg(why.charAt(0) === 'C' ? why : 'That code didn’t work. Check the SMS and type it again.');
      paintLogin();
    }, function () { J.busy = false; loginMsg('The app’s player service didn’t answer. Close JioTV+ and open it again.'); paintLogin(); });
  }
  function lookAround() {
    show('login', false); S.mode = 'boot'; splash('Loading channels');
    loadChannels().then(function () { show('splash', false); S.mode = 'watch'; openGuide(); }, function () { openLogin(); loginMsg('Couldn’t load the channel list. Check the internet connection.'); });
  }

  /* ----------------------------------------------------------- start up */
  function splash(t, err) { $('sp-text').textContent = t || ''; $('splash').classList.toggle('err', !!err); show('splash', true); }
  function signedIn() { return fetch('/api/login-status').then(function (r) { return r.json(); }).then(function (j) { return !!(j && j.loggedIn); }, function () { return S.signedIn; }); }
  function loadChannels() {
    var pinned = fetch('/static/tv/channel-numbers.json').then(function (r) { return r.json(); }).catch(function () { return {}; }).then(function (o) {
      var out = {};
      Object.keys(o).forEach(function (k) { if (k.charAt(0) !== '_') out[k.toLowerCase()] = o[k]; });
      return out;
    });
    var list = fetch('/channels').then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); return r.json(); }).then(function (j) {
      if (!j || !Array.isArray(j.result) || !j.result.length) throw new Error('empty');
      put(K.cache, JSON.stringify(j.result));
      return j.result;
    }).catch(function (e) {
      var c = getJSON(K.cache, null);
      c = c && c.result || c;                          // the previous version kept it one level down
      if (Array.isArray(c) && c.length) { toast('Using the saved channel list'); return c; }
      throw e;
    });
    return Promise.all([list, pinned]).then(function (r) { S.map = buildMap(r[0], r[1]); });
  }
  function boot() {
    S.mode = 'boot'; splash('Loading channels');
    loadChannels().then(function () {
      show('splash', false); S.mode = 'watch';
      native('setResizeMode', S.aspect); native('setVolumeStabilizer', get(K.boost, 'off') === 'on');
      var was = getJSON(K.zap, null) || [homeKey(), 'all'];
      S.zapKey = was[0] === 'mine' && !S.langs.length ? 'all' : was[0]; S.zapGenre = was[1];
      var favs = inCategory('fav').filter(function (c) { return !locked(c); }), last = S.map.byId[get(K.last, '')];
      var start = S.cur || (last && !locked(last) ? last : inCategory(S.zapKey, S.zapGenre)[0] || inCategory('all')[0]) || S.map.list[0];
      S.prev = S.prev || S.map.byId[get(K.prev, '')] || null;
      if (!S.cur && get(K.bootFav, 'off') === 'on' && favs.length) { follow('fav'); start = favs[0]; }
      tune(S.map.byId[start.id] || S.map.list[0], { now: true, force: true });
      if (get(K.langs, null) === null) openLangs();
      if (!P.on && get(K.planDone, '') !== '1') { clearTimeout(P.t); P.t = setTimeout(function () { if (!P.on && S.signedIn) checkPlan(false); }, 8000); }
    }, function () { splash('Couldn’t load the channel list.\nCheck the internet connection, then press OK to try again.', true); });
  }

  /* --------------------------------------------------------------- keys */
  function back() {
    if (S.asleep) { wake(); return true; }
    if (E.buf) { entryHide(); return true; }
    if (S.mode === 'guide') {
      if (G.zone === 'pad') { G.zone = 'rail'; paintRail(); }
      else if (G.key === 'find') { G.zone = 'pad'; paintRail(); paintRows(); }
      else closeGuide();
      return true;
    }
    if (S.mode === 'sheet') { closeSheet(); return true; }
    if (S.mode === 'goto') { toWatch(); return true; }
    if (S.mode === 'login' && J.step === 'otp') { if (!J.busy) loginStep('num'); return true; }
    if (B.on) { hideBar(); return true; }
    if (Date.now() - S.lastBack < 2500) return false;
    S.lastBack = Date.now(); toast('Press Back again to close JioTV+');
    return true;
  }
  window.tvKey = function (key, rep) {
    if (key === 'Back') return rep ? true : back();
    if (S.asleep) { if (!rep) wake(); return true; }
    if (S.mode === 'boot') { if (key === 'Enter' && !rep && $('splash').classList.contains('err')) boot(); }
    else if (S.mode === 'login') loginKey(key, rep);
    else if (S.mode === 'sheet') sheetKey(key, rep);
    else if (S.mode === 'goto') gotoKey(key, rep);
    else if (/^\d$/.test(key)) { if (S.mode === 'guide') closeGuide(); if (S.mode === 'watch') entryDigit(key); }
    else if (S.mode === 'guide') guideKey(key, rep);
    else watchKey(key, rep);
    return true;
  };
  if (!X) {                                            // a desktop browser stands in for the remote
    d.documentElement.classList.add('dev');
    window.addEventListener('keydown', function (e) { if (window.tvKey(e.key === 'Escape' ? 'Back' : e.key, e.repeat)) e.preventDefault(); });
  }
  window.JioTVTV = { S: S, G: G, J: J, P: P, buildMap: buildMap };

  signedIn().then(function (yes) { S.signedIn = yes; if (yes) boot(); else openLogin(); });
})();
