import { disableFor } from "./button-state.js";
import { answerField, requireComment } from "./answer-field.js";
import { investigationImage } from "./image-viewer.js";

export function interviewComposer(composer, updateActions, post) {
  const byId = id => document.getElementById(id);
  const area = byId("interview");
  const source = byId("interview-answer");
  const comment = byId("interview-comment");
  const details = comment.closest("details");
  let answer;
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
        html, comment: "", skip: false,
        text: next.fields?.[i]?.type === "TEXT" ? next.fields[i].recommendation ?? "" : "",
        field: next.fields?.[i] ?? { type: "TEXT", options: [] }
      }));
      index = 0;
      current = null;
      answer?.group.replaceWith(source);
      source.value = "";
      comment.value = "";
      requireComment(comment, false);
      source.disabled = true;
      answer = null;
    }
    interview = next;
    if (!next) return;
    byId("interview-usage").textContent = "Interview · " + next.usage;
    const automatic = next.order?.automatic;
    const output = { SINGLE: "One ticket", SEQUENTIAL: "Sequential ticket", BREAKDOWN: "Breakdown" };
    const result = automatic ? "a plan for approval" : next.mode === "BREAKDOWN"
      ? "drafts for review" : "a draft for review";
    draft.hidden = !next.ready;
    draft.textContent = automatic ? "Resume planning" : "Resume drafting";
    end.textContent = steps.length ? "End interview" : "Cancel request";
    byId("interview-step").hidden = !steps.length;
    byId("interview-help").textContent = output[next.mode] + " · " + (next.ready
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
    question.querySelectorAll("img").forEach(investigationImage);
    question.scrollTop = 0;
    const recommendation = byId("interview-recommendation");
    recommendation.hidden = !step.field.recommendation;
    recommendation.querySelector("span").textContent = step.field.recommendation ?? "";
    if (step !== current) {
      current = step;
      insertionField = source;
      comment.value = step.comment;
      details.open = Boolean(step.comment);
      comment.oninput = () => {
        step.comment = comment.value;
        requireComment(comment, comment.required);
        updateActions();
      };
      answer?.group.replaceWith(source);
      answer = answerField(source, step.field, step.text, comment, value => {
        step.text = value;
        updateActions();
      });
    }
    skip.checked = step.skip;
    answer.disable(step.skip);
    send.textContent = index + 1 < steps.length ? "Next" : "Send answers";
  }

  function move(delta) {
    index += delta;
    display();
    updateActions();
    (skip.checked ? skip : answer).focus();
  }

  previous.onclick = () => move(-1);
  skip.onchange = () => {
    steps[index].skip = skip.checked;
    answer.disable(skip.checked);
    updateActions();
    if (!skip.checked) answer.focus();
  };
  end.onclick = () => {
    const message = steps.length
      ? "End this interview without drafting tickets? Unsent answers will be discarded."
      : "Cancel this ticket request?";
    if (confirm(message)) post("end-interview");
  };

  function controls(reason) {
    previous.hidden = !index;
    disableFor(previous, reason);
    if (!interview) return;
    area.inert = Boolean(reason);
    send.hidden ||= !steps.length;
    if (!send.disabled) {
      disableFor(send, !steps.length ? "Waiting for interview questions."
        : missingAnswer(steps[index]) && (steps[index].text.trim()
          ? "Explain your choice in the comment or skip this question."
          : "Answer this question or select No answer."));
    }
  }

  function missingAnswer(step) {
    return !step.skip && (!step.text.trim()
      || (step.text === step.field.other && !step.comment.trim()));
  }

  function submit(form) {
    if (!skip.checked && (!answer.field.reportValidity() || !comment.reportValidity())) return false;
    if (index + 1 < steps.length) {
      move(1);
      return false;
    }
    form.delete("text");
    form.set("interview", "REPLY");
    for (const step of steps) {
      form.append("answer", step.skip ? "No answer" : step.text);
      form.append("comment", step.comment);
      form.append("skipped", step.skip);
    }
    return true;
  }

  function removeReference(token) {
    if (!steps.length) return;
    for (const step of steps) {
      step.text = step.text.replaceAll(token, "");
      step.comment = step.comment.replaceAll(token, "");
    }
    const missing = steps.findIndex(missingAnswer);
    if (missing >= 0 && missing < index) index = missing;
    current = null;
    display();
    updateActions();
  }

  function attachmentField() {
    if (details.open && (insertionField === comment || answer?.field !== source || skip.checked)) {
      return comment;
    }
    return source;
  }

  return { show, controls, submit, answer: source, comment, attachmentField, removeReference };
}
