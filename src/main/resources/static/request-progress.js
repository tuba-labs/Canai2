let pending = 0;
let timer;
let bar;

function show() {
  bar = document.createElement("div");
  bar.className = "request-progress";
  bar.setAttribute("role", "progressbar");
  bar.setAttribute("aria-label", "Request in progress");
  // Keep the strip visible above modal dialogs without moving focus.
  bar.popover = "manual";
  document.body.append(bar);
  bar.showPopover?.();
}

function finish() {
  if (--pending) return;
  clearTimeout(timer);
  bar?.remove();
  bar = null;
}

// One timer for overlapping foreground work. Fast requests never touch the DOM.
export function beginRequest() {
  if (++pending === 1) timer = setTimeout(show, 180);
  return finish;
}

export function withProgress(request) {
  const done = beginRequest();
  return request.finally(done);
}

// Native report and refresh navigation has no fetch promise. Stop the delayed strip
// on departure (including bfcache), a cancelled navigation or an explicit Cancel.
let navigation;
export function trackNavigation(cancel, restore) {
  if (cancel && navigation?.cancel === cancel) return false;
  navigation?.finish();
  const done = beginRequest();
  const controller = new AbortController();
  const { signal } = controller;
  const timer = cancel && setTimeout(() => { cancel.hidden = false; }, 180);
  function finish() {
    if (signal.aborted) return;
    controller.abort();
    clearTimeout(timer);
    if (cancel) {
      const focused = cancel === document.activeElement;
      cancel.hidden = true;
      if (focused) restore?.();
    }
    navigation = null;
    done();
  }
  navigation = { cancel, finish };
  window.addEventListener("pagehide", finish, { signal });
  window.navigation?.addEventListener("navigateerror", finish, { signal });
  window.navigation?.addEventListener("navigate", event => {
    event.signal.addEventListener("abort", finish, { signal });
  }, { once: true, signal });
  window.addEventListener("keydown", event => {
    if (event.key === "Escape" && !document.querySelector(":modal")) finish();
  }, { signal });
  cancel?.addEventListener("click", () => {
    window.stop();
    finish();
  }, { signal });
  return true;
}
