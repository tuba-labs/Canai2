Center pages with a maximum content width horizontally so that wide displays have balanced whitespace on both sides. Keep text, labels and controls aligned as they are today.

## Scope

Apply this to all six layouts, preserving their existing maximum widths.

- Ticket creation, editing and read-only details — 80rem
- New, existing and archived investigation conversations — 64rem
- Release Candidate creation, editing and details — 44rem
- Knowledge, including entries, proposals, history and Lessons — 78rem
- Add board — 48rem
- Delete ticket confirmation — 38rem

Center each page as a cohesive column, including its heading, notices, validation errors, forms, feedback and actions. Some pages currently constrain only their inner content, so include their surrounding elements in the centered layout.

## Back to board

Keep Back to board left-aligned inside the centered content column, before the heading or page content. Its horizontal position should follow the left edge of the centered column, even when that position differs between pages. Continue using the shared navigation fragment and preserve its destination.

Update the ui-design skill to document this convention, replacing its existing requirement to anchor constrained pages to the viewport's shared left gutter.

## Constraints

- Preserve the full-width global navigation bar.
- Preserve existing responsive breakpoints, horizontal padding and usable content widths. On narrow screens, content should continue to occupy the available width.
- Preserve investigation transcript scrolling, composer positioning and navigation after archiving or deleting a conversation. Keep the back link within the investigation container.
- Scope centering to the affected page containers. Preserve the existing alignment of individual controls, text, action groups and dialogs.

## Exclusions

Leave the board, archived investigations list, App settings, Board settings, Stage hooks, Problems, prompt editors, Startup checks and Markdown editor unchanged. The first-board welcome screen is already centered.