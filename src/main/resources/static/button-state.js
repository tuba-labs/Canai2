// A restart can temporarily cover a feature's hint. Keep the latest local title
// underneath it, including when a board refresh clones the button.
export function disableFor(button, reason) {
  const data = button.dataset;
  button.disabled = Boolean(reason);
  if (reason) data.enabledTitle ??= data.restartTitle ?? button.title ?? "";
  else if (data.enabledTitle === undefined) return;

  const title = reason || data.enabledTitle;
  if (data.restartTitle !== undefined) data.restartTitle = title;
  else if (title) button.title = title;
  else button.removeAttribute("title");
  if (!reason) delete data.enabledTitle;
}
