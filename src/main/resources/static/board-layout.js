const placement = document.querySelector("#running-placement");
const running = document.querySelector('[data-stage="RUNNING"]');
const lanes = document.querySelector(".lanes");

if (placement && running && lanes) {
  const key = "canai.board.running-placement." + placement.dataset.boardId;

  function moveRunning() {
    if (placement.value === "firstcolumn") {
      lanes.prepend(running);
    } else if (placement.value === "lastcolumn") {
      lanes.append(running);
    } else {
      placement.value = "swimlane";
      lanes.before(running);
    }
  }

  try {
    placement.value = localStorage.getItem(key) ?? "swimlane";
  } catch {
    placement.value = "swimlane";
  }
  moveRunning();

  placement.addEventListener("change", () => {
    moveRunning();
    try {
      localStorage.setItem(key, placement.value);
    } catch {
      // The current page still follows the user's choice.
    }
  });
}
