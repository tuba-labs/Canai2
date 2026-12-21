export function interviewComposer(composer, updateActions, post) {
  const byId = id => document.getElementById(id);
  const area = byId("interview");
  const answer = byId("interview-answer");
  const skip = byId("no-answer");
  const previous = byId("previous-question");
  const end = byId("end-interview");
  const draft = byId("draft-now");
  const send = byId("send");
  let interview;
  let steps = [];
  let index = 0;

  function show(next, busy) {
    area.hidden = !next;
    composer.querySelector(".markdown-workspace").hidden = Boolean(next);
    if (interview?.round !== next?.round || steps.length !== (next?.questionsHtml.length ?? 0)) {
      steps = (next?.questionsHtml ?? []).map(html => ({ html, text: "", skip: false }));
      index = 0;
      answer.value = "";
    }
    interview = next;
    if (!next) return;
    const automatic = next.order?.automatic;
    const output = next.mode === "SINGLE" ? "One ticket" : "Breakdown";
    const result = automatic ? "a plan for approval" : next.mode === "SINGLE"
      ? "a draft for review" : "drafts for review";
    draft.hidden = !next.ready;
    draft.textContent = automatic ? "Plan now" : "Draft now";
    byId("interview-step").hidden = !steps.length;
    byId("interview-help").textContent = output + " · " + (next.ready
      ? "Drafting didn’t start. Continue now or end the interview."
      : steps.length ? "Finish to get " + result + "."
      : busy ? "Checking requirements…" : "Retry the request or end the interview.");
    if (steps.length) display();
    else byId("interview-title").textContent = "Requirements interview";
  }

  function display() {
    const step = steps[index];
    byId("interview-title").textContent = "Question " + (index + 1) + " of " + steps.length;
    // Questions use the same escaped, URL-filtered Markdown renderer as the transcript.
    const question = byId("interview-question");
    question.innerHTML = step.html;
    question.scrollTop = 0;
    answer.value = step.text;
    skip.checked = step.skip;
    answer.disabled = step.skip;
    send.textContent = index + 1 < steps.length ? "Next" : "Send answers";
  }

  function move(delta) {
    index += delta;
    display();
    updateActions();
    (skip.checked ? skip : answer).focus();
  }

  previous.onclick = () => move(-1);
  answer.oninput = () => {
    steps[index].text = answer.value;
    updateActions();
  };
  skip.onchange = () => {
    steps[index].skip = skip.checked;
    answer.disabled = skip.checked;
    updateActions();
    if (!skip.checked) answer.focus();
  };
  end.onclick = () => {
    if (confirm("End this interview without drafting tickets? Unsent answers will be discarded.")) {
      post("end-interview");
    }
  };

  function controls(locked) {
    previous.hidden = !index;
    previous.disabled = locked;
    if (!interview) return;
    area.inert = locked;
    send.hidden ||= !steps.length;
    send.disabled ||= !steps.length || !(skip.checked || answer.value.trim());
  }

  function submit(form) {
    if (index + 1 < steps.length) {
      move(1);
      return false;
    }
    form.delete("text");
    form.set("interview", "REPLY");
    for (const step of steps) form.append("answer", step.skip ? "No answer" : step.text);
    return true;
  }

  function removeReference(token) {
    if (!steps.length) return;
    for (const step of steps) step.text = step.text.replaceAll(token, "");
    const missing = steps.findIndex(step => !step.skip && !step.text.trim());
    if (missing >= 0 && missing < index) index = missing;
    display();
    updateActions();
  }

  return { show, controls, submit, answer, removeReference };
}
