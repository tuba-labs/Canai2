## Running cards

At deployment commit `53139d2f036d`, extract the existing `ul.ticket-list > li.ticket-card` markup in `fragments/tickets.html` into one `ticketList(tickets, stage)` fragment. Call it from both `running` and `lane`. Running cards gain the board’s linked title, full ticket ID, accessible priority icon, category labels and status styling. Existing action guards make Running priority read-only and limit Ready to eligible tickets.

Put the Running substate beside the ID in its own span. Render it for the displayed `RUNNING` group when a substate exists. Keep `data-progress-ticket` and `data-progress-url` on that span so polling updates only the estimate. Use `BoardController`’s sorted groups and retain the empty message “No tickets running”.

In `app.css`, replace the broad `.board-running` list-item and span rules with layout rules scoped to its direct ticket list. Lay cards out at board-column width, wrapping across the swimlane and stacking on narrow screens.

## Integration

- `CA-261216-ECEU5N` owns Running placement. Its Swimlane, Firstcolumn and Lastcolumn options can all call the same fragment.
- `CA-261216-BWU5JK` adds Delete to To do cards. Gate that link on persisted `TODO` status when the shared markup merges.

## Verification

Extend `TicketRegistrationControllerTest` with assertions scoped to each lane. Check the Running card’s link, ID, priority, categories and progress marker. Verify a parked ticket appears once under Needs input and an active release appears once in its banner. In a browser, check long titles at desktop and mobile widths and confirm a live update from `Implementing` to `Implementing · ~55%` leaves the ID visible.

Run `.\mvnw.cmd test` after implementation. Tests unrun for this design-only step.