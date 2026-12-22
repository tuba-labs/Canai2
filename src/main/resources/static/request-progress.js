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
