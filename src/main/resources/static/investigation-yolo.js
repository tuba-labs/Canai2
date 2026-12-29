import { button, element } from "./investigation-review.js";

function workOption() {
  return document.getElementById("leave-work-open")?.content.firstElementChild.cloneNode(true);
}

export function investigationMode(page, text) {
  const byId = id => document.getElementById(id);
  const choice = byId("yolo-mode");
  const ordinary = text.placeholder;
  const planning = page.dataset.planning === "true";
  const option = !planning && workOption();
  const send = byId("send");

  function display(yolo) {
    page.dataset.yolo = String(yolo);
    document.body.classList.toggle("yolo-investigation", yolo);
    byId("read-only").hidden = yolo;
    byId("yolo-warning").hidden = !yolo;
    if (byId("suggest")) byId("suggest").hidden = yolo;
    text.placeholder = yolo ? "Describe the server task. Leave out credentials." : ordinary;
    send.textContent = !yolo ? "Send" : planning ? "Plan" : "Send and run";
    if (option) {
      if (yolo) send.before(option);
      else {
        option.querySelector("input").checked = false;
        option.remove();
      }
    }
  }

  if (choice) choice.onchange = () => display(choice.checked);
  display(page.dataset.yolo === "true");
  return {
    display,
    busy(hidden, disabled) {
      if (!option) return;
      option.hidden = hidden;
      option.querySelector("input").disabled = disabled;
    },
    submit(form) {
      if (option) option.querySelector("input").checked = false;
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
  const option = workOption();
  const decide = decision => {
    const changes = decision === "REQUEST_CHANGES";
    if (changes !== Boolean(feedback.value.trim())) {
      feedback.setCustomValidity(changes ? "Describe the requested changes."
        : "Clear your feedback or choose Request changes.");
      feedback.reportValidity();
      return;
    }
    const data = { decision, digest: chat.planDigest, feedback: feedback.value };
    if (decision === "APPROVE" && option?.querySelector("input").checked) {
      data.leaveWorkOpen = "true";
      option.querySelector("input").checked = false;
    }
    post("review", data);
  };
  const enabled = page.dataset.enabled === "true" && page.dataset.planning === "true";
  if (enabled) area.append(feedback);
  area.append(button("Reject", () => decide("REJECT"), "secondary-action review-reject"));
  if (enabled) {
    area.append(button("Request changes", () => decide("REQUEST_CHANGES"), "secondary-action"));
    if (option) area.append(option);
    area.append(button("Approve unrestricted execution", () => decide("APPROVE"), "primary-action"));
  }
  return area;
}
