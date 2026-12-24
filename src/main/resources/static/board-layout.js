export function setupRunningToggle(board) {
  const key = "canai.board.running-hidden." + board.dataset.boardId;
  let hidden = false;

  try {
    hidden = localStorage.getItem(key) === "true";
  } catch {
    // Leave Running visible when browser storage is unavailable.
  }

  function applyVisibility(root) {
    const toggle = root.querySelector("#running-toggle");
    const running = root.querySelector("#running-tickets");
    if (!toggle || !running) return;
    toggle.hidden = running.hasAttribute("data-auto-hide");
    running.hidden = toggle.hidden || hidden;
    toggle.setAttribute("aria-expanded", String(!running.hidden));
  }

  applyVisibility(board);
  board.addEventListener("click", event => {
    if (!event.target.closest("#running-toggle")) return;
    hidden = !hidden;
    applyVisibility(board);
    try {
      localStorage.setItem(key, String(hidden));
    } catch {
      // The current page still follows the user's choice.
    }
  });
  return applyVisibility;
}
