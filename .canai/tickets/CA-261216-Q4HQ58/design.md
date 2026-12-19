## Running ticket progress

At `c5679114`, update `ticketList` in `templates/fragments/tickets.html`.

- Keep the ticket ID and current step, such as Implementing, in the metadata. Remove the textual percentage.
- For cards displayed in `RUNNING`, place a native `<progress max="100">` below categories, in the Ready button’s usual position. Use `estimates.get(ticket.id.value)` for its value. Omit `value` when unavailable for indeterminate progress. Preserve zero as a valid estimate.
- Give the bar an accessible name identifying the ticket and step. Show the estimated percentage on hover when available.
- In `static/app.css`, reuse the Ready toolbar’s separator and spacing. Make the bar full-width, compact and green, consistent with AI rewrite progress.

## Integration

Reuse `BoardController` estimates and the existing five-second `board-poll.js` refresh. No additional polling, persistence or workflow changes. Keep ticket detail progress and existing Ready actions unchanged. Gate the bar on displayed stage so tickets parked in Needs input receive no bar.

Shared Running cards (`CA-261216-22CTHE`), board polling (`CA-261216-TNPJLG`) and placement changes through `CA-261216-MG9WN3` are already merged. Coordinate shared template and CSS edits with Manual test cards (`CA-261216-PLT56C`) and Running background (`CA-261217-24N2U6`). No blocking dependency.

## Verification

Extend `TicketRegistrationControllerTest` to check footer placement, accessible labeling, indeterminate progress, values 0 and 55, absence of textual percentages, and unchanged Ready actions. Cover all four Running placements and tickets moving to Needs input or Manual test.

In a browser, verify independent bars update through board polling, disappear when tickets leave Running, and fit narrow cards without overflow. Run `.\mvnw.cmd test` and `.\mvnw.cmd checkstyle:check` after implementation.

Design only. No files changed or tests run.