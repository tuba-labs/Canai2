export function onFilePaste(form, attach) {
  form.addEventListener("paste", event => {
    const field = event.target;
    const data = event.clipboardData;
    if (event.defaultPrevented || !data || field.form !== form || field.closest("[inert]")
        || !field.matches(":is(textarea, input[data-paste-files]):enabled:not([readonly])")) return;

    // Prefer files so an image exposed through both clipboard lists is attached only once.
    const files = data.files?.length ? data.files : Array.from(data.items ?? [])
      .filter(item => item.kind === "file")
      .map(item => item.getAsFile())
      .filter(Boolean);
    if (!files.length) return;
    event.preventDefault();
    attach(files, field);
  });
}
