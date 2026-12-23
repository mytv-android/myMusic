(() => {
  "use strict";

  const $ = (selector, root = document) => root.querySelector(selector);
  const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));
  const panel = $("#panel");
  const inputText = $("#input-text");
  const connecting = $("#connecting");
  const terminal = $("#terminal");
  const toastElement = $("#toast");
  const scenes = ["home", "queue", "settings", "section", "source", "sync", "storage", "signer"];
  /** 顶层分页；其余是从设置里点进去的子页，带返回键。 */
  const TABS = ["queue", "home", "settings"];
  // charset 必须显式带上：fetch 原样发送这里设的 Content-Type（不会像测试用的 OkHttp 那样补 charset），
  // 而服务端按 Content-Type 里的 charset 解 body，缺了就退成 US-ASCII，中文全变成替换字符。
  const JSON_HEADERS = { "Content-Type": "application/json; charset=utf-8", "X-MyMusic-Input": "1" };
  const presetUrls = {
    jianguoyun: "https://dav.jianguoyun.com/dav/",
    nextcloud: "https://",
    synology: "https://",
    other: "",
  };
  const knownPresetUrls = Object.values(presetUrls);
  const MAX_SCRIPT_BYTES = 2 * 1024 * 1024;

  let scene = "home";
  let target = "field";
  let targetId = "";
  let targetAvailable = false;
  let targetHasValue = false;
  let targetLabel = "电视当前输入框";
  let supportsEnter = true;
  let allowSearch = true;
  let allowSettings = true;
  let allowQueue = false;
  let allSettings = false;
  let tabs = ["home"];
  let tab = "home";
  let backStack = [];
  let connected = false;
  let busy = false;
  let finished = false;
  let provider = "gist";
  let signerMode = "custom";
  let sourceMode = "online";
  let sourceFileChosen = false;
  let writeMode = "replace";
  let operation = 0;
  let announcedOperation = 0;
  let requestInFlight = false;
  let pendingKind = "";
  let pendingScene = "home";
  let submittedText = "";
  let lastStatus = null;
  let pollTimer = 0;
  let toastTimer = 0;
  let failedPolls = 0;
  let expiresAt = 0;
  let savedDav = null;
  let pendingDav = null;

  function showResult(where, type, title, detail) {
    const section = $(`.p-scene[data-scene="${where}"]`);
    const box = $(".p-result", section);
    if (!box) return;
    box.hidden = false;
    box.className = "p-result" + (type ? " " + type : "");
    $("b", box).textContent = title || "";
    $("p", box).textContent = detail || "";
  }

  function hideResults() {
    $$(".p-result", panel).forEach((box) => { box.hidden = true; });
  }

  function toast(message) {
    window.clearTimeout(toastTimer);
    toastElement.textContent = message;
    toastElement.hidden = false;
    toastTimer = window.setTimeout(() => { toastElement.hidden = true; }, 2800);
  }

  function stop(title, detail) {
    finished = true;
    busy = false;
    connected = false;
    window.clearTimeout(pollTimer);
    $("#terminal-title").textContent = title;
    $("#terminal-detail").textContent = detail;
    terminal.hidden = false;
    $("#device-name").textContent = "会话已结束";
    updateButtons();
  }

  async function request(path, options = {}) {
    const controller = new AbortController();
    const timeout = window.setTimeout(() => controller.abort(), options.timeout || 12000);
    try {
      const response = await fetch(path, {
        ...options,
        cache: "no-store",
        credentials: "same-origin",
        signal: controller.signal,
      });
      const data = await response.json().catch(() => ({}));
      if (!response.ok) {
        const error = new Error(data.error || "电视没有返回有效响应，请重试。");
        error.status = response.status;
        error.code = data.code || "";
        throw error;
      }
      return data;
    } catch (error) {
      if (error.name === "AbortError") throw new Error("连接电视超时，请检查手机和电视是否仍在同一网络。");
      throw error;
    } finally {
      window.clearTimeout(timeout);
    }
  }

  function selectTarget(next) {
    if (next === "field" && !targetId) return;
    if (next === "search" && !allowSearch) return;
    target = next;
    $$('[data-target]', panel).forEach((button) => {
      button.setAttribute("aria-pressed", String(button.dataset.target === next));
    });
    updateTargetCopy();
    updateButtons();
  }

  function updateTargetCopy() {
    const context = $("#target-context");
    context.classList.toggle("unavailable", target === "field" && !targetAvailable);
    if (target === "search") {
      $("#target-label").textContent = "电视搜索页";
    } else if (!targetAvailable) {
      $("#target-label").textContent = "电视已离开输入框，请重新扫码";
    } else {
      $("#target-label").textContent = targetLabel + " · " + (targetHasValue ? "已有内容" : "当前为空");
    }
    $("#write-mode").hidden = target === "search";
    $("#send-enter").hidden = target === "search" || !supportsEnter;
    $("#send-text span").textContent = target === "search" ? "搜索" : "发送";
    $("#send-text").setAttribute("aria-label", target === "search" ? "在电视上搜索" : "发送到电视");
  }

  function sceneAllowed(next) {
    if (!scenes.includes(next)) return false;
    if (next === "home") return true;
    if (next === "queue") return allowQueue;
    return allowSettings;
  }

  /** 点分页：回到这一页的顶层，子页的返回路径清空。 */
  function openTab(next) {
    if (!tabs.includes(next)) return;
    backStack = [];
    showScene(next);
  }

  /** 从当前页点进子页（设置分区、表单），返回键回到这里。 */
  function pushScene(next) {
    if (!sceneAllowed(next) || next === scene) return;
    backStack.push(scene);
    showScene(next);
  }

  function goBack() {
    showScene(backStack.pop() || tab);
  }

  function showScene(next) {
    if (!sceneAllowed(next)) return;
    scene = next;
    if (TABS.includes(next)) tab = next;
    const sub = !TABS.includes(next);
    $$(".p-scene", panel).forEach((section) => { section.hidden = section.dataset.scene !== next; });
    $("#back").hidden = !sub;
    $("#tabs").hidden = sub || tabs.length < 2;
    $$("[data-tab]", panel).forEach((button) => {
      button.setAttribute("aria-selected", String(button.dataset.tab === tab));
    });
    if (next === "queue") loadQueue();
    else window.clearTimeout(queueTimer);
    if (next === "settings") loadSettings();
    if (next === "section") renderSection();
    hideResults();
    if (!busy && lastStatus && lastStatus.scene === next && lastStatus.state !== "idle") {
      handleStatus(lastStatus, false);
    } else if (busy && pendingScene === next) {
      showResult(next, "", "正在等待电视", "草稿已保留，收到电视回执后才会显示成功。");
    }
    updateButtons();
    window.scrollTo({ top: 0, behavior: "instant" });
  }

  function setProvider(next) {
    if (!["gist", "gitee", "webdav"].includes(next)) return;
    provider = next;
    $$('[data-provider]', panel).forEach((button) => {
      button.setAttribute("aria-pressed", String(button.dataset.provider === next));
    });
    const dav = next === "webdav";
    $(".sync-token-fields").hidden = dav;
    $(".sync-dav-fields").hidden = !dav;
    $("#sync-test").hidden = !dav;
    $("#remote-label").textContent = next === "gitee" ? "代码片段 ID（可选）" : "Gist ID（可选）";
    $("#sync-remote").placeholder = next === "gitee" ? "留空则新建私密代码片段" : "留空则新建私密 Gist";
    $("#token-help").textContent = next === "gitee" ? "需要 gists 权限。" : "需要 gist 权限。";
    updateButtons();
  }

  function setSignerMode(next) {
    signerMode = next === "public" ? "public" : "custom";
    $$('[data-signer-mode]', panel).forEach((button) => {
      button.setAttribute("aria-pressed", String(button.dataset.signerMode === signerMode));
    });
    updateSigner();
  }

  function updateSigner() {
    const enabled = $("#signer-enabled").checked;
    $(".signer-mode").hidden = !enabled;
    $(".signer-custom-fields").hidden = !enabled || signerMode !== "custom";
    updateButtons();
  }

  function setSourceMode(next) {
    sourceMode = next === "phone" || next === "tv" ? next : "online";
    $$("[data-source-mode]", panel).forEach((button) => {
      button.setAttribute("aria-pressed", String(button.dataset.sourceMode === sourceMode));
    });
    $("#source-url-block").hidden = sourceMode !== "online";
    $("#source-file-block").hidden = sourceMode !== "phone";
    $("#source-tv-block").hidden = sourceMode !== "tv";
    // 电视文件夹是点一项导入一项，没有底部发送按钮
    $("#source-actions").hidden = sourceMode === "tv";
    $("#source-submit-label").textContent = sourceMode === "phone" ? "发送脚本到电视" : "下载并导入到电视";
    hideResults();
    if (sourceMode === "tv") loadTvRoots();
    updateButtons();
  }

  // ---- 电视文件夹：手机翻这台电视的存储，点 .js 直接导入 ----

  let tvPath = "";
  let tvParent = "";
  let tvEntries = [];
  let tvNeedsPermission = false;
  let tvLoading = false;

  function tvRequest(path, payload) {
    return request(path, {
      method: "POST",
      headers: JSON_HEADERS,
      body: JSON.stringify(payload),
    });
  }

  function tvShortPath(path) {
    if (!path) return "电视存储";
    const parts = path.split("/").filter(Boolean);
    if (parts.length <= 2) return "/" + parts.join("/");
    return "…/" + parts.slice(-2).join("/");
  }

  function tvRow(entry) {
    const row = document.createElement("button");
    row.type = "button";
    row.className = "tv-row";
    row.dataset.path = entry.path;
    row.dataset.dir = String(entry.isDirectory === true);
    // 卷读不了（Android 10 及以前的 U 盘、电视没给「所有文件管理」）：行留在这里说原因，
    // 但点不动——点进去也只会撞同一堵墙。
    const readable = entry.readable !== false;
    row.disabled = !readable;
    // 读不了的行在 updateButtons 里也要保持点不动，否则忙状态一过又能点了
    row.dataset.unreadable = readable ? "0" : "1";
    const icon = document.createElement("span");
    icon.className = "tv-row-icon";
    icon.innerHTML = '<svg class="icon"><use href="' + (entry.isDirectory ? "#i-folder" : "#i-code") + '"/></svg>';
    const text = document.createElement("span");
    text.className = "tv-row-text";
    const name = document.createElement("b");
    name.textContent = entry.name;
    const hint = document.createElement("small");
    // 读不了的原因由电视侧给：Android 11 以上是去开「所有文件管理」，更早的系统是
    // 第三方应用根本看不了可移动卷的根——两种补救动作相反，不能写死一句
    hint.textContent = !readable
      ? (entry.readableHint || "电视读不了这个存储")
      : (entry.isDirectory ? "文件夹" : "脚本 · 点这里导入");
    text.append(name, hint);
    const value = document.createElement("span");
    value.className = "tv-row-value";
    value.textContent = entry.isDirectory ? (readable ? "" : "读不了") : formatSize(entry.size || 0);
    row.append(icon, text, value);
    if (readable) {
      row.addEventListener("click", () => {
        if (busy || finished || !connected) return;
        if (entry.isDirectory) loadTvFolders(entry.path);
        else post("api/source/path", { path: entry.path }, "source", "import", null, 30000);
      });
    }
    return row;
  }

  function renderTvFolders() {
    const list = $("#tv-list");
    list.textContent = "";
    $("#tv-permission").hidden = !tvNeedsPermission;
    $("#tv-up").hidden = !tvParent;
    $("#tv-path").textContent = tvShortPath(tvPath);
    const note = document.createElement("div");
    if (tvLoading) {
      note.className = "tv-empty";
      note.textContent = "正在读电视上的文件夹…";
      list.append(note);
      return;
    }
    if (tvNeedsPermission) return;
    if (!tvEntries.length) {
      note.className = "tv-empty";
      note.textContent = tvPath ? "这个文件夹里没有子文件夹，也没有 .js 脚本。" : "电视上没有找到可浏览的存储。";
      list.append(note);
      return;
    }
    tvEntries.forEach((entry) => list.append(tvRow(entry)));
  }

  async function loadTvRoots() {
    tvLoading = true;
    tvNeedsPermission = false;
    tvPath = "";
    tvParent = "";
    tvEntries = [];
    renderTvFolders();
    try {
      const data = await tvRequest("api/source/roots", {});
      tvNeedsPermission = data.needsPermission === true;
      tvEntries = tvNeedsPermission ? [] : (data.roots || []).map((root) => ({
        name: root.label, path: root.path, isDirectory: true, size: 0,
        readable: root.readable !== false, readableHint: root.readableHint || "",
      }));
    } catch (error) {
      tvEntries = [];
      if (error.status === 410) { handleError(error, "source"); return; }
      showResult("source", "error", "读不了电视存储", error.message);
    }
    tvLoading = false;
    renderTvFolders();
    updateButtons();
  }

  async function loadTvFolders(path) {
    tvLoading = true;
    renderTvFolders();
    try {
      const data = await tvRequest("api/source/folders", { path: path || "" });
      tvNeedsPermission = data.needsPermission === true;
      tvPath = data.path || "";
      tvParent = data.parent || "";
      tvEntries = tvNeedsPermission ? [] : (data.entries || []);
    } catch (error) {
      tvEntries = [];
      if (error.status === 410) { handleError(error, "source"); return; }
      // 权限问题复用顶上那张授权卡：手机这边做什么都没用，得回电视上给权限
      if (error.code === "storage-denied") {
        tvNeedsPermission = true;
        tvLoading = false;
        renderTvFolders();
        updateButtons();
        return;
      }
      showResult("source", "error", "读不了这个文件夹", error.message);
    }
    tvLoading = false;
    renderTvFolders();
    updateButtons();
  }

  function resetSourceFile() {
    const input = $("#source-file");
    if (input) input.value = "";
    sourceFileChosen = false;
    $("#source-file-name").textContent = "还没有选择文件";
    $("#source-file-hint").textContent = "UTF-8 编码 · 最大 2 MB";
  }

  function formatSize(bytes) {
    if (bytes >= 1024 * 1024) return (bytes / 1024 / 1024).toFixed(1) + " MB";
    return Math.max(1, Math.round(bytes / 1024)) + " KB";
  }

  function readFileText(file) {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(String(reader.result || ""));
      reader.onerror = () => reject(new Error("无法读取这个文件，请换一个文件再试"));
      reader.readAsText(file, "UTF-8");
    });
  }

  function onSourceFileChange() {
    const file = $("#source-file").files && $("#source-file").files[0];
    if (!file) {
      resetSourceFile();
      updateButtons();
      return;
    }
    $("#source-file-name").textContent = file.name;
    if (file.size > MAX_SCRIPT_BYTES) {
      sourceFileChosen = false;
      $("#source-file-hint").textContent = formatSize(file.size) + " · 超过 2 MB 上限";
      showResult("source", "error", "文件超过 2 MB", "落雪脚本最大 2 MB，请换一个小一点的文件。");
      updateButtons();
      return;
    }
    sourceFileChosen = true;
    $("#source-file-hint").textContent = formatSize(file.size) + " · 发送后由电视校验";
    hideResults();
    updateButtons();
  }

  async function submitSourceFile() {
    const file = $("#source-file").files && $("#source-file").files[0];
    if (!file) {
      showResult("source", "error", "还没有选择文件", "点上面的选择区域，从手机里挑一个 .js 脚本。");
      return;
    }
    if (file.size > MAX_SCRIPT_BYTES) {
      showResult("source", "error", "文件超过 2 MB", "落雪脚本最大 2 MB，请换一个小一点的文件。");
      return;
    }
    let script = "";
    try {
      script = await readFileText(file);
    } catch (error) {
      showResult("source", "error", "读取失败", error.message);
      return;
    }
    if (!script.trim()) {
      showResult("source", "error", "文件内容为空", "这个文件里没有可导入的脚本内容。");
      return;
    }
    post("api/source/file", { script }, "source", "import", null, 30000);
  }

  function canReuseDav(prefix) {
    if ($(`#${prefix}-dav-password`).value) return true;
    return !!savedDav && savedDav.hasPassword &&
      savedDav.url.replace(/\/$/, "") === $(`#${prefix}-dav-url`).value.trim().replace(/\/$/, "") &&
      savedDav.username === $(`#${prefix}-dav-user`).value.trim();
  }

  function validDav(prefix) {
    return $(`#${prefix}-dav-url`).value.trim() && $(`#${prefix}-dav-user`).value.trim() &&
      ($(`#${prefix}-dav-password`).value || canReuseDav(prefix));
  }

  function pendingButton() {
    if (pendingScene === "home") return pendingKind === "enter" ? $("#send-enter") : $("#send-text");
    if (pendingScene === "source") {
      // 电视文件夹没有底部按钮：进度看结果框
      if (sourceMode === "tv") return null;
      return $("#source-form .p-action");
    }
    if (pendingScene === "sync") return pendingKind === "test" ? $("#sync-test") : $("#sync-form button[type=submit]");
    if (pendingScene === "storage") return pendingKind === "test" ? $("#storage-test") : $("#storage-form button[type=submit]");
    return $("#signer-form button[type=submit]");
  }

  function updateButtons() {
    const locked = busy || finished || !connected;
    // 点歌和设置页不走 operation 回执，表单忙不锁它们
    $$(".p-scene:not([data-live]) input, .p-scene:not([data-live]) textarea", panel)
      .forEach((element) => { element.disabled = locked; });
    const offline = finished || !connected;
    $$("[data-live] input, [data-live] button", panel).forEach((element) => {
      if (offline) element.disabled = true;
      else if (element.dataset.offline === "1") element.disabled = false;
      element.dataset.offline = offline ? "1" : "";
    });
    $$('[data-target], [data-provider], [data-preset], [data-reveal], [data-signer-mode], [data-source-mode], #clear-text, #write-mode, #paste-source, #tv-up, #tv-refresh, #tv-permission-retry', panel)
      .forEach((element) => { element.disabled = locked; });
    // 电视文件夹的列表项也是按钮：忙的时候别让人再点；读不了的行本来就点不动
    $$(".tv-row", panel).forEach((row) => { row.disabled = locked || row.dataset.unreadable === "1"; });
    const fieldBlocked = target === "field" && (!targetAvailable || !targetId);
    $("#send-text").disabled = locked || fieldBlocked || !inputText.value.trim();
    $("#send-enter").disabled = locked || fieldBlocked || !inputText.value.trim() || !supportsEnter;
    const sourceReady = sourceMode === "phone" ? sourceFileChosen : !!$("#source-url").value.trim();
    $("#source-form button[type=submit]").disabled = locked || !sourceReady;
    const syncReady = provider === "webdav" ? validDav("sync") : $("#sync-token").value.trim();
    $("#sync-form button[type=submit]").disabled = locked || !syncReady;
    $("#sync-test").disabled = locked || !validDav("sync");
    $("#storage-form button[type=submit]").disabled = locked || !validDav("storage");
    $("#storage-test").disabled = locked || !validDav("storage");
    const signerNeedsUrl = $("#signer-enabled").checked && signerMode === "custom";
    $("#signer-form button[type=submit]").disabled = locked || (signerNeedsUrl && !$("#signer-url").value.trim());
    $$(".p-actions .p-spinner, .p-compose-actions .p-spinner", panel).forEach((spinner) => spinner.remove());
    if (busy) {
      const button = pendingButton();
      if (button) {
        const spinner = document.createElement("span");
        spinner.className = "p-spinner";
        spinner.setAttribute("aria-hidden", "true");
        button.prepend(spinner);
      }
    }
  }

  function clearAfterSuccess(status) {
    if (status.scene === "home" && target === "field" && inputText.value === submittedText) inputText.value = "";
    if (status.scene === "sync") {
      $("#sync-token").value = "";
      $("#sync-dav-password").value = "";
    }
    if (status.scene === "storage") $("#storage-dav-password").value = "";
    if (status.scene === "signer") $("#signer-token").value = "";
    if (status.scene === "source") resetSourceFile();
  }

  function handleStatus(data, announce = true) {
    if (!data || finished) return;
    if (typeof data.operation === "number" && data.operation < operation) return;
    if (requestInFlight && (data.operation || 0) <= operation) return;
    if (typeof data.operation === "number") operation = data.operation;
    lastStatus = data;
    if (targetId) {
      targetAvailable = data.targetAvailable === true;
      targetHasValue = data.targetHasValue === true;
      if (data.targetLabel) targetLabel = data.targetLabel;
      updateTargetCopy();
    }
    busy = data.state === "working" || data.state === "needs_tv";
    if (data.scene === scene && data.state !== "idle") {
      const type = data.state === "success" ? "success" : (data.state === "error" ? "error" : "");
      showResult(scene, type, data.title, data.detail);
    }
    if (announce && data.state === "success" && data.operation !== announcedOperation) {
      announcedOperation = data.operation || 0;
      if (pendingDav && pendingDav.scene === data.scene) {
        rememberDav(pendingDav.payload);
        pendingDav = null;
      }
      clearAfterSuccess(data);
      toast(data.title || "电视已完成");
    }
    if (data.state === "error") pendingDav = null;
    updateButtons();
  }

  function handleError(error, where) {
    pendingDav = null;
    if (error.status === 410) {
      stop("二维码已过期", "草稿仍保留在本页。回电视重新打开输入面板并扫码。");
      return;
    }
    busy = false;
    showResult(where, "error", "操作未完成", error.message || "电视没有完成操作，请重试。");
    updateButtons();
  }

  async function post(path, payload, where, kind, successfulDav = null, timeout = 12000) {
    if (busy || finished || !connected) return;
    pendingDav = successfulDav ? { scene: where, payload: successfulDav } : null;
    pendingScene = where;
    pendingKind = kind;
    submittedText = where === "home" ? inputText.value : "";
    busy = true;
    failedPolls = 0;
    showResult(where, "", "正在等待电视", "草稿已保留，收到电视回执后才会显示成功。");
    updateButtons();
    requestInFlight = true;
    try {
      const data = await request(path, {
        method: "POST",
        headers: JSON_HEADERS,
        body: JSON.stringify(payload),
        timeout,
      });
      handleStatus(data);
    } catch (error) {
      handleError(error, where);
    } finally {
      requestInFlight = false;
    }
    schedulePoll();
  }

  function schedulePoll() {
    window.clearTimeout(pollTimer);
    if (finished || !connected) return;
    pollTimer = window.setTimeout(poll, busy ? 700 : 1600);
  }

  async function poll() {
    if (finished || !connected) return;
    try {
      const data = await request("api/status");
      failedPolls = 0;
      handleStatus(data);
    } catch (error) {
      if (error.status === 410) {
        handleError(error, scene);
        return;
      }
      failedPolls += 1;
      if (failedPolls >= 3) {
        stop("电视连接已中断", "电视可能已关闭输入面板。草稿仍在，重新扫码后再发送。");
        return;
      }
    }
    schedulePoll();
  }

  function davPayload(prefix) {
    return {
      url: $(`#${prefix}-dav-url`).value.trim(),
      username: $(`#${prefix}-dav-user`).value.trim(),
      password: $(`#${prefix}-dav-password`).value,
      directory: $(`#${prefix}-dav-directory`).value.trim(),
      trustSelfSigned: $(`#${prefix}-dav-trust`).checked,
    };
  }

  function rememberDav(payload) {
    savedDav = { url: payload.url, username: payload.username, hasPassword: true };
    ["sync", "storage"].forEach((prefix) => {
      const password = $(`#${prefix}-dav-password`);
      password.value = "";
      password.placeholder = "已保存，留空沿用";
    });
  }

  function fillDav(prefix, account) {
    if (!account) return;
    $(`#${prefix}-dav-url`).value = account.url || "";
    $(`#${prefix}-dav-user`).value = account.username || "";
    $(`#${prefix}-dav-directory`).value = account.directory || "myMusic/";
    $(`#${prefix}-dav-trust`).checked = account.trustSelfSigned === true;
    if (account.hasPassword) $(`#${prefix}-dav-password`).placeholder = "已保存，留空沿用";
  }

  function updateExpiry() {
    if (!expiresAt || finished) return;
    const minutes = Math.max(1, Math.ceil((expiresAt - Date.now()) / 60000));
    // 电视搜索页的二维码一挂几个小时，按小时说
    $("#expiry").textContent = minutes > 90 ? "约 " + Math.round(minutes / 60) + " 小时后失效" : minutes + " 分钟后失效";
  }

  // ---- 点歌：正在播放、接下来、搜歌点歌（同 K 歌点歌台的问答方式，结果马上回） ----

  let queueTimer = 0;
  let queueData = null;
  let queueAt = 0;
  let queueRendered = "";
  let openKey = "";
  let results = null;
  let searching = false;

  function iconNode(name) {
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    svg.setAttribute("class", "icon");
    svg.setAttribute("aria-hidden", "true");
    const use = document.createElementNS("http://www.w3.org/2000/svg", "use");
    use.setAttribute("href", "#" + name);
    svg.append(use);
    return svg;
  }

  function node(tag, className, text) {
    const element = document.createElement(tag);
    if (className) element.className = className;
    if (text !== undefined) element.textContent = text;
    return element;
  }

  function clock(ms) {
    const total = Math.max(0, Math.floor((ms || 0) / 1000));
    const minutes = Math.floor(total / 60);
    const seconds = total % 60;
    return minutes + ":" + String(seconds).padStart(2, "0");
  }

  /** 同步问答：成功返回数据，失败弹一句原因返回 null；二维码过期整页停下。 */
  async function ask(path, payload, timeout = 12000) {
    if (finished || !connected) return null;
    try {
      const data = await request(path, { method: "POST", headers: JSON_HEADERS, body: JSON.stringify(payload), timeout });
      if (data.message) toast(data.message);
      return data;
    } catch (error) {
      if (error.status === 410) {
        stop("二维码已过期", "回电视重新扫码。");
        return null;
      }
      toast(error.message || "电视没有完成操作，请重试");
      return null;
    }
  }

  async function loadQueue() {
    window.clearTimeout(queueTimer);
    if (finished || !connected || scene !== "queue") return;
    try {
      const data = await request("api/queue");
      queueData = data;
      queueAt = Date.now();
      renderQueue();
    } catch (error) {
      if (error.status === 410) {
        stop("二维码已过期", "回电视重新扫码。");
        return;
      }
    }
    if (scene === "queue" && !finished) queueTimer = window.setTimeout(loadQueue, document.hidden ? 6000 : 2000);
  }

  function renderNow() {
    const data = queueData || {};
    const current = data.current;
    $("#q-state").textContent = current ? (data.playing ? "正在播放" : "已暂停") : "正在播放";
    $("#q-title").textContent = current ? current.name : "电视没有在放歌";
    $("#q-artist").textContent = current ? current.artist : "";
    $("#q-play-icon").setAttribute("href", data.playing ? "#i-pause" : "#i-play");
    $(".q-play", panel).setAttribute("aria-label", data.playing ? "暂停" : "播放");
    tickProgress();
  }

  function tickProgress() {
    const data = queueData || {};
    const duration = data.durationMs || 0;
    let position = data.positionMs || 0;
    if (data.playing && queueAt) position += Date.now() - queueAt;
    if (duration > 0) position = Math.min(position, duration);
    $("#q-bar").style.width = duration > 0 ? (position / duration * 100).toFixed(2) + "%" : "0";
    $("#q-pos").textContent = clock(data.current ? position : 0);
    $("#q-dur").textContent = clock(data.current ? duration : 0);
  }

  function songText(name, detail) {
    const text = node("span", "q-text");
    text.append(node("b", "", name || "未知歌曲"));
    if (detail) text.append(node("small", "", detail));
    return text;
  }

  function actionButton(iconName, label, onClick, disabled, danger) {
    const button = node("button", "q-act" + (danger ? " danger" : ""));
    button.type = "button";
    button.disabled = !!disabled;
    button.append(iconNode(iconName), node("span", "", label));
    button.addEventListener("click", onClick);
    return button;
  }

  async function queueAction(path, payload, button) {
    if (button) button.disabled = true;
    const data = await ask(path, payload);
    if (data && path !== "api/queue/move") openKey = "";
    if (button && !data) button.disabled = false;
    loadQueue();
  }

  function renderQueue() {
    renderNow();
    const data = queueData || {};
    const upcoming = data.upcoming || [];
    const signature = JSON.stringify([upcoming, data.more || 0, openKey]);
    if (signature === queueRendered) return;
    queueRendered = signature;
    const total = upcoming.length + (data.more || 0);
    $("#q-count").textContent = total ? total + " 首" : "";
    const list = $("#q-list");
    list.textContent = "";
    if (!upcoming.length) {
      list.append(node("div", "q-empty", "后面没有歌了，搜一首点上吧"));
      return;
    }
    if (openKey && !upcoming.some((song) => song.key === openKey)) openKey = "";
    upcoming.forEach((song, index) => {
      const open = song.key === openKey;
      const row = node("div", "q-row" + (open ? " open" : ""));
      const main = node("button", "q-main");
      main.type = "button";
      main.setAttribute("aria-expanded", String(open));
      main.append(node("span", "q-idx", String(index + 1)), songText(song.name, song.artist));
      main.addEventListener("click", () => {
        openKey = open ? "" : song.key;
        renderQueue();
      });
      row.append(main);
      if (open) {
        const actions = node("div", "q-actions");
        const last = index === upcoming.length - 1 && !(data.more > 0);
        actions.append(
          actionButton("i-play", "立即播放", (event) => queueAction("api/queue/play", { key: song.key }, event.currentTarget)),
          actionButton("i-totop", "下一首播放", (event) => queueAction("api/queue/move", { key: song.key, to: "next" }, event.currentTarget), index === 0),
          actionButton("i-arrup", "上移", (event) => queueAction("api/queue/move", { key: song.key, to: "up" }, event.currentTarget), index === 0),
          actionButton("i-arrdown", "下移", (event) => queueAction("api/queue/move", { key: song.key, to: "down" }, event.currentTarget), last),
          actionButton("i-delete", "删除", (event) => queueAction("api/queue/remove", { key: song.key }, event.currentTarget), false, true),
        );
        row.append(actions);
      }
      list.append(row);
    });
    if (data.more > 0) list.append(node("div", "q-more", "还有 " + data.more + " 首"));
  }

  function renderResults() {
    const block = $("#q-results-block");
    const list = $("#q-results");
    list.textContent = "";
    if (!searching && !results) {
      block.hidden = true;
      return;
    }
    block.hidden = false;
    if (searching) {
      list.append(node("div", "q-empty", "正在搜索…"));
      return;
    }
    if (!results.length) {
      list.append(node("div", "q-empty", "没有搜到，换个关键词试试"));
      return;
    }
    results.forEach((result) => {
      const row = node("div", "q-row");
      const main = node("div", "q-main");
      const detail = [result.artist, result.source, result.instrumental ? "伴奏版" : ""].filter(Boolean).join(" · ");
      main.append(songText(result.name, detail));
      if (result.queued) {
        const done = node("span", "q-done");
        done.append(iconNode("i-check"), node("span", "", "已点"));
        main.append(done);
      } else {
        const next = node("button", "q-icon");
        next.type = "button";
        next.setAttribute("aria-label", "下一首播放：" + result.name);
        next.append(iconNode("i-totop"));
        next.addEventListener("click", () => orderResult(result, true, next));
        const add = node("button", "q-add");
        add.type = "button";
        add.setAttribute("aria-label", "点歌：" + result.name);
        add.append(iconNode("i-add"), node("span", "", "点歌"));
        add.addEventListener("click", () => orderResult(result, false, add));
        main.append(next, add);
      }
      row.append(main);
      list.append(row);
    });
  }

  async function orderResult(result, next, button) {
    if (button.disabled) return;
    button.disabled = true;
    const data = await ask("api/queue/order", { id: result.id, next });
    if (data) {
      result.queued = true;
      renderResults();
      loadQueue();
    } else {
      button.disabled = false;
    }
  }

  async function searchSongs(event) {
    event.preventDefault();
    const query = $("#q-query").value.trim();
    if (!query || searching) return;
    $("#q-query").blur();
    searching = true;
    renderResults();
    const data = await ask("api/queue/search", { q: query }, 25000);
    searching = false;
    results = data ? (data.results || []) : null;
    renderResults();
  }

  // ---- 设置：电视上的设置按分区列出来，开关、单选、滑块就地改 ----

  const SECTION_ICONS = {
    "外观": "i-palette", "播放页": "i-play", "播放与换源": "i-swap", "播放上报": "i-chart", "均衡器": "i-eq",
    "K 歌": "i-mic", "音乐源": "i-tune", "搜索与浏览": "i-search", "音乐库同步": "i-cloud", "本地音乐": "i-music",
    "存储": "i-storage", "关于与更新": "i-info",
  };
  // App 设置页的顺序；# 开头的是原来就有的表单页
  const APP_ORDER = ["外观", "播放页", "播放与换源", "播放上报", "均衡器", "K 歌", "音乐源", "#source", "搜索与浏览",
    "#signer", "音乐库同步", "本地音乐", "存储", "关于与更新"];
  const formRows = {};
  let settingsData = null;
  let sectionTitle = "";
  let openSetting = "";
  let refreshTimer = 0;

  async function loadSettings() {
    if (allSettings) {
      try {
        const fresh = await request("api/settings");
        // 改完稍后重读时多半没变化，别重画打断正在拖的滑块
        if (scene === "section" && JSON.stringify(fresh) === JSON.stringify(settingsData)) return;
        settingsData = fresh;
      } catch (error) {
        if (error.status === 410) {
          stop("二维码已过期", "回电视重新扫码。");
          return;
        }
        toast(error.message || "读不到电视设置，请重试");
      }
    }
    if (scene === "settings") renderSettingsHome();
    if (scene === "section") renderSection();
  }

  function sectionNamed(title) {
    return ((settingsData && settingsData.sections) || []).find((section) => section.title === title) || null;
  }

  function navRow(title, iconName, onClick) {
    const row = node("button", "p-setting");
    row.type = "button";
    const iconBox = node("span", "p-setting-icon");
    iconBox.append(iconNode(iconName));
    const text = node("span", "p-setting-text");
    text.append(node("b", "", title));
    const chevron = iconNode("i-chevron");
    chevron.setAttribute("class", "icon p-chevron");
    row.append(iconBox, text, chevron);
    row.addEventListener("click", onClick);
    return row;
  }

  function renderSettingsHome() {
    const list = $("#settings-list");
    list.textContent = "";
    const sections = (settingsData && settingsData.sections) || [];
    const seen = new Set();
    const addSection = (section) => {
      seen.add(section.title);
      list.append(navRow(section.title, SECTION_ICONS[section.title] || "i-settings", () => openSection(section.title)));
    };
    APP_ORDER.forEach((entry) => {
      if (entry.startsWith("#")) {
        const row = formRows[entry.slice(1)];
        if (row) list.append(row);
        return;
      }
      const section = sectionNamed(entry);
      if (section) addSection(section);
      // 没连同步时没有开关可改，这一行直接进连接表单；本地音乐分区里带 WebDAV 入口，没有分区时单列
      else if (entry === "音乐库同步" && formRows.sync) list.append(formRows.sync);
      else if (entry === "本地音乐" && formRows.storage) list.append(formRows.storage);
    });
    sections.filter((section) => !seen.has(section.title) && !APP_ORDER.includes(section.title)).forEach(addSection);
  }

  function openSection(title) {
    sectionTitle = title;
    openSetting = "";
    pushScene("section");
    renderSection();
  }

  function scheduleSettingsRefresh() {
    // 有的项改了会让别的项出现或消失（比如开切歌过渡才有「方式」），稍后重读一遍
    window.clearTimeout(refreshTimer);
    refreshTimer = window.setTimeout(() => { if (scene === "section") loadSettings(); }, 600);
  }

  async function writeSetting(item, value, holder) {
    if (holder) holder.classList.add("busy");
    const data = await ask("api/settings", { id: item.id, value });
    if (holder) holder.classList.remove("busy");
    if (data && data.ok) {
      item.value = data.value;
      item.display = data.display;
      openSetting = item.kind === "slider" ? openSetting : "";
      renderSection();
      scheduleSettingsRefresh();
      return true;
    }
    renderSection();
    return false;
  }

  function trimNumber(value, decimals) {
    const fixed = Number(value).toFixed(Math.max(0, decimals || 0));
    return decimals > 0 ? String(Number(fixed)) : fixed;
  }

  function localDisplay(item, value) {
    if (item.minLabel && Math.abs(value - item.min) < 1e-9) return item.minLabel;
    return trimNumber(value, item.decimals) + (item.unit || "");
  }

  function switchRow(item) {
    const row = node("label", "s-row s-switch");
    const input = document.createElement("input");
    input.type = "checkbox";
    input.setAttribute("role", "switch");
    input.checked = item.value === true;
    row.append(node("span", "s-title", item.title), input, node("span", "p-switch-track"));
    input.addEventListener("change", () => writeSetting(item, input.checked, row));
    return row;
  }

  function expandRow(item, holder) {
    const row = node("button", "s-row");
    row.type = "button";
    row.setAttribute("aria-expanded", String(openSetting === item.id));
    const caret = iconNode("i-down");
    caret.setAttribute("class", "icon s-caret");
    row.append(node("span", "s-title", item.title), node("span", "s-value", item.display || ""), caret);
    row.addEventListener("click", () => {
      openSetting = openSetting === item.id ? "" : item.id;
      renderSection();
    });
    holder.append(row);
    return openSetting === item.id;
  }

  function choiceItem(item) {
    const holder = node("div", "s-item");
    if (!expandRow(item, holder)) return holder;
    const options = node("div", "s-options");
    (item.options || []).forEach((option) => {
      const chip = node("button", "p-chip");
      chip.type = "button";
      chip.setAttribute("aria-pressed", String(option.value === item.value));
      if (option.color) {
        const dot = node("span", "s-dot");
        dot.style.backgroundColor = option.color;
        chip.append(dot);
      }
      chip.append(node("span", "", option.label));
      chip.addEventListener("click", () => {
        if (option.value === item.value) {
          openSetting = "";
          renderSection();
          return;
        }
        writeSetting(item, option.value, holder);
      });
      options.append(chip);
    });
    holder.append(options);
    return holder;
  }

  function stepButton(iconName, label, onClick) {
    const button = node("button", "s-step");
    button.type = "button";
    button.setAttribute("aria-label", label);
    button.append(iconNode(iconName));
    button.addEventListener("click", onClick);
    return button;
  }

  function sliderItem(item) {
    const holder = node("div", "s-item");
    if (!expandRow(item, holder)) return holder;
    const box = node("div", "s-slider");
    const range = document.createElement("input");
    range.type = "range";
    range.min = String(item.min);
    range.max = String(item.max);
    range.step = String(item.step);
    range.value = String(typeof item.value === "number" ? item.value : item.min);
    range.setAttribute("aria-label", item.title);
    const valueLabel = $(".s-value", holder);
    const clamp = (value) => Math.min(item.max, Math.max(item.min, value));
    const send = (value) => {
      const snapped = Number(trimNumber(clamp(value), item.decimals));
      if (snapped === item.value) return;
      writeSetting(item, snapped, holder);
    };
    range.addEventListener("input", () => { valueLabel.textContent = localDisplay(item, Number(range.value)); });
    range.addEventListener("change", () => send(Number(range.value)));
    box.append(
      stepButton("i-remove", "减小" + item.title, () => send(Number(range.value) - item.step)),
      range,
      stepButton("i-add", "增大" + item.title, () => send(Number(range.value) + item.step)),
    );
    holder.append(box);
    return holder;
  }

  function textItem(item) {
    const holder = node("div", "s-item");
    if (!expandRow(item, holder)) return holder;
    const box = node("form", "s-text");
    const control = node("div", "p-control");
    const input = document.createElement("input");
    input.maxLength = item.maxLength || 256;
    input.value = typeof item.value === "string" ? item.value : "";
    input.placeholder = item.placeholder || "";
    input.setAttribute("aria-label", item.title);
    control.append(input);
    const save = node("button", "p-trailing", "保存");
    save.type = "submit";
    box.append(control, save);
    box.addEventListener("submit", (event) => {
      event.preventDefault();
      writeSetting(item, input.value.trim(), holder);
    });
    holder.append(box);
    return holder;
  }

  function settingNode(item) {
    if (item.kind === "switch") return switchRow(item);
    if (item.kind === "choice") return choiceItem(item);
    if (item.kind === "slider") return sliderItem(item);
    return textItem(item);
  }

  function renderSection() {
    if (scene !== "section") return;
    $("#section-title").textContent = sectionTitle;
    const body = $("#section-body");
    body.textContent = "";
    const section = sectionNamed(sectionTitle);
    const groups = section ? section.groups || [] : [];
    groups.forEach((group) => {
      const items = group.items || [];
      // 一组只有一项、标题和组名一样时不重复写组名
      const lone = items.length === 1 && items[0].title === group.title;
      if (group.title && !lone) body.append(node("h2", "s-group", group.title));
      const card = node("div", "s-card");
      items.forEach((item) => card.append(settingNode(item)));
      if (sectionTitle === "本地音乐" && group.title === "上传") card.append(navLink("WebDAV 服务器", "storage"));
      body.append(card);
    });
    if (sectionTitle === "音乐库同步") {
      const card = node("div", "s-card");
      card.append(navLink("同步位置", "sync"));
      body.append(card);
    }
    if (!groups.length) body.append(node("div", "q-empty", "这里现在没有能在手机上改的设置"));
  }

  function navLink(title, target) {
    const row = node("button", "s-row");
    row.type = "button";
    const chevron = iconNode("i-chevron");
    chevron.setAttribute("class", "icon s-caret");
    row.append(node("span", "s-title", title), chevron);
    row.addEventListener("click", () => pushScene(target));
    return row;
  }

  $$("[data-control]", panel).forEach((button) => button.addEventListener("click", async () => {
    button.disabled = true;
    await ask("api/queue/control", { action: button.dataset.control });
    button.disabled = finished || !connected;
    loadQueue();
  }));
  $("#q-search-form").addEventListener("submit", searchSongs);
  $("#q-results-close").addEventListener("click", () => {
    results = null;
    renderResults();
  });
  window.setInterval(() => { if (scene === "queue" && queueData) tickProgress(); }, 1000);
  document.addEventListener("visibilitychange", () => { if (!document.hidden && scene === "queue") loadQueue(); });
  ["source", "sync", "storage", "signer"].forEach((name) => { formRows[name] = $(`[data-open="${name}"]`, panel); });

  $$("[data-open]", panel).forEach((button) => button.addEventListener("click", () => pushScene(button.dataset.open)));
  $("#back").addEventListener("click", goBack);
  $$("[data-tab]", panel).forEach((button) => button.addEventListener("click", () => openTab(button.dataset.tab)));
  $$("[data-target]", panel).forEach((button) => button.addEventListener("click", () => selectTarget(button.dataset.target)));
  $("#write-mode").addEventListener("click", () => {
    writeMode = writeMode === "replace" ? "append" : "replace";
    $("#write-mode span").textContent = writeMode === "replace" ? "替换原文" : "追加到末尾";
  });
  inputText.addEventListener("input", updateButtons);
  $("#clear-text").addEventListener("click", () => { inputText.value = ""; inputText.focus(); updateButtons(); });
  $("#send-text").addEventListener("click", () => post("api/input", {
    target, targetId, text: inputText.value, mode: writeMode, submit: false,
  }, "home", "send"));
  $("#send-enter").addEventListener("click", () => post("api/input", {
    target, targetId, text: inputText.value, mode: writeMode, submit: true,
  }, "home", "enter"));

  $$("[data-provider]", panel).forEach((button) => button.addEventListener("click", () => setProvider(button.dataset.provider)));
  $$("[data-source-mode]", panel).forEach((button) => button.addEventListener("click", () => setSourceMode(button.dataset.sourceMode)));
  // 上一级翻到根列表时走 roots：只有这个接口带 readable，走 folders("") 会把
  // 「这个卷读不读得了」弄丢，U 盘行又会变成能点的
  $("#tv-up").addEventListener("click", () => (tvParent ? loadTvFolders(tvParent) : loadTvRoots()));
  $("#tv-refresh").addEventListener("click", () => (tvPath ? loadTvFolders(tvPath) : loadTvRoots()));
  $("#tv-permission-retry").addEventListener("click", () => loadTvRoots());
  $("#source-file").addEventListener("change", onSourceFileChange);
  $$("[data-reveal]", panel).forEach((button) => button.addEventListener("click", () => {
    const input = document.getElementById(button.dataset.reveal);
    const reveal = input.type === "password";
    input.type = reveal ? "text" : "password";
    button.textContent = reveal ? "隐藏" : "显示";
    button.setAttribute("aria-pressed", String(reveal));
  }));
  $$("[data-preset]", panel).forEach((button) => button.addEventListener("click", () => {
    const section = button.closest(".p-scene");
    $$("[data-preset]", section).forEach((item) => item.setAttribute("aria-pressed", String(item === button)));
    const input = $(".dav-url", section);
    if (input && (!input.value.trim() || knownPresetUrls.includes(input.value.trim()))) input.value = presetUrls[button.dataset.preset];
    updateButtons();
  }));
  $$("[data-signer-mode]", panel).forEach((button) => button.addEventListener("click", () => setSignerMode(button.dataset.signerMode)));
  $("#signer-enabled").addEventListener("change", updateSigner);
  $$("input", panel).forEach((input) => input.addEventListener("input", updateButtons));
  $$("input[type=checkbox]", panel).forEach((input) => input.addEventListener("change", updateButtons));

  $("#source-form").addEventListener("submit", (event) => {
    event.preventDefault();
    // 电视文件夹：只有点列表里的脚本才导入，底部按钮藏起来了
    if (sourceMode === "tv") return;
    if (sourceMode === "phone") {
      submitSourceFile();
      return;
    }
    const url = $("#source-url").value.trim();
    if (!/^https?:\/\//i.test(url)) {
      showResult("source", "error", "地址格式不正确", "请输入以 http:// 或 https:// 开头的脚本地址。");
      return;
    }
    post("api/source", { url }, "source", "import");
  });
  $("#paste-source").addEventListener("click", async () => {
    try {
      const value = await navigator.clipboard.readText();
      if (value) {
        $("#source-url").value = value;
        updateButtons();
      } else toast("剪贴板为空，请长按输入框粘贴");
    } catch (_) {
      toast("浏览器未允许读取剪贴板，请长按输入框粘贴");
    }
  });
  $("#sync-form").addEventListener("submit", (event) => {
    event.preventDefault();
    const payload = provider === "webdav" ? { provider, ...davPayload("sync") } : {
      provider, token: $("#sync-token").value.trim(), remote: $("#sync-remote").value.trim(),
    };
    post("api/sync", payload, "sync", "connect", payload.provider === "webdav" ? payload : null);
  });
  $("#sync-test").addEventListener("click", () => post("api/sync/test", davPayload("sync"), "sync", "test"));
  $("#storage-form").addEventListener("submit", (event) => {
    event.preventDefault();
    const payload = davPayload("storage");
    post("api/storage", payload, "storage", "save", payload);
  });
  $("#storage-test").addEventListener("click", () => post("api/storage/test", davPayload("storage"), "storage", "test"));
  $("#signer-form").addEventListener("submit", (event) => {
    event.preventDefault();
    post("api/signer", {
      enabled: $("#signer-enabled").checked,
      custom: signerMode === "custom",
      url: $("#signer-url").value.trim(),
      token: $("#signer-token").value,
    }, "signer", "save");
  });

  window.addEventListener("pagehide", () => {
    window.clearTimeout(pollTimer);
    $("#sync-token").value = "";
    $("#sync-dav-password").value = "";
    $("#storage-dav-password").value = "";
    $("#signer-token").value = "";
  });
  window.addEventListener("pageshow", (event) => { if (event.persisted) schedulePoll(); });

  async function initialize() {
    try {
      const session = await request("api/session");
      $("#device-name").textContent = (session.deviceName || "电视") + " · 已连接";
      // 用剩余时长按手机自己的钟倒数：电视的钟常常不准，直接比 expiresAt 会显示「1 分钟后失效」
      // 常驻会话（手机点歌 / 手机辅助输入）不过期，电视关闭应用后失效
      expiresAt = session.persistent
        ? 0
        : (typeof session.expiresIn === "number" ? Date.now() + session.expiresIn : (session.expiresAt || 0));
      allowSearch = session.allowSearch !== false;
      allowSettings = session.allowSettings !== false;
      allowQueue = session.allowQueue === true;
      allSettings = allowSettings && session.allSettings === true;
      tabs = TABS.filter((name) => name === "home" || (name === "queue" ? allowQueue : allowSettings));
      $$("[data-tab]", panel).forEach((button) => { button.hidden = !tabs.includes(button.dataset.tab); });
      $(".p-chip[data-target=search]", panel).hidden = !allowSearch;
      setProvider(session.provider || "gist");
      setSourceMode("online");
      if (session.webdav) {
        savedDav = session.webdav;
        fillDav("sync", session.webdav);
        fillDav("storage", session.webdav);
      } else {
        ["sync", "storage"].forEach((prefix) => { $(`#${prefix}-dav-directory`).value = "myMusic/"; });
      }
      $("#signer-enabled").checked = session.signer ? session.signer.enabled !== false : true;
      $("#signer-url").value = session.signer && session.signer.url ? session.signer.url : "";
      setSignerMode(session.signer && session.signer.custom ? "custom" : "public");
      if (session.target) {
        targetId = session.target.id || "";
        targetAvailable = session.target.available === true;
        targetHasValue = session.target.hasValue === true;
        targetLabel = session.target.label || "电视输入框";
        supportsEnter = session.target.supportsEnter !== false;
      }
      // 面板根节点也带 data-target="field"，这里必须限定到按钮，否则会把整页隐藏。
      $(".p-chip[data-target=field]", panel).hidden = !targetId;
      selectTarget(targetId ? "field" : "search");
      connected = true;
      connecting.hidden = true;
      openTab(tabs.includes(session.initialScene) ? session.initialScene : "home");
      updateTargetCopy();
      updateButtons();
      if (session.persistent) $("#expiry").textContent = "应用打开期间有效，退出后失效";
      else {
        updateExpiry();
        window.setInterval(updateExpiry, 30000);
      }
      schedulePoll();
    } catch (error) {
      connecting.hidden = true;
      if (error.status === 410) stop("二维码已过期", "回电视重新打开输入面板并扫码。");
      else stop("连不上电视", "请确认手机与电视在同一网络，再重新扫码。");
    }
  }

  updateButtons();
  initialize();
})();
