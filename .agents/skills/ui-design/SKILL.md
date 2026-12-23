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

Choose by navigation safety at each stage. Check what the server persists
and what a user can recover after reopening the page.

- Modal progress is mandatory whenever leaving could interrupt work, lose a
  meaningful result or leave a submission unconfirmed. Cover session checks
  through the final response, including reading streams and preparing downloads.
  Use guarded forms in `restart-forms.js` or `mutate` in `restart.js`.
- Switch from modal to inline progress only after the server confirms background
  execution that continues independently and has a recoverable result. See
  `investigation-post.js` and `investigation-creation.js`. A pending approval
  needs a modal. An accepted order can show registered counts inline.
- For disposable requests such as filtering, history and display refreshes,
  use delayed lightweight global progress (`beginRequest` or `withProgress`
  in `request-progress.js`). Keep fast reads and background polling quiet.
- Show one indicator per operation. For streams, use `beginModal` or lock an
  existing dialog as in `ticket-rewrite.js` and pass `localProgress: true`.
  Block navigation, Escape, backdrop dismissal and duplicate submissions while
  busy. Keep explicit cancellation available where supported.
- Give the dialog and native green `<progress>` accessible names. Keep a
  descriptive wrapping `role="status"` outside inert forms. Use the full width,
  0.8rem height and theme colors in `app.css`. Respect reduced motion.
  Omit `value` without a reliable estimate, as in “Comparing categories…”.
  Preserve reported percentages and counts against known totals.
- Clear busy state and restore controls and focus on success, failure, explicit
  cancellation or confirmed handoff. Explain how to check an uncertain result.
  Never automatically replay an interrupted write.
