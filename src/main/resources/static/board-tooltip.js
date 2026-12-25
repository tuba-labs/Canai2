const title = ".ticket-card-header h3 a";
const controls = "button, input, label, details, [title], .manual-hook, .whip-bubble";

export function removeTicketTooltip(card) {
  const tip = card.querySelector(".ticket-description-tip");
  if (!tip) return;
  card.querySelector(title).removeAttribute("aria-describedby");
  tip.remove();
}

function show(card, y) {
  const link = card.querySelector(title);
  if (!link || !card.getClientRects().length) return;
  const tip = document.createElement("div");
  tip.className = "ticket-description-tip";
  tip.id = "description-" + card.dataset.boardCard;
  tip.setAttribute("role", "tooltip");
  tip.textContent = card.dataset.filterDescription;
  card.append(tip);
  link.setAttribute("aria-describedby", tip.id);

  position(tip, card.getBoundingClientRect(), y ?? link.getBoundingClientRect().bottom);
}

// Keep the tip adjacent for scrolling. On very tall cards reserve space near the pointer.
function position(tip, bounds, anchor) {
  const width = document.documentElement.clientWidth;
  tip.style.left = Math.max(8, Math.min(bounds.left, width - tip.offsetWidth - 8)) + "px";
  const above = Math.max(bounds.top, anchor - 0.25 * innerHeight);
  const below = Math.min(bounds.bottom, anchor + 0.25 * innerHeight);
  const up = innerHeight - below < tip.offsetHeight + 8 && above > innerHeight - below;
  tip.style.maxHeight = (up ? above : innerHeight - below) - 8 + "px";
  tip.style.top = (up ? above - tip.offsetHeight : below) + "px";
}

export function setupTicketTooltips(board) {
  let current, timer;

  function dismiss() {
    clearTimeout(timer);
    if (current) removeTicketTooltip(current);
    current = null;
  }

  board.addEventListener("pointerover", event => {
    if (event.pointerType === "touch" || event.buttons) return;
    const card = event.target.closest("[data-board-card]");
    if (!card || event.target.closest(controls) || board.hasAttribute("data-whip-mode") ||
        (event.target.closest("a") && !event.target.matches(title))) return dismiss();
    if (card === current || !card.dataset.filterDescription?.trim()) return;
    dismiss();
    current = card;
    timer = setTimeout(() => show(card, event.clientY), 450);
  });
  board.addEventListener("pointerout", event => {
    if (current && !current.contains(event.relatedTarget)) dismiss();
  });
  board.addEventListener("focusin", event => {
    if (!event.target.matches(title + ":focus-visible")) return;
    const card = event.target.closest("[data-board-card]");
    if (!card?.dataset.filterDescription?.trim()) return;
    dismiss();
    current = card;
    show(card);
  });
  board.addEventListener("focusout", dismiss);
  document.addEventListener("pointerdown", event => {
    if (!event.target.closest(".ticket-description-tip")) dismiss();
  });
  document.addEventListener("keydown", event => {
    if (event.key === "Escape") dismiss();
    if (!current || !event.target.matches(title) || !current.contains(event.target)) return;
    const tip = current.querySelector(".ticket-description-tip");
    if (!tip || tip.scrollHeight <= tip.clientHeight) return;
    if (event.key === "PageDown" || event.key === "PageUp") {
      event.preventDefault();
      tip.scrollBy(0, tip.clientHeight * (event.key === "PageDown" ? .9 : -.9));
    }
  });
  window.addEventListener("resize", dismiss);
  window.addEventListener("scroll", dismiss);
}
