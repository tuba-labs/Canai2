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

Center width-constrained pages horizontally as one column, including headings,
notices, validation errors, forms, feedback and actions. Keep global navigation
full width. Preserve page gutters, usable widths and the alignment of text and
controls within the column. On narrow screens use the available width.

For **Back to board**, use the `boardBackLink` fragment in
`src/main/resources/templates/layout.html`. Place it inside the page container
before the heading or other content. Align it with the left edge of that page's
content, which varies with the centered column's width. The text link shows a
left arrow and the board name and returns to that board's `/r/{id}/` page.
