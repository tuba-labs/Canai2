## Running placement

At deployment commit `53139d2f036d`, add a native dropdown labelled **Running placement** to the board toolbar in `board/index.html`. Show it when the ticket lanes are available. Render the existing `running(tickets)` fragment once.

| Option | Running position |
| --- | --- |
| **Swimlane** (default) | Full width above the three columns |
| **Firstcolumn** | First column, before To do |
| **Lastcolumn** | Last column, after Manual test |

A small `board-layout.js` module moves the existing Running section before, inside the start of, or inside the end of `.lanes`. Moving the section preserves ticket order, links and the elements watched by `ticket-progress.js`. `BoardController` supplies membership through `ticketsByStatus['RUNNING']`. Parked tickets stay in Needs input and the active release stays in its banner. Placement changes perform no ticket writes.

In `app.css`, use four equal columns for either column placement and stack Running tickets vertically. At 640px and below, stack all lanes in DOM order. Remember placement per board in browser storage, following `ticket-engines.js`. Missing, invalid or unavailable storage defaults to Swimlane. The dropdown still works for the current page.

## Integration

`CA-261216-22CTHE` already supplies shared Running cards on `test`. Move its enclosing section so all placements inherit those cards. `CA-261216-BWU5JK` adds Delete to the shared markup for To do tickets. Preserve its status guard when merging.

## Verification

Extend `TicketRegistrationControllerTest` to check the exact option labels, default selection and single Running section. In a browser with two Running tickets, switch to each column and back to Swimlane. At every step, check column order, one occurrence of each ticket ID, live progress, and identical stored statuses and substates. Repeat with an empty Running group and at mobile width. Reload to verify the saved choice and open a fresh board to verify its default.

Tests unrun for this design-only step. After implementation, run `.\mvnw.cmd test`.