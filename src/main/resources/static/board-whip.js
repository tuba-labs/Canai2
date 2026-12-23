import { strike } from "./whip-strike.js";

function playWhip() {
  if (!document.querySelector("#sound-settings[data-enabled]")) return;
  const file = Math.random() < .5 ? "whip-snap.mp3" : "whip-crack.mp3";
  const audio = new Audio(new URL(file, import.meta.url));
  audio.play().catch(() => {}); // A blocked sound must not prevent a reaction.
}

function speechBubble(dismiss) {
  const bubble = document.createElement("div");
  bubble.className = "whip-bubble";
  const message = document.createElement("span");
  message.setAttribute("role", "status");
  const close = document.createElement("button");
  close.type = "button";
  close.setAttribute("aria-label", "Dismiss reaction");
  close.textContent = "×";
  close.onclick = dismiss;
  bubble.append(message, close);
  return bubble;
}

function anchor(card, bubble) {
  if (!card.contains(bubble)) card.append(bubble);
  const bounds = card.getBoundingClientRect();
  const height = bubble.offsetHeight + 12;
  bubble.classList.toggle("above", bounds.bottom + height > innerHeight && bounds.top > height);
}

export function setupWhip(board) {
  const sequences = new Map();

  function mode(enabled) {
    const toggle = board.querySelector("#whip-toggle");
    board.toggleAttribute("data-whip-mode", enabled && !!toggle);
    toggle?.setAttribute("aria-pressed", String(enabled));
  }

  function dismiss(current) {
    clearTimeout(current.timer);
    current.bubble?.remove();
    current.bubble = null;
  }

  function matches(current, report) {
    return current.run === report.whipRun && current.id === report.whipId;
  }

  function reveal(card, event) {
    const report = card.querySelector("progress[data-whip-id]")?.dataset;
    if (!report?.whip || !report.whipRun || !report.whipId) return;
    const ticket = card.dataset.boardCard;
    let current = sequences.get(ticket);
    if (!current || !matches(current, report)) {
      if (current) dismiss(current);
      current = { run: report.whipRun, id: report.whipId, next: 0 };
      sequences.set(ticket, current);
    }
    // Public lines cannot contain a pipe. Hold the last line at peak panic.
    const lines = report.whip.split("|");
    current.bubble ??= speechBubble(() => dismiss(current));
    current.bubble.firstElementChild.textContent = lines[current.next];
    current.next = Math.min(current.next + 1, lines.length - 1);
    anchor(card, current.bubble);
    clearTimeout(current.timer);
    current.timer = setTimeout(() => dismiss(current), 5000);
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
    if (!sequences.size) return;
    const cards = new Map(Array.from(board.querySelectorAll("#running-tickets [data-board-card]"),
      card => [card.dataset.boardCard, card]));
    for (const [ticket, current] of sequences) {
      const card = cards.get(ticket);
      const report = card?.querySelector("progress[data-whip-id]")?.dataset;
      if (!report || !matches(current, report)) {
        dismiss(current);
        // A resource wait can temporarily hide the same report.
        if (!card || report?.whipRun) sequences.delete(ticket);
      } else if (current.bubble) {
        anchor(card, current.bubble);
      }
    }
  };
}
