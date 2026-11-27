const tabList = document.querySelector(".settings-tabs");
const tabs = Array.from(tabList.querySelectorAll("a"));
const panels = tabs.map(tab => document.getElementById(tab.hash.slice(1)));

tabList.setAttribute("role", "tablist");
for (const [index, tab] of tabs.entries()) {
  const panel = panels[index];
  tab.setAttribute("role", "tab");
  tab.setAttribute("aria-controls", panel.id);
  panel.setAttribute("role", "tabpanel");
  panel.tabIndex = 0;
}

function showTab(active) {
  for (const [index, tab] of tabs.entries()) {
    const selected = tab === active;
    tab.setAttribute("aria-selected", String(selected));
    tab.tabIndex = selected ? 0 : -1;
    panels[index].hidden = !selected;
  }
}

function showLocationTab() {
  const active = tabs.find(tab => tab.hash === location.hash)
    ?? tabs.find(tab => tab.hash === "#" + tabList.dataset.activeTab)
    ?? tabs[0];
  showTab(active);
  if (tabList.contains(document.activeElement)) {
    active.focus();
  }
}

function activate(tab) {
  if (tab.hash !== location.hash) {
    history.pushState(null, "", tab.hash);
  }
  showTab(tab);
}

tabList.addEventListener("click", event => {
  const tab = event.target.closest('[role="tab"]');
  if (tab && event.button === 0
      && !event.altKey && !event.ctrlKey && !event.metaKey && !event.shiftKey) {
    event.preventDefault();
    activate(tab);
  }
});

tabList.addEventListener("keydown", event => {
  if (event.altKey || event.ctrlKey || event.metaKey) {
    return;
  }
  const current = tabs.indexOf(event.target);
  let next;
  switch (event.key) {
    case "ArrowLeft": next = (current - 1 + tabs.length) % tabs.length; break;
    case "ArrowRight": next = (current + 1) % tabs.length; break;
    case "Home": next = 0; break;
    case "End": next = tabs.length - 1; break;
    case " ": next = current; break;
    default: return;
  }
  event.preventDefault();
  activate(tabs[next]);
  tabs[next].focus();
});

window.addEventListener("hashchange", showLocationTab);
showLocationTab();
