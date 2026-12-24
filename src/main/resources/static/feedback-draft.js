// Leave the ticket-level notice in place if the submitted form is no longer current.
const draft = document.querySelector("[data-feedback-draft]");
const error = document.getElementById("ticket-action-error");
if (draft && error) {
  const form = draft.closest("form");
  if (draft.dataset.feedbackField) {
    // Let the shared initial validation pass link and focus the live control.
    error.dataset.errorFor = draft.dataset.feedbackField;
    form.prepend(error);
  } else {
    error.tabIndex = -1;
    draft.before(error);
    error.focus();
  }
}
