import { button, element } from "./investigation-review.js";

export function investigationMode(page, text) {
  const byId = id => document.getElementById(id);
  const choice = byId("yolo-mode");
  const ordinary = text.placeholder;
  const planning = page.dataset.planning === "true";

  function display(yolo) {
    page.dataset.yolo = String(yolo);
    document.body.classList.toggle("yolo-investigation", yolo);
    byId("read-only").hidden = yolo;
    byId("yolo-warning").hidden = !yolo;
    if (byId("suggest")) byId("suggest").hidden = yolo;
    text.placeholder = yolo ? "Describe the server task. Leave out credentials." : ordinary;
    byId("send").textContent = !yolo ? "Send" : planning ? "Plan" : "Send and run";
  }

  if (choice) choice.onchange = () => display(choice.checked);
  display(page.dataset.yolo === "true");
  return {
    display,
    submit(form) {
      if (page.dataset.yolo === "true") {
        form.delete("categories");
        form.set("yolo", "true");
        form.set("planning", String(planning));
      }
    }
  };
}

export function planReview(page, chat, post, draft = "") {
  const area = element("div", "", "chat-actions yolo-review");
  const feedback = element("textarea");
  feedback.rows = 2;
  feedback.value = draft;
  feedback.maxLength = 100000;
  feedback.placeholder = "What should change in this plan?";
  feedback.setAttribute("aria-label", "Requested plan changes");
  feedback.oninput = () => feedback.setCustomValidity("");
  const decide = decision => {
    const changes = decision === "REQUEST_CHANGES";
    if (changes !== Boolean(feedback.value.trim())) {
      feedback.setCustomValidity(changes ? "Describe the requested changes."
        : "Clear your feedback or choose Request changes.");
      feedback.reportValidity();
      return;
    }
    post("review", { decision, digest: chat.planDigest, feedback: feedback.value });
  };
  const enabled = page.dataset.enabled === "true" && page.dataset.planning === "true";
  if (enabled) area.append(feedback);
  area.append(button("Reject", () => decide("REJECT"), "secondary-action review-reject"));
  if (enabled) {
    area.append(button("Request changes", () => decide("REQUEST_CHANGES"), "secondary-action"),
      button("Approve unrestricted execution", () => decide("APPROVE"), "primary-action"));
  }
  return area;
}
