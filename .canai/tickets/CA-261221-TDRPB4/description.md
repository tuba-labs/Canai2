The To do bulk action menu reports “Check your entries and try again.” when submitting selected tickets. Ready, Unready and Delete share the affected submission path.

The likely cause is a browser form property collision. All three submit buttons use `name="action"`, which overrides the form's native `action` property. The shared submission handler in `restart-forms.js` reads `form.action` to determine the destination URL and can receive the collection of buttons instead.

Update the shared submission handler to read the form destination using `form.getAttribute("action")`. Preserve button-specific `formaction` overrides and the current-page fallback for forms with missing or empty action attributes.

Keep the existing server contract, selection handling, ticket version checks, deletion confirmation, restart protection and error reporting unchanged. No visual redesign is required.

Add browser regression coverage for all three bulk actions. Existing controller tests submit directly to the correct endpoint and therefore miss this browser-side failure.