import { withProgress } from "./request-progress.js";

const nav = document.querySelector(".settings-tabs");
const tabList = nav.matches('[role="tablist"]');
const tabs = [...nav.querySelectorAll("[data-tab]")];
const panels = [...document.querySelectorAll("[data-settings-panel]")];
const input = document.getElementById("settings-search");
const clear = document.getElementById("clear-filter");
const results = document.getElementById("settings-results");
const list = results.querySelector("ul");
const message = results.querySelector("[role=status]");
const entries = [];
const loaded = new Set();
let loading;

function index(panel) {
  const tab = tabs.find(link => link.dataset.tab === panel.dataset.settingsPanel);
  if (!tab || loaded.has(tab.dataset.tab)) return;
  loaded.add(tab.dataset.tab);
  if (panel.isConnected && (panel.matches(".template-page") || panel.querySelector("#prompt-type"))) {
    tab.search = location.search;
  }
  for (const option of panel.querySelectorAll("option[data-search-activity]")) {
    const url = new URL(tab.href);
    url.searchParams.set("type", option.value);
    url.hash = option.closest("select").id;
    const title = option.textContent.trim();
    entries.push({tab, title, group: "Activity", url,
      text: [title, title.replaceAll("-", " ")].join(" ").toLowerCase()});
  }
  for (const row of panel.querySelectorAll(".settings-row")) {
    const label = row.querySelector(
        ":is(label, span, dt, h2).settings-label, [data-search-label]");
    if (!label) continue;
    const title = label.textContent.trim().replace(/\s+/g, " ");
    const section = row.closest(".settings-group");
    const group = section?.querySelector("h2")?.textContent.trim() || section?.ariaLabel || "";
    const engine = row.closest(".engine-settings")?.querySelector(".settings-label")?.textContent;
    const descriptions = [...row.querySelectorAll("[data-search-description]"),
      ...section?.querySelectorAll(":scope > [data-search-description]") || []];
    const notes = descriptions.map(note => {
      const copy = note.cloneNode(true);
      copy.querySelectorAll("[data-search-exclude], input, select, textarea, pre").forEach(el => el.remove());
      return copy.textContent;
    });
    const id = row.id || label.htmlFor || label.id ||
        "setting-" + tab.dataset.tab + "-" + title.toLowerCase().replace(/[^a-z0-9]+/g, "-");
    if (!row.id && !label.id && !label.htmlFor) row.id = id;
    const url = new URL(tab.href);
    if (panel.isConnected && url.pathname === location.pathname) url.search = location.search;
    url.hash = id;
    entries.push({tab, title: engine && engine !== title ? engine + " · " + title : title, group, url,
      text: [tab.textContent, group, engine, title, ...notes].join(" ").replace(/\s+/g, " ").toLowerCase()});
  }
}

function selected() {
  const target = document.getElementById(decodeURIComponent(location.hash.slice(1)));
  return target?.closest("[data-settings-panel]")?.dataset.settingsPanel ||
      nav.dataset.activeTab;
}

function render() {
  const query = input.value.trim().toLowerCase();
  const active = selected();
  for (const panel of panels) panel.hidden = !!query || active !== panel.dataset.settingsPanel;
  const matches = query ? entries.filter(entry => entry.text.includes(query)) : [];
  for (const tab of tabs) {
    const isActive = tab.dataset.tab === active;
    if (tabList) {
      tab.setAttribute("aria-selected", String(isActive));
      tab.tabIndex = isActive ? 0 : -1;
    } else if (isActive) {
      tab.setAttribute("aria-current", "page");
    } else {
      tab.removeAttribute("aria-current");
    }
    const count = matches.filter(entry => entry.tab === tab).length;
    if (count) tab.dataset.matches = count;
    else delete tab.dataset.matches;
  }
  results.hidden = !query;
  clear.hidden = !input.value;
  list.replaceChildren();
  if (!query) return;
  message.textContent = matches.length === 1 ? "1 matching setting" :
      matches.length ? matches.length + " matching settings" :
      loading ? "Searching settings…" : "No matching settings";
  if (!loading && loaded.size < tabs.length) message.textContent += " · Some tabs could not be searched";
  for (const {tab, title, group, url} of matches) {
    const link = document.createElement("a");
    link.href = url;
    link.textContent = [tab.textContent, group, title].filter(Boolean).join(" › ");
    const item = document.createElement("li");
    item.append(link);
    list.append(item);
  }
}

async function loadTabs() {
  const pages = new Set(tabs.filter(tab => !loaded.has(tab.dataset.tab))
      .map(tab => tab.href.split("#")[0]));
  await Promise.allSettled([...pages].map(async url => {
    const response = await fetch(url, {headers: {Accept: "text/html"}});
    if (!response.ok) return;
    const template = document.createElement("template");
    template.innerHTML = await response.text();
    template.content.querySelectorAll("[data-settings-panel]").forEach(index);
  }));
}

function filter() {
  if (input.value.trim() && !loading && loaded.size < tabs.length) {
    loading = withProgress(loadTabs()).finally(() => { loading = null; render(); });
  }
  render();
}

function navigate(event) {
  const link = event.target.closest("a");
  if (!link || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey || event.button !== 0) return;
  const target = document.getElementById(decodeURIComponent(link.hash.slice(1)));
  const tab = link.dataset.tab || entries.find(entry => entry.url.href === link.href)?.tab.dataset.tab;
  if (!panels.some(panel => panel.dataset.settingsPanel === tab)) return;
  if (link.search !== location.search && !link.dataset.tab) return;
  event.preventDefault();
  if (location.href !== link.href) history.pushState(null, "", link.href);
  input.value = "";
  render();
  if (!link.dataset.tab) target?.scrollIntoView({block: "center"});
  if (!link.dataset.tab && target) {
    if (!target.matches("input, select, button, textarea, a")) target.tabIndex = -1;
    target.focus({preventScroll: true});
  }
}

panels.forEach(index);
if (tabList) {
  for (const tab of tabs) {
    tab.setAttribute("role", "tab");
    tab.setAttribute("aria-controls", tab.dataset.tab);
  }
  for (const panel of panels) {
    panel.setAttribute("role", "tabpanel");
    panel.tabIndex = 0;
  }
}
input.closest(".settings-filter").hidden = false;
input.addEventListener("input", filter);
clear.addEventListener("click", () => { input.value = ""; render(); input.focus(); });
nav.addEventListener("click", navigate);
results.addEventListener("click", navigate);
nav.addEventListener("keydown", event => {
  const current = tabs.indexOf(event.target);
  if (current < 0 || event.ctrlKey || event.metaKey || event.altKey) return;
  const index = {ArrowLeft: (current + tabs.length - 1) % tabs.length,
    ArrowRight: (current + 1) % tabs.length, Home: 0, End: tabs.length - 1}[event.key];
  if (index !== undefined) {
    event.preventDefault();
    if (tabList) tabs[index].click();
    tabs[index].focus();
  }
  if (event.key === " ") { event.preventDefault(); event.target.click(); }
});
window.addEventListener("hashchange", () => {
  render();
  if (tabList && nav.contains(document.activeElement)) {
    nav.querySelector('[aria-selected="true"]')?.focus();
  }
});
window.addEventListener("popstate", () => { input.value = ""; render(); });
render();
