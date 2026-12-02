// The page of the rego4k debugger. It sends the commands to the API of the server (see Debugger.kt), and shows each
// snapshot: the current step in the source, the bindings, the read path in the input or the data, the output document,
// the trace and the result. It has no dependencies and no build step.

const EXAMPLE = {
  files: [{
    name: "policy.rego",
    text: `package app

default allow := false

allow if {
\tsome role in input.user.roles
\trole in data.admins
}

deny contains msg if {
\tsome item in input.items
\titem.price > 100
\tmsg := sprintf("item %s costs too much", [item.id])
}
`,
  }],
  query: "data.app",
  input: `{"user": {"roles": ["dev", "admin"]}, "items": [{"id": "a", "price": 5}, {"id": "b", "price": 500}]}`,
  data: `{"admins": ["admin"]}`,
};

const $ = (id) => document.getElementById(id);
const state = load();
let active = 0;
let snapshot = null;        // the last snapshot of the session, or null when the page edits
let documents = null;       // the input and the data of the session
let lastLocation = null;    // the location of the last step that has one
const breakpoints = new Set();   // "file:row"

// --- Storage: a convenience for one browser. The page works without it. -----------------------------------------

function load() {
  try {
    const saved = JSON.parse(localStorage.getItem("rego4k-debugger"));
    if (saved && Array.isArray(saved.files) && saved.files.length > 0) return saved;
  } catch (e) { /* no storage: use the example */ }
  return structuredClone(EXAMPLE);
}

function save() {
  try { localStorage.setItem("rego4k-debugger", JSON.stringify(state)); } catch (e) { /* no storage */ }
}

// --- The API ---------------------------------------------------------------------------------------------------

// The requests go to the server one after the other, in the order of the clicks. Thus a command that comes after a
// click on a breakpoint sees the new breakpoint.
let requests = Promise.resolve();

function api(method, path, body) {
  const response = requests.then(() => request(method, path, body));
  requests = response.catch(() => {});
  return response;
}

async function request(method, path, body) {
  const response = await fetch(path, { method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
  if (response.status === 204) return null;
  const json = await response.json();
  if (!response.ok) throw new Error(json.error);
  return json;
}

function breakpointList() {
  return [...breakpoints].map((b) => {
    const at = b.lastIndexOf(":");
    return { file: b.slice(0, at), row: Number(b.slice(at + 1)) };
  });
}

async function start() {
  readEditors();
  try {
    const modules = Object.fromEntries(state.files.map((f) => [f.name, f.text]));
    const first = await api("POST", "/api/sessions", {
      modules, query: state.query, input: state.input, data: state.data, breakpoints: breakpointList(),
    });
    documents = { input: first.input, data: first.data };
    lastLocation = null;
    show(first);
  } catch (e) {
    showError(e.message);
  }
}

async function command(name) {
  if (!snapshot || snapshot.status !== "paused") return;
  try {
    show(await api("POST", "/api/commands", { command: name }));
  } catch (e) {
    showError(e.message);
  }
}

async function toggleBreakpoint(file, row) {
  const key = `${file}:${row}`;
  if (breakpoints.has(key)) breakpoints.delete(key); else breakpoints.add(key);
  renderCode();
  if (snapshot && snapshot.status === "paused") {
    try { await api("PUT", "/api/breakpoints", breakpointList()); } catch (e) { showError(e.message); }
  }
}

async function edit() {
  if (snapshot && snapshot.status === "paused") await command("stop");
  snapshot = null;
  render();
}

// --- The editors -----------------------------------------------------------------------------------------------

function readEditors() {
  if (snapshot) return;
  state.files[active].text = $("editor").value;
  state.query = $("query").value;
  state.input = $("input").value;
  state.data = $("data").value;
  save();
}

function renderTabs() {
  const tabs = $("tabs");
  tabs.replaceChildren();
  state.files.forEach((file, i) => {
    const tab = document.createElement("button");
    tab.textContent = file.name;
    tab.className = i === active ? "active" : "";
    tab.onclick = () => { readEditors(); active = i; render(); };
    tab.ondblclick = () => {
      if (snapshot) return;
      const name = prompt("The name of the module", file.name);
      if (name) { file.name = name; save(); renderTabs(); }
    };
    tabs.append(tab);
  });
  if (!snapshot) {
    const add = document.createElement("button");
    add.textContent = "+";
    add.title = "Add a module";
    add.onclick = () => {
      readEditors();
      state.files.push({ name: `module${state.files.length + 1}.rego`, text: "package app\n" });
      active = state.files.length - 1;
      save();
      render();
    };
    tabs.append(add);
    if (state.files.length > 1) {
      const remove = document.createElement("button");
      remove.textContent = "−";
      remove.title = "Remove this module";
      remove.onclick = () => { state.files.splice(active, 1); active = 0; save(); render(); };
      tabs.append(remove);
    }
  }
}

// --- The source with the current step --------------------------------------------------------------------------

function renderCode() {
  const file = state.files[active];
  const code = $("code");
  code.replaceChildren();
  const here = lastLocation && lastLocation.file === file.name ? lastLocation : null;
  file.text.split("\n").forEach((text, i) => {
    const row = i + 1;
    const line = document.createElement("div");
    line.className = "line";
    if (breakpoints.has(`${file.name}:${row}`)) line.classList.add("breakpoint");
    const number = document.createElement("span");
    number.className = "number";
    number.textContent = row;
    number.title = "Toggle a breakpoint";
    number.onclick = () => toggleBreakpoint(file.name, row);
    const content = document.createElement("span");
    content.className = "text";
    if (here && here.row === row) {
      line.classList.add("current");
      const start = here.col - 1;
      const length = Math.max(1, here.text.split("\n")[0].length);
      const mark = document.createElement("span");
      mark.className = "mark";
      mark.textContent = text.slice(start, start + length);
      content.append(text.slice(0, start), mark, text.slice(start + length));
    } else {
      content.textContent = text || " ";
    }
    line.append(number, content);
    code.append(line);
  });
  const current = code.querySelector(".current");
  if (current) current.scrollIntoView({ block: "nearest" });
}

// --- JSON trees with a highlighted path ------------------------------------------------------------------------

function startsWith(path, prefix) {
  return prefix !== null && prefix.length <= path.length && prefix.every((key, i) => key === path[i]);
}

function renderTree(element, value, hit, changed) {
  element.replaceChildren();
  const row = (depth, key, text, path) => {
    const div = document.createElement("div");
    div.className = "row";
    if (startsWith(path, hit)) div.classList.add("hit");
    if (startsWith(path, changed)) div.classList.add("changed");
    div.append("  ".repeat(depth));
    if (key !== null) {
      const span = document.createElement("span");
      span.className = "key";
      span.textContent = JSON.stringify(key);
      div.append(span, ": ");
    }
    div.append(text);
    element.append(div);
  };
  const walk = (v, path, key, depth, last) => {
    const comma = last ? "" : ",";
    const collection = Array.isArray(v) ? "[]" : v !== null && typeof v === "object" ? "{}" : null;
    if (collection === null) return row(depth, key, JSON.stringify(v) + comma, path);
    const entries = Array.isArray(v) ? v.map((item, i) => [i, item]) : Object.entries(v);
    if (entries.length === 0) return row(depth, key, collection + comma, path);
    row(depth, key, collection[0], path);
    entries.forEach(([k, item], i) => walk(item, [...path, k], Array.isArray(v) ? null : k, depth + 1, i === entries.length - 1));
    row(depth, null, collection[1] + comma, path);
  };
  if (value === undefined) return;
  walk(value, [], null, 0, true);
  const first = element.querySelector(".hit") || element.querySelector(".changed");
  if (first) first.scrollIntoView({ block: "nearest" });
}

// --- A snapshot ------------------------------------------------------------------------------------------------

function show(next) {
  snapshot = next;
  const event = next.event;
  if (event && event.location && event.location.file !== "") {
    lastLocation = event.location;
    const i = state.files.findIndex((f) => f.name === lastLocation.file);
    if (i >= 0) active = i;
  }
  render();
}

function showError(message) {
  const status = $("status");
  status.textContent = message;
  status.className = "status error";
}

function render() {
  const debugging = snapshot !== null;
  const paused = debugging && snapshot.status === "paused";
  for (const id of ["step_into", "step_over", "step_out", "continue", "stop"]) $(id).disabled = !paused;
  $("edit").disabled = !debugging;
  $("query").readOnly = debugging;
  $("editor-pane").hidden = debugging;
  $("documents-editors").hidden = debugging;
  $("code").hidden = !debugging;
  renderTabs();
  if (!debugging) {
    $("editor").value = state.files[active].text;
    $("query").value = state.query;
    $("input").value = state.input;
    $("data").value = state.data;
    return;
  }
  renderCode();
  const status = $("status");
  status.className = snapshot.status === "failed" ? "status error" : "status";
  status.textContent = snapshot.status === "paused"
    ? `Paused at step ${snapshot.steps}: ${snapshot.event.text.replace(/^(\| )+/, "")}`
    : snapshot.status === "failed" ? `Failed after ${snapshot.steps} steps: ${snapshot.error}`
    : `${snapshot.status === "done" ? "Done" : "Stopped"} after ${snapshot.steps} steps.`;
  $("step").textContent = snapshot.event ? snapshot.event.text.replace(/^(\| )+/, "") : "";

  const bindings = $("bindings");
  bindings.replaceChildren();
  for (const [name, value] of Object.entries(snapshot.bindings)) {
    const tr = bindings.insertRow();
    tr.insertCell().textContent = name;
    tr.insertCell().textContent = JSON.stringify(value);
  }

  const read = snapshot.read;
  $("read").textContent = read ? `${read.root}${read.path.map((k) => typeof k === "number" ? `[${k}]` : `[${JSON.stringify(k)}]`).join("")}` : "";
  renderTree($("input-tree"), documents.input === null ? undefined : documents.input, read && read.root === "input" ? read.path : null, null);
  renderTree($("data-tree"), documents.data, read && read.root === "data" ? read.path : null, null);
  renderTree($("output-tree"), snapshot.output, null, snapshot.changed);
  renderTree($("result"), snapshot.status === "done" ? snapshot.results : undefined, null, null);

  const trace = $("trace");
  trace.replaceChildren();
  snapshot.trace.forEach((line, i) => {
    const div = document.createElement("div");
    div.textContent = line;
    if (i === snapshot.trace.length - 1 && snapshot.status === "paused") div.className = "last";
    trace.append(div);
  });
  trace.scrollTop = trace.scrollHeight;
}

// --- Events ----------------------------------------------------------------------------------------------------

$("start").onclick = start;
$("edit").onclick = edit;
for (const name of ["step_into", "step_over", "step_out", "continue", "stop"]) $(name).onclick = () => command(name);
for (const id of ["editor", "query", "input", "data"]) $(id).addEventListener("change", readEditors);

document.addEventListener("keydown", (e) => {
  const keys = { F11: e.shiftKey ? "step_out" : "step_into", F10: "step_over", F8: "continue" };
  if (keys[e.key]) { e.preventDefault(); command(keys[e.key]); }
  if (e.key === "Enter" && (e.ctrlKey || e.metaKey)) { e.preventDefault(); start(); }
});

render();
