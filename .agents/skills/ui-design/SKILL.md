---
name: settings-ui
description: Use when modifying settings or configuration views.
---

Follow JetBrains-style settings design.

- Group related settings into logically named sections.
- Use a consistent two-column layout: label on the left, control on the right.
- Align labels and controls across rows.
- Use consistent control widths, heights and spacing.
- Arrange settings in a logical order, not implementation order.
- Use subtle separators between sections rather than cards.
- Keep descriptions directly below their associated setting.
- Reorganize existing settings when adding new ones if necessary.
- Keep the interface compact, predictable and visually consistent.
- When a color picker has a **No color** checkbox, leave the swatch and color
  value blank while checked, including on initial load. Keep the picker usable.
  Choosing a color clears the checkbox. Unchecking it restores the current color.

Center width-constrained pages horizontally as one column, including headings,
notices, validation errors, forms, feedback and actions. Keep global navigation
full width. Preserve page gutters, usable widths and the alignment of text and
controls within the column. On narrow screens use the available width.

For **Back to board**, use the `boardBackLink` fragment in
`src/main/resources/templates/layout.html`. Place it inside the page container
before the heading or other content. Align it with the left edge of that page's
content, which varies with the centered column's width. The text link shows a
left arrow and the board name and returns to that board's `/r/{id}/` page.

## Progress indicators

- Use the lightweight global indicator in `request-progress.js` for ordinary
  foreground requests.
- For longer-running operations started by the user, show a native `<progress>`
  bar inline near the action. Follow AI rewrite (`ticket-rewrite.js`) and
  investigations (`investigation.js`). Reuse the full width, `0.8rem` height
  and green `accent-color: var(--green)` from `app.css` in both themes.
- Give the bar an accessible name with `aria-label`. Put a descriptive message
  beside it in a `role="status"` element. Let the text wrap on narrow screens.
- Without a meaningful estimate, omit `value` for an indeterminate bar and
  keep the message fixed, such as “Rewriting ticket…”. Show a percentage only
  from a reported estimate or a completed count against a known total.
- Show one indicator per operation. For inline progress, pass `localProgress: true`
  to `mutate` in `restart.js` to suppress the global indicator.
- On success, failure or cancellation, clear the bar and busy message and
  restore the applicable controls.
