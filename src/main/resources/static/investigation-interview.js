import { answerField } from "./answer-field.js";

export function interviewComposer(composer, updateActions, post) {
  const byId = id => document.getElementById(id);
  const area = byId("interview");
  const source = byId("interview-answer");
  const comment = byId("interview-comment");
  const details = comment.closest("details");
  let answer = source;
  let insertionField = source;
  source.onfocus = () => { insertionField = source; };
  comment.onfocus = () => { insertionField = comment; };
  let current;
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
      steps = (next?.questionsHtml ?? []).map((html, i) => ({
        html, text: "", comment: "", skip: false,
        field: next.fields?.[i] ?? { type: "TEXT", options: [] }
      }));
      index = 0;
      current = null;
      answer.closest(".answer-field")?.replaceWith(source);
      source.value = "";
      comment.value = "";
      source.disabled = true;
      answer = source;
    }
    interview = next;
    if (!next) return;
    const automatic = next.order?.automatic;
    const output = next.mode === "SINGLE" ? "One ticket" : "Breakdown";
    const result = automatic ? "a plan for approval" : next.mode === "SINGLE"
      ? "a draft for review" : "drafts for review";
    draft.hidden = !next.ready;
    draft.textContent = automatic ? "Resume planning" : "Resume drafting";
    end.textContent = steps.length ? "End interview" : "Cancel request";
    byId("interview-step").hidden = !steps.length;
    byId("interview-help").textContent = output + " · " + (next.ready
      ? "Requirements checked. Resume to get " + result + "."
      : steps.length ? "Finish to get " + result + "."
      : busy ? "Checking requirements…" : "Retry or cancel the request.");
    if (steps.length) display();
    else byId("interview-title").textContent = "Ticket requirements";
  }

  function display() {
    const step = steps[index];
    byId("interview-title").textContent = "Question " + (index + 1) + " of " + steps.length;
    // Questions use the same escaped, URL-filtered Markdown renderer as the transcript.
    const question = byId("interview-question");
    question.innerHTML = step.html;
    question.scrollTop = 0;
    if (step !== current) {
      current = step;
      insertionField = source;
      comment.value = step.comment;
      details.open = Boolean(step.comment);
      comment.oninput = () => { step.comment = comment.value; };
      answer.closest(".answer-field")?.replaceWith(source);
      answer = answerField(source, step.field, step.text);
      answer.oninput = () => {
        step.text = answer.value;
        updateActions();
      };
    }
    skip.checked = step.skip;
    disableAnswer(step.skip);
    send.textContent = index + 1 < steps.length ? "Next" : "Send answers";
  }

  function move(delta) {
    index += delta;
    display();
    updateActions();
    (skip.checked ? skip : answer).focus();
  }

  previous.onclick = () => move(-1);
  function disableAnswer(disabled) {
    for (const control of answer.parentElement.children) {
      control.inert = disabled;
    }
    answer.disabled = disabled;
  }
  skip.onchange = () => {
    steps[index].skip = skip.checked;
    disableAnswer(skip.checked);
    updateActions();
    if (!skip.checked) answer.focus();
  };
  end.onclick = () => {
    const message = steps.length
      ? "End this interview without drafting tickets? Unsent answers will be discarded."
      : "Cancel this ticket request?";
    if (confirm(message)) post("end-interview");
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
    if (!skip.checked && !answer.reportValidity()) return false;
    if (index + 1 < steps.length) {
      move(1);
      return false;
    }
    form.delete("text");
    form.set("interview", "REPLY");
    for (const step of steps) {
      form.append("answer", step.skip ? "No answer" : step.text);
      form.append("comment", step.comment);
    }
    return true;
  }

  function removeReference(token) {
    if (!steps.length) return;
    for (const step of steps) {
      step.text = step.text.replaceAll(token, "");
      step.comment = step.comment.replaceAll(token, "");
    }
    const missing = steps.findIndex(step => !step.skip && !step.text.trim());
    if (missing >= 0 && missing < index) index = missing;
    current = null;
    display();
    updateActions();
  }

  function attachmentField() {
    if (details.open && (insertionField === comment || answer !== source || skip.checked)) {
      return comment;
    }
    return source;
  }

  return { show, controls, submit, answer: source, comment, attachmentField, removeReference };
}
