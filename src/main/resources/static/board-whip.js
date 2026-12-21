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
  // Each generated ID survives card replacement, including an intervening resource wait.
  const revealed = new Map();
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

  function reveal(card) {
    const report = card.querySelector("progress[data-whip-id]")?.dataset;
    if (!report?.whip || !report.whipRun || !report.whipId) return;
    const ticket = card.dataset.boardCard;
    const previous = revealed.get(ticket);
    const text = previous?.run === report.whipRun && previous.id === report.whipId
      ? `Canai does not support brutalizing workers. He already told you '${report.whip}'`
      : report.whip;
    revealed.set(ticket, { run: report.whipRun, id: report.whipId });
    dismiss(ticket);
    const close = () => dismiss(ticket);
    const bubble = speechBubble(text, close);
    anchor(card, bubble);
    open.set(ticket, { bubble, timer: setTimeout(close, 5000) });
    playWhip();
    strike(bubble);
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
    if (card.closest("#running-tickets")) reveal(card);
  }, true);

  document.addEventListener("keydown", event => {
    if (event.key === "Escape") mode(false);
  });

  return function refresh() {
    mode(board.hasAttribute("data-whip-mode"));
    if (!revealed.size) return;
    const cards = new Map(Array.from(board.querySelectorAll("#running-tickets [data-board-card]"),
      card => [card.dataset.boardCard, card]));
    for (const [ticket, { run }] of revealed) {
      const card = cards.get(ticket);
      if (!card) revealed.delete(ticket);
      const current = open.get(ticket);
      if (!current) continue;
      if (card?.querySelector("progress")?.dataset.whipRun !== run) dismiss(ticket);
      else if (!card.contains(current.bubble)) anchor(card, current.bubble);
    }
  };
}
