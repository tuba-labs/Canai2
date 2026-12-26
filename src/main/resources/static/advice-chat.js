import { disableFor } from "./button-state.js";
import { withProgress } from "./request-progress.js";

function message(author, text, html) {
  const row = document.createElement("article");
  row.className = author === "You" ? "chat-user" : "chat-answer";
  const heading = document.createElement("header");
  heading.className = "message-heading";
  const label = document.createElement("strong");
  label.textContent = author;
  heading.append(label);
  const content = document.createElement(html ? "div" : "p");
  if (html) {
    // Only escaped, URL-filtered CommonMark from MarkdownRenderer.
    content.className = "markdown-content";
    content.innerHTML = html;
  } else {
    content.textContent = text;
    if (author === "AI") content.className = "board-form-error";
  }
  row.append(heading, content);
  return row;
}

export function bindAdvice(panel, mutate) {
  const url = panel.dataset.advice;
  const history = panel.querySelector(".advice-history");
  const starters = panel.querySelector("[data-starters]");
  const input = panel.querySelector("textarea");
  const buttons = panel.querySelectorAll("[data-ask]");
  const status = panel.querySelector("[data-status]");
  const progress = panel.querySelector("progress");
  const error = panel.querySelector("[role=alert]");
  const reload = panel.querySelector("[data-reload]");
  let revision;
  let pending = false;
  let timer;

  function disableRequests(reason) {
    for (const button of buttons) disableFor(button, reason);
  }

  function show(chat) {
    if (revision !== chat.revision) {
      const rows = [];
      for (const turn of chat.history) {
        rows.push(message("You", turn.message));
        if (turn.html || turn.error) rows.push(message("AI", turn.error, turn.html));
      }
      history.replaceChildren(...rows);
      history.scrollTop = history.lastElementChild?.offsetTop ?? 0;
      revision = chat.revision;
    }
    starters.hidden = chat.running || chat.history.some(turn => turn.html);
    const estimated = Number.isInteger(chat.percent);
    progress.hidden = !chat.running;
    if (estimated) progress.value = chat.percent;
    else progress.removeAttribute("value");
    const update = chat.running
      ? (chat.status || "Thinking…") + (estimated ? " · ~" + chat.percent + "%" : "") : "";
    if (status.textContent !== update) status.textContent = update;
    disableRequests(chat.running && "Wait for the current reply before sending another message.");
    if (chat.running && panel.open) timer = setTimeout(() => refresh(), 1500);
  }

  function unavailable(reason, stale = false) {
    status.textContent = "";
    progress.hidden = true;
    error.textContent = reason;
    error.hidden = false;
    reload.hidden = stale;
    disableRequests(stale ? reason : "Advice unavailable. Reload the conversation before sending.");
  }

  // Serialize snapshots with sends. Closing the panel stops polling, never the accepted turn.
  async function refresh(button) {
    if (pending || !panel.open || button?.disabled) return;
    const custom = button && !starters.contains(button);
    const text = custom ? input.value.trim() : button?.textContent.trim();
    if (button && !text) return input.focus();
    pending = true;
    clearTimeout(timer);
    disableRequests(button ? "Sending your advice request…" : "Loading advice…");
    reload.hidden = error.hidden = true;
    if (!button && !revision) status.textContent = "Loading advice…";
    try {
      const signal = AbortSignal.timeout(15000);
      const response = button
        ? await mutate(url, {
            method: "POST", signal, progress: "Sending advice request…", trigger: button,
            body: new URLSearchParams({ ticketToken: "", message: text, revision })
          }, true)
        : await fetch(url, { cache: "no-store", redirect: "error", signal });
      if (response.status === 410 || response.status === 404) {
        unavailable("This question or error is no longer current. Reopen the ticket to review it.", true);
      } else if (response.status === 403) {
        unavailable(response.headers.get("X-Canai-Forbidden")
          || "Session changed. Reload the conversation and send your message again.");
      } else if (!response.ok) {
        unavailable(response.headers.get("content-type")?.startsWith("text/plain")
          ? await response.text() : "Advice unavailable. Reload the conversation to try again.");
      } else {
        show(await response.json());
        if (custom && input.value.trim() === text) input.value = "";
      }
    } catch {
      unavailable(button ? "Send unconfirmed. Reload the conversation before sending again."
        : "Could not load advice. Check the connection and try again.");
    } finally {
      pending = false;
      if (button && panel.open && document.activeElement === document.body) {
        if (!reload.hidden) reload.focus?.();
        else input.focus?.();
      }
    }
  }

  for (const button of buttons) button.onclick = () => refresh(button);
  reload.onclick = () => withProgress(refresh());
  panel.ontoggle = () => {
    clearTimeout(timer);
    if (panel.open) return withProgress(refresh());
  };
  disableRequests("Open the conversation to load advice.");
  if (panel.open) withProgress(refresh());
}
