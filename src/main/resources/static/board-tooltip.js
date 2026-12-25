const title = ".ticket-card-header h3 a";
const hints = "details, [title], .manual-hook, .whip-bubble";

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
  tip.tabIndex = -1;
  tip.textContent = card.dataset.filterDescription;
  card.append(tip);
  link.setAttribute("aria-describedby", tip.id);

  position(tip, card.getBoundingClientRect(), y ?? link.getBoundingClientRect().bottom);
}

// Keep the tip adjacent for scrolling. On very tall cards reserve space near the pointer.
function position(tip, bounds, anchor) {
  const tall = bounds.height > innerHeight / 2;
  const above = tall ? Math.max(bounds.top, anchor - innerHeight / 4) : bounds.top;
  const below = tall ? Math.min(bounds.bottom, anchor + innerHeight / 4) : bounds.bottom;
  const up = innerHeight - below < tip.offsetHeight + 8 && above > innerHeight - below;
  const available = (up ? above : innerHeight - below) - 8;
  if (tip.offsetHeight > available) {
    tip.style.minWidth = `min(${bounds.width}px, 40rem, 100% - 16px)`;
    tip.style.maxHeight = available + "px";
  }
  const width = document.documentElement.clientWidth;
  tip.style.left = Math.max(8, Math.min(bounds.left, width - tip.offsetWidth - 8)) + "px";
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
    if (!card || event.target.closest(hints) || board.hasAttribute("data-whip-mode")) {
      return dismiss();
    }
    // Allow crossing the footer to scroll an open tip, without opening one over a control.
    if (event.target.closest("button, input, label, a") && !event.target.matches(title)) {
      if (!current?.querySelector(".ticket-description-tip")) dismiss();
      return;
    }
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
  board.addEventListener("focusout", event => {
    if (event.target.matches(title)) dismiss();
  });
  document.addEventListener("pointerdown", event => {
    if (!event.target.closest(".ticket-description-tip")) dismiss();
  });
  document.addEventListener("keydown", event => {
    if (event.key === "Escape") dismiss();
    if (event.key !== "PageDown" && event.key !== "PageUp") return;
    if (!current?.contains(event.target) || !event.target.matches(title)) return;
    const tip = current.querySelector(".ticket-description-tip");
    if (tip && tip.scrollHeight > tip.clientHeight) {
      event.preventDefault();
      tip.scrollBy(0, tip.clientHeight * (event.key === "PageDown" ? .9 : -.9));
    }
  });
  window.addEventListener("resize", dismiss);
  window.addEventListener("scroll", dismiss);
}
