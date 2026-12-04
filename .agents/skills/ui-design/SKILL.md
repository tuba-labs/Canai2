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

For **Back to board**, use the `boardBackLink` fragment in
`src/main/resources/templates/layout.html`. Place it at the left edge of
`<main>` before the heading, as on the ticket editor. The text link shows a
left arrow and the board name and returns to that board's `/r/{id}/` page.
Start board page content at the shared left `<main>` gutter. Apply maximum
widths from that edge so Back to board stays in the same place across pages.
