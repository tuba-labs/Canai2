export function askApproval(checked, title, status, actions) {
  const unapproved = checked.reduce((n, box) => n + Number(box.dataset.unapproved), 0);
  const replacements = checked.reduce((n, box) => n + Number(box.dataset.replacements), 0);
  const failed = checked.reduce((n, box) => n + Number(box.dataset.aiFailed || 0), 0);
  const unknown = checked.reduce((n, box) => n + Number(box.dataset.unverified || 0), 0);
  const warning = failed || unknown
    ? " AI results include " + failed + " failed and " + unknown
      + " unverified goals. Review these before approving." : "";
  if (!unapproved) {
    title.textContent = "No goals to approve";
    status.textContent = "All existing goals have human approval. Tickets without goals still need review."
      + warning;
    actions("done");
    return;
  }
  title.textContent = "Approve all goals?";
  const tickets = checked.length === 1 ? "1 selected ticket" : checked.length + " selected tickets";
  const goals = unapproved === 1 ? "1 remaining goal" : unapproved + " remaining goals";
  status.textContent = `Mark ${goals} as Yes on ${tickets} for the current test iteration?`;
  if (replacements) {
    const results = replacements === 1 ? "1 result" : replacements + " results";
    status.textContent += ` This replaces ${results} for failed, blocked or edited goals.`;
  }
  status.textContent += warning;
  if (replacements && replacements < unapproved) actions("cancel", "unanswered", "all");
  else actions("cancel", "all");
}
