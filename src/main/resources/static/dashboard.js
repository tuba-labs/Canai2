import { charts, ranking } from "./dashboard-charts.js";
import { dimensions, filters, pretty } from "./dashboard-filters.js";
import { exportCsv } from "./dashboard-csv.js";
import { resources } from "./dashboard-resources.js";
import { beginRequest } from "./request-progress.js";

const byId = id => document.getElementById(id);
const form = byId("selection");
const url = document.querySelector(".dashboard").dataset.url;
const hour = 3600000;
const stamp = t => new Date(t).toISOString().replace("T", " ").slice(0, 19);
const number = n => n.toLocaleString("en-US");
const money = n => n > 0 && n < .01 ? "<$0.01" : "$" + n.toFixed(2);
const duration = ms => ms < 1000 ? Math.round(ms) + " ms"
    : ms < 60000 ? (ms / 1000).toFixed(1) + " s"
    : Math.floor(ms / 60000) + " min " + Math.floor(ms / 1000 % 60) + " s";
let snapshot, selection, request, inspection;
let order = "Tokens", ascending = false;

function element(tag, text) {
  const node = document.createElement(tag);
  node.textContent = text;
  return node;
}

for (const name of dimensions) byId("group").add(new Option(name, name));

function metric(value, known, partial = false, format = number) {
  return { value: known ? value : -1, text: known ? format(value) : "Unavailable",
    note: known && partial ? "Partial" : "" };
}

function estimate(t) {
  return metric(t.usd, t.priced, t.missingTokens > 0 || t.knownCache < t.samples
      || t.priced < t.samples, money);
}

function readings(t) {
  const missing = t.missingTokens > 0;
  const cache = missing || t.knownCache < t.samples;
  return {
    "Tokens": metric(t.input + t.output, t.samples, missing),
    "Uncached input": metric(t.input - t.cached, t.knownCache && t.knownCache === t.samples, missing),
    "Cached input": metric(t.cached, t.knownCache, cache),
    "Output": metric(t.output, t.samples, missing),
    "Estimated USD": estimate(t),
    "Prompts": metric(t.attempts, true),
    "Distinct sessions": metric(t.sessions, t.sessionReports, t.sessionReports < t.attempts),
    "Tool calls": metric(t.tools, t.tools, t.attempts > 0),
    "Skill activations": metric(t.skills, t.skills, true),
    "Failed attempts": metric(t.failed, t.attempts),
    "Agent runtime": metric(t.elapsed, t.timed, t.timed < t.attempts, duration),
    "Worker queue / ticket": metric(t.queue / t.tickets, t.tickets, false, duration),
    "Merge queue": metric(t.merge, t.merges, false, duration),
    "Resource wait": metric(t.resource, t.resourceReports, t.resourceReports < t.attempts, duration)
  };
}

function totals(t) {
  const data = readings(t);
  data["Prompts"].note = "Including retries";
  if (t.tickets) data["Worker queue / ticket"].note = number(t.tickets) + (t.tickets === 1 ? " ticket" : " tickets");
  if (t.resourceReports && !data["Resource wait"].note) data["Resource wait"].note = "Within runtime";
  if (t.tools) data["Tool calls"].note = [data["Tool calls"].note, snapshot.toolFailures + " failed"].filter(Boolean).join(" · ");
  byId("totals").replaceChildren();
  for (const [name, item] of Object.entries(data)) {
    const cell = document.createElement("div");
    const amount = element("dd", item.text);
    if (item.value < 0) amount.className = "unknown";
    cell.append(element("dt", name), amount, element("small", item.note));
    byId("totals").append(cell);
  }
}

function dreaming() {
  const runs = snapshot.dreaming;
  const body = byId("dream-history");
  body.replaceChildren();
  byId("dreaming").hidden = false;
  byId("dream-empty").hidden = runs.length > 0;
  byId("dream-runs").hidden = !runs.length;
  if (!runs.length) return;

  function cost(usage) {
    const {text, note} = estimate(usage);
    return note ? text + " (partial)" : text;
  }

  byId("dream-cost").textContent = "Estimated USD: " + cost(snapshot.groups["Work type"].DREAMING);
  byId("dream-count").textContent = number(runs.length) + (runs.length === 1 ? " run" : " runs");
  byId("dream-latest").textContent = "Last started " + stamp(runs[0].start) + " UTC";
  for (const run of runs) {
    const row = body.insertRow();
    for (const value of [stamp(run.start), stamp(run.end), run.failed ? "Failed" : "Completed", cost(run)]) {
      row.insertCell().textContent = value;
    }
  }
}

function percentage(count, comparable) {
  const rate = 100 * count / comparable;
  if (rate > 0 && rate < .1) return "<0.1%";
  if (rate > 99.9 && rate < 100) return ">99.9%";
  return number(Math.round(rate * 10) / 10) + "%";
}

function recommendations(report) {
  const body = byId("recommendation-rows");
  body.replaceChildren();
  const table = body.parentElement;
  byId("recommendations").hidden = false;
  const message = byId("recommendation-empty");
  message.textContent = report ? "No comparable decisions in this period."
      : "Interview results unavailable. Press Refresh to retry.";
  message.hidden = report && (report.total.agreed > 0 || report.total.disagreed > 0);
  table.hidden = !report || (!message.hidden && !report.total.skipped && !report.total.alternatives);
  if (table.hidden) return;
  const {total, investigation, needsInput} = report;
  const columns = table.tHead.rows[0].cells;
  for (const [name, counts] of [["Board total", total], ["Investigation", investigation],
    ["Needs input", needsInput]]) {
    const row = body.insertRow();
    const heading = element("th", name);
    heading.scope = "row";
    row.append(heading);
    const {agreed, disagreed, skipped, alternatives} = counts;
    const comparable = agreed + disagreed;
    function add(count, showRate = false) {
      const cell = row.insertCell();
      cell.dataset.label = columns[cell.cellIndex].textContent;
      cell.textContent = number(count);
      if (showRate && comparable) {
        cell.append(element("span", " (" + percentage(count, comparable) + ")"));
      }
    }
    add(agreed, true);
    add(disagreed, true);
    add(comparable);
    add(skipped);
    add(alternatives);
  }
}

function breakdown() {
  const group = byId("group").value;
  const rows = Object.entries(snapshot.groups[group] || {}).map(([name, t]) => ({
    Name: { value: name, text: ["Work type", "Effort"].includes(group) ? pretty(name) : name },
    ...readings(t)
  }));
  const table = byId("breakdown");
  table.replaceChildren();
  if (!rows.length) return;
  const head = table.createTHead().insertRow();
  for (const key of Object.keys(rows[0])) {
    const cell = document.createElement("th");
    const label = key === "Name" ? group : key;
    const button = element("button", label + (order === key ? (ascending ? " ↑" : " ↓") : ""));
    if (order === key) cell.setAttribute("aria-sort", ascending ? "ascending" : "descending");
    button.onclick = () => {
      ascending = order === key ? !ascending : key === "Name";
      order = key;
      breakdown();
      headFocus(key);
    };
    button.dataset.column = key;
    cell.append(button);
    head.append(cell);
  }
  function headFocus(key) {
    table.querySelector('[data-column="' + key + '"]').focus();
  }
  rows.sort((a, b) => (ascending ? 1 : -1) * (order === "Name"
      ? a.Name.text.localeCompare(b.Name.text) : a[order].value - b[order].value));
  const body = table.createTBody();
  for (const row of rows) {
    const tr = body.insertRow();
    for (const item of Object.values(row)) {
      tr.insertCell().textContent = item.value < 0 ? "—" : item.text + (item.note ? " *" : "");
    }
  }
}

async function inspect() {
  inspection?.abort();
  const table = byId("details");
  table.replaceChildren();
  const status = byId("detail-status");
  const selected = byId("hour").value;
  status.textContent = "Loading…";
  const params = new URLSearchParams(selection);
  params.set("from", Math.max(+selected, snapshot.from));
  params.set("to", Math.min(+selected + hour, snapshot.to));
  const controller = new AbortController();
  inspection = controller;
  const finish = beginRequest();
  try {
    const response = await fetch(url + "/executions?" + params, {signal: controller.signal, cache: "no-store"});
    if (!response.ok) throw Error();
    const executions = await response.json();
    if (controller.signal.aborted) return;
    status.textContent = executions.length ? "Whole attempts · Times in UTC" : "No attempts found.";
    const head = table.createTHead().insertRow();
    for (const name of ["Attempt", "Ticket", "Started", "Completed", "Work type", "Model", "Tokens", "Reporting", "Runtime", "Outcome"]) {
      head.append(element("th", name));
    }
    const body = table.createTBody();
    for (const item of executions) {
      const row = body.insertRow();
      const id = row.insertCell();
      id.textContent = item.id.slice(0, 8);
      id.title = item.id;
      const ticket = row.insertCell();
      if (item.ticket) {
        const link = element("a", item.ticket);
        link.href = url.replace(/dashboard$/, "tickets/") + encodeURIComponent(item.ticket);
        ticket.append(link);
      } else ticket.textContent = "—";
      for (const value of [stamp(item.start), stamp(item.end), pretty(item.dimensions.work),
          item.dimensions.model, item.tokens == null ? "—" : number(item.tokens),
          item.tokens == null ? "Unavailable" : item.incremental ? "Incremental" : "Completion",
          item.elapsed == null ? "—" : duration(item.elapsed), item.failed ? "Failed" : "Completed"]) {
        row.insertCell().textContent = value;
      }
    }
  } catch (error) {
    if (error.name !== "AbortError") status.textContent = "Execution details unavailable.";
  } finally {
    finish();
  }
}

function showExecutions() {
  const hours = byId("hour");
  hours.replaceChildren();
  for (const time of snapshot.executions.toReversed()) {
    const start = stamp(Math.max(time, snapshot.from));
    const end = stamp(Math.min(time + hour, snapshot.to)).slice(11);
    hours.add(new Option(start + " – " + end, time));
  }
  byId("executions").showModal();
  inspect();
}

function display() {
  filters(snapshot.choices, selection);
  const t = snapshot.totals;
  const notes = [snapshot.started ? "Tracking since " + stamp(snapshot.started) + " UTC"
      : "Tracking start unavailable"];
  if (snapshot.incomplete || snapshot.from < snapshot.started) notes.push("Partial history");
  if (t.missingTokens) notes.push(number(t.missingTokens)
      + (t.missingTokens === 1 ? " attempt" : " attempts") + " without token measurements");
  if (t.samples && t.priced < t.samples) notes.push("Incomplete pricing");
  if (t.samples > t.knownCache) notes.push("Unknown cache split estimated at input rates");
  byId("snapshot").textContent = "Snapshot " + stamp(snapshot.at) + " UTC";
  byId("coverage").textContent = notes.join(" · ");
  const empty = !Object.keys(snapshot.groups).length;
  dreaming();
  recommendations(snapshot.recommendations);
  resources(snapshot);
  byId("totals").hidden = empty;
  byId("results").hidden = empty;
  byId("status").textContent = !empty ? "" : snapshot.incomplete ? "Usage data unavailable."
      : "No AI usage recorded for this selection. Skill measurements unavailable.";
  if (empty) return;
  byId("export").disabled = false;
  totals(t);
  charts(snapshot);
  for (const id of ["tools", "internal", "skills"]) ranking(byId(id), snapshot[id]);
  breakdown();
  byId("inspect").hidden = !snapshot.executions.length;
}

async function refresh() {
  request?.abort();
  inspection?.abort();
  const custom = form.elements.range.value === "custom";
  byId("custom").hidden = !custom;
  for (const input of byId("custom").querySelectorAll("input")) input.disabled = !custom;
  const params = new URLSearchParams(new FormData(form));
  if (custom) {
    for (const key of ["from", "to"]) params.set(key, form.elements[key].valueAsNumber);
  }
  const controller = new AbortController();
  request = controller;
  byId("export").disabled = true;
  byId("results").hidden = true;
  byId("dreaming").hidden = true;
  byId("recommendations").hidden = true;
  byId("resources").hidden = true;
  byId("totals").hidden = true;
  byId("snapshot").textContent = "";
  byId("coverage").textContent = "";
  byId("status").textContent = "Loading usage…";
  const finish = beginRequest();
  try {
    const response = await fetch(url + "/snapshot?" + params, {signal: controller.signal, cache: "no-store"});
    if (response.status === 400) throw new RangeError();
    if (!response.ok) throw Error();
    const next = await response.json();
    if (request !== controller) return;
    snapshot = next;
    selection = params;
    display();
  } catch (error) {
    if (controller.signal.aborted) return;
    byId("status").textContent = error instanceof RangeError
        ? "Select a valid UTC range of up to one year." : "Usage unavailable. Press Refresh to retry.";
  } finally {
    finish();
  }
}

form.elements.from.value = new Date(Date.now() - 24 * hour).toISOString().slice(0, 16);
form.elements.to.value = new Date(Date.now() + 60000).toISOString().slice(0, 16);
form.onchange = refresh;
form.onsubmit = event => { event.preventDefault(); refresh(); };
byId("refresh").onclick = refresh;
byId("export").onclick = () => exportCsv(snapshot, selection, readings);
byId("inspect").onclick = showExecutions;
byId("close").onclick = () => byId("executions").close();
byId("executions").onclose = () => inspection?.abort();
byId("group").onchange = breakdown;
byId("hour").onchange = inspect;
refresh();
