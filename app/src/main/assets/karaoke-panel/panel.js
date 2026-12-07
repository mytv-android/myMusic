(() => {
  "use strict";

  const $ = (selector, root = document) => root.querySelector(selector);
  const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));
  const SVG_NS = "http://www.w3.org/2000/svg";
  const XLINK_NS = "http://www.w3.org/1999/xlink";
  const NAME_KEY = "karaoke.name";
  const SURNAMES = Array.from("李王张刘陈杨赵黄周吴徐孙马朱胡郭何林罗高");
  const MAX_NAME = 8;
  const POLL_MS = 2000;
  const KEY_LIMIT = 6;
  const TONES = 5;

  const app = $("#app");
  const connecting = $("#connecting");
  const expiredScreen = $("#expired");
  const snackbar = $("#snackbar");
  const searchForm = $("#search");
  const searchInput = $("#q");
  const panels = { search: $("#panel-search"), queue: $("#panel-queue"), sung: $("#panel-sung") };
  const tabButtons = $$("[data-tab]");

  let state = null;
  let receivedAt = 0;
  let tab = "search";
  let name = loadName();
  let connected = false;
  let expired = false;
  let failures = 0;

  // 轮询与写操作的先后：写操作进行中、或在写操作完成前就发出的 state 请求，结果一律丢掉，
  // 否则乐观更新（人声、升降调、暂停）会被一份旧状态闪回去
  let fetchSeq = 0;
  let appliedSeq = 0;
  let minAcceptSeq = 0;
  let pendingPosts = 0;
  let forceRender = false;
  const rendered = { queue: "", sung: "" };

  let results = [];
  let searched = false;
  let searching = false;
  let searchSeq = 0;

  let pollTimer = 0;
  let tickTimer = 0;
  let snackTimer = 0;

  // ---- 小工具 ----

  const now = () => (window.performance && typeof performance.now === "function" ? performance.now() : Date.now());
  const str = (value) => (value === null || value === undefined ? "" : String(value));
  const num = (value) => (typeof value === "number" && Number.isFinite(value) ? value : 0);
  const clamp = (value, min, max) => Math.min(max, Math.max(min, value));

  function element(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  }

  function icon(id) {
    const svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("class", "icon");
    svg.setAttribute("aria-hidden", "true");
    const use = document.createElementNS(SVG_NS, "use");
    setHref(use, "#i-" + id);
    svg.append(use);
    return svg;
  }

  function setHref(use, href) {
    use.setAttribute("href", href);
    // 老 WebKit 只认 xlink:href
    try { use.setAttributeNS(XLINK_NS, "xlink:href", href); } catch (_) { /* 不支持就算了 */ }
  }

  let letterPattern = null;
  try { letterPattern = new RegExp("[\\p{L}\\p{N}]", "u"); } catch (_) { letterPattern = null; }

  // 封面方块上的字：跳过开头的括号、书名号之类，取第一个字母或数字
  function firstChar(title) {
    const chars = Array.from(str(title).trim());
    const hit = letterPattern ? chars.find((char) => letterPattern.test(char)) : chars.find((char) => char.trim());
    return (hit || chars[0] || "♪").toUpperCase();
  }

  function tone(seed) {
    let hash = 0;
    const text = str(seed);
    for (let i = 0; i < text.length; i += 1) hash = (hash * 31 + text.charCodeAt(i)) | 0;
    return Math.abs(hash) % TONES;
  }

  function coverTile(seed, title) {
    const tile = element("span", "cover tone-" + tone(seed || title), firstChar(title));
    tile.setAttribute("aria-hidden", "true");
    return tile;
  }

  function formatTime(ms) {
    const total = Math.max(0, Math.floor(ms / 1000));
    const hours = Math.floor(total / 3600);
    const minutes = Math.floor((total % 3600) / 60);
    const seconds = String(total % 60).padStart(2, "0");
    return hours > 0 ? hours + ":" + String(minutes).padStart(2, "0") + ":" + seconds : minutes + ":" + seconds;
  }

  const joinParts = (parts) => parts.filter((part) => part).join(" · ");

  // ---- 称呼 ----

  function cleanName(value) {
    // 和服务端一样去掉控制字符和空白，手机上看到的就是电视上显示的
    const text = str(value).replace(/[\u0000-\u001f\u007f-\u009f\s]/g, "");
    return Array.from(text).slice(0, MAX_NAME).join("");
  }

  function saveName(value) {
    try { window.localStorage.setItem(NAME_KEY, value); } catch (_) { /* 隐私模式等存不了，只在本页有效 */ }
  }

  function loadName() {
    try {
      const saved = cleanName(window.localStorage.getItem(NAME_KEY));
      if (saved) return saved;
    } catch (_) { /* 读不了就重新起一个 */ }
    const fresh = "小" + SURNAMES[Math.floor(Math.random() * SURNAMES.length)];
    saveName(fresh);
    return fresh;
  }

  function renderName() {
    $("#me-name").textContent = name;
    $("#me").setAttribute("aria-label", "修改称呼：" + name);
  }

  // ---- 提示条与过期 ----

  function snack(text, isError) {
    if (expired || !text) return;
    window.clearTimeout(snackTimer);
    snackbar.textContent = text;
    snackbar.classList.toggle("error", isError === true);
    snackbar.hidden = true;
    void snackbar.offsetWidth; // 重新播一次进场动画
    snackbar.hidden = false;
    snackTimer = window.setTimeout(() => { snackbar.hidden = true; }, 3000);
  }

  function expire() {
    if (expired) return;
    expired = true;
    window.clearTimeout(pollTimer);
    window.clearInterval(tickTimer);
    window.clearTimeout(snackTimer);
    snackbar.hidden = true;
    connecting.hidden = true;
    app.hidden = true;
    app.textContent = "";
    expiredScreen.hidden = false;
  }

  function fail(error) {
    const message = (error && error.message) || "电视没有完成操作，请重试";
    if (error && error.status === 410) {
      confirmExpired(message);
      return;
    }
    snack(message, true);
  }

  // 写接口的 410 不一定是二维码过期（比如点了一条已经过期的搜索结果），拿 api/state 确认一次：
  // 它也回 410 才是会话真的没了，否则只是这次操作的错误
  async function confirmExpired(message) {
    try {
      await request("api/state", { timeout: 8000 });
      snack(message, true);
    } catch (error) {
      if (error && error.status === 410) expire();
      else snack(message, true);
    }
  }

  // ---- 请求 ----

  async function request(path, options = {}) {
    const controller = typeof AbortController === "function" ? new AbortController() : null;
    const timer = controller ? window.setTimeout(() => controller.abort(), options.timeout || 10000) : 0;
    try {
      const response = await fetch(path, {
        method: options.method || "GET",
        headers: options.headers,
        body: options.body,
        cache: "no-store",
        credentials: "same-origin",
        signal: controller ? controller.signal : undefined,
      });
      const data = (await response.json().catch(() => null)) || {};
      if (!response.ok) {
        const error = new Error(data.error ? str(data.error) : "电视没有正常响应（" + response.status + "）");
        error.status = response.status;
        throw error;
      }
      return data;
    } catch (error) {
      if (error && error.name === "AbortError") throw new Error("连接电视超时，请确认手机和电视在同一网络");
      if (error instanceof TypeError) throw new Error("连不上电视，请确认手机和电视在同一网络");
      throw error;
    } finally {
      window.clearTimeout(timer);
    }
  }

  function postJson(path, body, timeout) {
    return request(path, {
      method: "POST",
      // charset 必须显式带上：fetch 原样发送这里写的 Content-Type，服务端按其中的 charset 解 body，
      // 缺了就退成 US-ASCII，歌名和称呼里的中文全变成替换字符
      headers: { "Content-Type": "application/json; charset=utf-8", "X-MyMusic-Karaoke": "1" },
      body: JSON.stringify(body),
      timeout,
    });
  }

  /** 写操作：成功时有 message 就提示，完了立刻刷新状态；失败弹错误。返回响应或 null。 */
  async function command(path, body) {
    if (expired) return null;
    pendingPosts += 1;
    let data = null;
    try {
      data = await postJson(path, body);
      if (data.ok === false) throw new Error(str(data.error || data.message) || "电视没有完成操作，请重试");
      if (data.message) snack(str(data.message));
    } catch (error) {
      data = null;
      fail(error);
    } finally {
      pendingPosts -= 1;
      minAcceptSeq = fetchSeq + 1;
      forceRender = true;
      if (!expired) refresh();
    }
    return data;
  }

  // ---- 状态轮询 ----

  function song(item) {
    if (!item || typeof item !== "object") return null;
    return { key: str(item.key), name: str(item.name), artist: str(item.artist), by: str(item.by).trim() };
  }

  function normalize(data) {
    return {
      device: str(data.device).trim(),
      current: song(data.current),
      playing: data.playing === true,
      positionMs: Math.max(0, num(data.positionMs)),
      durationMs: Math.max(0, num(data.durationMs)),
      // 没给就当三个都不选，别把 null 当成 0 选中「伴奏」
      vocal: typeof data.vocal === "number" ? Math.round(data.vocal) : -1,
      key: clamp(Math.round(num(data.key)), -KEY_LIMIT, KEY_LIMIT),
      queue: Array.isArray(data.queue) ? data.queue.map(song).filter(Boolean) : [],
      sung: Array.isArray(data.sung) ? data.sung.map(song).filter(Boolean) : [],
    };
  }

  function setOnline(online) {
    $("#device").classList.toggle("offline", !online);
    $("#device-name").textContent = online ? (state && state.device) || "电视" : "连接中断";
  }

  async function fetchState() {
    if (expired) return;
    const seq = ++fetchSeq;
    window.clearTimeout(pollTimer);
    try {
      const data = await request("api/state", { timeout: 8000 });
      if (expired) return;
      failures = 0;
      if (pendingPosts === 0 && seq >= minAcceptSeq && seq > appliedSeq) {
        appliedSeq = seq;
        applyState(data);
      }
      if (connected) setOnline(true);
    } catch (error) {
      if (expired) return;
      if (error && error.status === 410) {
        expire();
        return;
      }
      failures += 1;
      if (!connected) {
        $("#connecting-text").textContent = (error && error.message) || "连不上电视";
      } else {
        setOnline(false);
        // 连续失败只提示第一次，轮询还在继续，恢复后自动回来
        if (failures === 1) snack((error && error.message) || "连不上电视", true);
      }
    }
    schedule();
  }

  function schedule() {
    window.clearTimeout(pollTimer);
    if (expired || document.visibilityState !== "visible") return;
    pollTimer = window.setTimeout(fetchState, POLL_MS);
  }

  function refresh() {
    window.clearTimeout(pollTimer);
    if (!expired) fetchState();
  }

  function applyState(data) {
    state = normalize(data);
    receivedAt = now();
    if (!connected) {
      connected = true;
      connecting.hidden = true;
      app.hidden = false;
    }
    render();
  }

  function render() {
    if (!state) return;
    const force = forceRender;
    forceRender = false;
    renderNow();
    const count = $("#queue-count");
    count.hidden = state.queue.length === 0;
    count.textContent = String(state.queue.length);
    $("#tab-queue").setAttribute("aria-label", state.queue.length ? "已点 " + state.queue.length + " 首" : "已点");
    renderQueue(force);
    renderSung(force);
  }

  // ---- 正在唱 ----

  function currentPosition() {
    if (!state || !state.current) return 0;
    let position = state.positionMs;
    if (state.playing) position += now() - receivedAt;
    if (state.durationMs > 0) position = Math.min(position, state.durationMs);
    return Math.max(0, position);
  }

  function updateTime() {
    if (!state || !state.current) return;
    const time = state.durationMs > 0
      ? formatTime(currentPosition()) + " / " + formatTime(state.durationMs)
      : formatTime(currentPosition());
    const text = joinParts([state.current.artist, time]);
    const sub = $("#now-sub");
    if (sub.textContent !== text) sub.textContent = text;
  }

  function keyLabel(shift) {
    if (shift > 0) return "升 " + shift + " 调";
    if (shift < 0) return "降 " + -shift + " 调";
    return "原调";
  }

  function renderNow() {
    const current = state.current;
    const tile = $("#now-cover");
    const seed = current ? current.key || current.name : "";
    if (tile.dataset.seed !== seed || tile.dataset.title !== (current ? current.name : "")) {
      tile.dataset.seed = seed;
      tile.dataset.title = current ? current.name : "";
      tile.textContent = "";
      if (current) {
        tile.className = "cover tone-" + tone(seed);
        tile.textContent = firstChar(current.name);
      } else {
        tile.className = "cover blank";
        tile.append(icon("mic"));
      }
    }
    $("#now-title").textContent = current ? current.name || "未知歌曲" : "电视上还没在唱";
    $("#now-sub").hidden = !current;
    $("#now-controls").hidden = !current;
    if (!current) return;
    updateTime();
    $$("[data-vocal]").forEach((button) => {
      button.setAttribute("aria-pressed", String(Number(button.dataset.vocal) === state.vocal));
    });
    setHref($("#toggle-icon"), state.playing ? "#i-pause" : "#i-play");
    $("#toggle-label").textContent = state.playing ? "暂停" : "播放";
    $("#key-label").textContent = keyLabel(state.key);
    $("#key-down").disabled = state.key <= -KEY_LIMIT;
    $("#key-up").disabled = state.key >= KEY_LIMIT;
  }

  function setVocal(percent) {
    if (!state || !state.current) return;
    state.vocal = percent;
    renderNow();
    command("api/vocal", { percent });
  }

  function shiftKey(delta) {
    if (!state || !state.current) return;
    const next = clamp(state.key + delta, -KEY_LIMIT, KEY_LIMIT);
    if (next === state.key) return;
    state.key = next;
    renderNow();
    command("api/key", { shift: next });
  }

  function control(action) {
    if (!state || !state.current) return;
    if (action === "toggle") {
      state.positionMs = currentPosition();
      receivedAt = now();
      state.playing = !state.playing;
      renderNow();
    } else if (action === "replay") {
      state.positionMs = 0;
      receivedAt = now();
      renderNow();
    }
    command("api/control", { action });
  }

  // ---- 列表 ----

  function rowText(title, subParts, tag) {
    const text = element("div", "row-text");
    const line = element("div", "row-title");
    line.append(element("b", "", title || "未知歌曲"));
    if (tag) line.append(element("span", "tag", tag));
    text.append(line);
    const sub = joinParts(subParts);
    if (sub) text.append(element("span", "row-sub", sub));
    return text;
  }

  function iconButton(id, label) {
    const button = element("button", "ib");
    button.type = "button";
    button.setAttribute("aria-label", label);
    button.append(icon(id));
    return button;
  }

  function actionButton(id, text, extra) {
    const button = element("button", extra ? "act " + extra : "act");
    button.type = "button";
    button.append(icon(id), element("span", "", text));
    return button;
  }

  function doneButton() {
    const button = actionButton("check", "已点", "done");
    button.disabled = true;
    return button;
  }

  function emptyLine(text, spinning) {
    const line = element("div", "empty");
    if (spinning) {
      const spinner = element("span", "spinner");
      spinner.setAttribute("aria-hidden", "true");
      line.append(spinner);
    }
    line.append(element("span", "", text));
    return line;
  }

  /** 行内按钮在请求期间全部点不动，防止连点两次点了两遍。 */
  function setRowBusy(button, busy) {
    const row = button.closest(".row");
    (row ? $$("button", row) : [button]).forEach((item) => {
      if (!item.classList.contains("done")) item.disabled = busy;
    });
  }

  function queuedKeys() {
    const keys = new Set();
    if (!state) return keys;
    if (state.current && state.current.key) keys.add(state.current.key);
    state.queue.forEach((item) => { if (item.key) keys.add(item.key); });
    return keys;
  }

  function normalizeResult(item) {
    return {
      id: str(item.id),
      name: str(item.name),
      artist: str(item.artist),
      source: str(item.source),
      instrumental: item.instrumental === true,
      queued: item.queued === true,
    };
  }

  function renderSearch() {
    const panel = panels.search;
    panel.textContent = "";
    if (searching) {
      panel.append(emptyLine("搜索中", true));
      return;
    }
    if (!results.length) {
      panel.append(emptyLine(searched ? "没有搜到相关的歌" : "搜歌名或歌手"));
      return;
    }
    const list = element("div", "list");
    results.forEach((result) => {
      const row = element("div", "row");
      row.append(
        coverTile(result.id, result.name),
        rowText(result.name, [result.artist, result.source], result.instrumental ? "伴奏版" : ""),
      );
      if (result.queued) {
        row.append(doneButton());
      } else {
        const top = iconButton("totop", "顶歌：" + result.name);
        top.addEventListener("click", () => orderResult(result, true, top));
        const add = actionButton("add", "点歌");
        add.setAttribute("aria-label", "点歌：" + result.name);
        add.addEventListener("click", () => orderResult(result, false, add));
        row.append(top, add);
      }
      list.append(row);
    });
    panel.append(list);
  }

  async function orderResult(result, top, button) {
    if (button.disabled) return;
    setRowBusy(button, true);
    const data = await command("api/order", { id: result.id, top, by: name });
    if (data) {
      result.queued = true;
      renderSearch();
    } else if (!expired) {
      setRowBusy(button, false);
    }
  }

  function renderQueue(force) {
    const signature = JSON.stringify([state.current, state.queue]);
    if (!force && signature === rendered.queue) return;
    rendered.queue = signature;
    const panel = panels.queue;
    panel.textContent = "";
    if (!state.current && !state.queue.length) {
      panel.append(emptyLine("还没有人点歌"));
      return;
    }
    const list = element("div", "list");
    if (state.current) {
      const current = state.current;
      const row = element("div", "row playing");
      const index = element("span", "idx");
      index.append(icon("eq"));
      row.append(index, coverTile(current.key, current.name), rowText(current.name, [current.artist, "正在唱"]));
      list.append(row);
    }
    state.queue.forEach((item, position) => {
      const row = element("div", "row");
      row.append(
        element("span", "idx", String(position + 1)),
        coverTile(item.key, item.name),
        rowText(item.name, [item.artist, item.by ? item.by + " 点的" : ""]),
      );
      // 第一首已经是下一首，不用再顶
      if (position > 0) {
        const top = iconButton("totop", "顶歌：" + item.name);
        top.addEventListener("click", () => queueAction("api/top", item, top));
        row.append(top);
      }
      const remove = iconButton("delete", "删除：" + item.name);
      remove.addEventListener("click", () => queueAction("api/remove", item, remove));
      row.append(remove);
      list.append(row);
    });
    panel.append(list);
  }

  async function queueAction(path, item, button) {
    if (button.disabled) return;
    setRowBusy(button, true);
    // 成功后保持点不动，等刷新回来的状态重画这一行
    const data = await command(path, { key: item.key });
    if (!data && !expired) setRowBusy(button, false);
  }

  function renderSung(force) {
    const keys = queuedKeys();
    const signature = JSON.stringify([state.sung, Array.from(keys)]);
    if (!force && signature === rendered.sung) return;
    rendered.sung = signature;
    const panel = panels.sung;
    panel.textContent = "";
    if (!state.sung.length) {
      panel.append(emptyLine("还没有唱过的歌"));
      return;
    }
    const list = element("div", "list");
    state.sung.forEach((item) => {
      const row = element("div", "row");
      row.append(coverTile(item.key, item.name), rowText(item.name, [item.artist]));
      if (item.key && keys.has(item.key)) {
        row.append(doneButton());
      } else {
        const add = actionButton("add", "点歌");
        add.setAttribute("aria-label", "点歌：" + item.name);
        add.addEventListener("click", async () => {
          if (add.disabled) return;
          setRowBusy(add, true);
          const data = await command("api/order", { key: item.key, top: false, by: name });
          if (!data && !expired) setRowBusy(add, false);
        });
        row.append(add);
      }
      list.append(row);
    });
    panel.append(list);
  }

  // ---- 标签页与搜索 ----

  function selectTab(next, focus) {
    if (!panels[next]) return;
    tab = next;
    tabButtons.forEach((button) => {
      const on = button.dataset.tab === next;
      button.setAttribute("aria-selected", String(on));
      button.tabIndex = on ? 0 : -1;
      if (on && focus) button.focus();
    });
    Object.keys(panels).forEach((key) => { panels[key].hidden = key !== next; });
    searchForm.hidden = next !== "search";
  }

  async function runSearch() {
    if (expired) return;
    const q = searchInput.value.trim();
    if (!q) {
      searchInput.focus();
      return;
    }
    const seq = ++searchSeq;
    searching = true;
    selectTab("search");
    renderSearch();
    searchInput.blur();
    try {
      const data = await postJson("api/search", { q }, 25000);
      if (seq !== searchSeq || expired) return;
      results = Array.isArray(data.results)
        ? data.results.filter((item) => item && typeof item === "object").map(normalizeResult)
        : [];
      searched = true;
    } catch (error) {
      if (seq !== searchSeq) return;
      fail(error);
    }
    if (seq === searchSeq && !expired) {
      searching = false;
      renderSearch();
    }
  }

  function updateClear() {
    $("#q-clear").hidden = !searchInput.value;
  }

  // ---- 事件 ----

  $("#me").addEventListener("click", () => {
    let next = null;
    try { next = window.prompt("你的称呼", name); } catch (_) { return; }
    if (next === null) return;
    const value = cleanName(next);
    if (!value || value === name) return;
    name = value;
    saveName(value);
    renderName();
  });

  $$("[data-vocal]").forEach((button) => button.addEventListener("click", () => setVocal(Number(button.dataset.vocal))));
  $$("[data-control]").forEach((button) => button.addEventListener("click", () => control(button.dataset.control)));
  $("#key-down").addEventListener("click", () => shiftKey(-1));
  $("#key-up").addEventListener("click", () => shiftKey(1));

  searchForm.addEventListener("submit", (event) => {
    event.preventDefault();
    runSearch();
  });
  searchInput.addEventListener("input", updateClear);
  $("#q-clear").addEventListener("click", () => {
    searchInput.value = "";
    updateClear();
    searchInput.focus();
  });

  tabButtons.forEach((button) => button.addEventListener("click", () => selectTab(button.dataset.tab)));
  $(".tabs").addEventListener("keydown", (event) => {
    const order = tabButtons.map((button) => button.dataset.tab);
    const index = order.indexOf(tab);
    let next = -1;
    if (event.key === "ArrowRight") next = (index + 1) % order.length;
    else if (event.key === "ArrowLeft") next = (index - 1 + order.length) % order.length;
    else if (event.key === "Home") next = 0;
    else if (event.key === "End") next = order.length - 1;
    if (next < 0) return;
    event.preventDefault();
    selectTab(order[next], true);
  });

  // 只在页面可见时轮询：切到后台就停，回来立刻拉一次
  document.addEventListener("visibilitychange", () => {
    if (expired) return;
    if (document.visibilityState === "visible") refresh();
    else window.clearTimeout(pollTimer);
  });
  window.addEventListener("pageshow", (event) => { if (event.persisted && !expired) refresh(); });
  window.addEventListener("pagehide", () => window.clearTimeout(pollTimer));

  // 浏览器地址栏跟电视配色走
  try {
    const background = window.getComputedStyle(document.documentElement).getPropertyValue("--background").trim();
    const meta = $('meta[name="theme-color"]');
    if (background && meta) meta.setAttribute("content", background);
  } catch (_) { /* 不影响使用 */ }

  renderName();
  selectTab("search");
  renderSearch();
  updateClear();
  tickTimer = window.setInterval(() => {
    if (!expired && document.visibilityState === "visible" && state && state.current && state.playing) updateTime();
  }, 500);
  refresh();
})();
