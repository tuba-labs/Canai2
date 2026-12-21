import { strike } from "./whip-strike.js";

function playWhip() {
  if (!document.querySelector("#sound-settings[data-enabled]")) return;
  const file = Math.random() < .5 ? "whip-snap.mp3" : "whip-crack.mp3";
  const audio = new Audio(new URL(file, import.meta.url));
  audio.play().catch(() => {}); // A blocked sound must not prevent a reaction.
}

function speechBubble(text, dismiss) {
  const bubble = document.createElement("div");
  bubble.className = "whip-bubble";
  const message = document.createElement("span");
  message.setAttribute("role", "status");
  message.textContent = text;
  const close = document.createElement("button");
  close.type = "button";
  close.setAttribute("aria-label", "Dismiss reaction");
  close.textContent = "×";
  close.onclick = dismiss;
  bubble.append(message, close);
  return bubble;
}

function anchor(card, bubble) {
  card.append(bubble);
  const bounds = card.getBoundingClientRect();
  const height = bubble.offsetHeight + 12;
  bubble.classList.toggle("above", bounds.bottom + height > innerHeight && bounds.top > height);
}

export function setupWhip(board) {
  const open = new Map();

  function mode(enabled) {
    const toggle = board.querySelector("#whip-toggle");
    board.toggleAttribute("data-whip-mode", enabled && !!toggle);
    toggle?.setAttribute("aria-pressed", String(enabled));
  }

  function dismiss(ticket) {
    const current = open.get(ticket);
    if (!current) return;
    clearTimeout(current.timer);
    current.bubble.remove();
    open.delete(ticket);
  }

  function reveal(card, event) {
    const report = card.querySelector("progress[data-whip-id]")?.dataset;
    if (!report?.whip || !report.whipRun || !report.whipId) return;
    const ticket = card.dataset.boardCard;
    let current = open.get(ticket);
    // Keep the same bubble attached so overlapping strikes can finish independently.
    if (current?.run !== report.whipRun || current.id !== report.whipId) {
      dismiss(ticket);
      const bubble = speechBubble(report.whip, () => dismiss(ticket));
      anchor(card, bubble);
      current = { bubble, run: report.whipRun, id: report.whipId };
      open.set(ticket, current);
    }
    clearTimeout(current.timer);
    current.timer = setTimeout(() => dismiss(ticket), 5000);
    playWhip();
    strike(current.bubble, event);
  }

  board.addEventListener("click", event => {
    if (event.target.closest("#whip-toggle")) {
      mode(!board.hasAttribute("data-whip-mode"));
      return;
    }
    if (!board.hasAttribute("data-whip-mode") || event.target.closest(".whip-bubble")) return;
    const card = event.target.closest("[data-board-card]");
    if (!card) {
      mode(false);
      return;
    }
    event.preventDefault();
    event.stopImmediatePropagation();
    if (card.closest("#running-tickets")) reveal(card, event);
  }, true);

  document.addEventListener("keydown", event => {
    if (event.key === "Escape") mode(false);
  });

  return function refresh() {
    mode(board.hasAttribute("data-whip-mode"));
    if (!open.size) return;
    const cards = new Map(Array.from(board.querySelectorAll("#running-tickets [data-board-card]"),
      card => [card.dataset.boardCard, card]));
    for (const [ticket, current] of open) {
      const card = cards.get(ticket);
      if (card?.querySelector("progress")?.dataset.whipRun !== current.run) dismiss(ticket);
      else if (!card.contains(current.bubble)) anchor(card, current.bubble);
    }
  };
}
