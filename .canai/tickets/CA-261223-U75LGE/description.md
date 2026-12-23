Opening [CA-261223-QFK3E5](https://tubalabs.servegame.com/r/canai/tickets/CA-261223-QFK3E5) in To do returns HTTP 500. All 18 saved subtasks are intact. `TicketController` supplies `subtaskPage`, but `TicketDependencyFields` leaves `writeProtected` unset for editable tickets. Spring then fails to convert `null` to a boolean in the `subtasks-report` condition.

- Make the condition in [`board/ticket/register.html`](repo:src/main/resources/templates/board/ticket/register.html#L33) null-safe, for example with `th:if="${subtaskPage != null && writeProtected == true}"`.
- Show the Ordered subtasks editor for editable Sequential tickets and keep the read-only progress report for write-protected Sequential tickets.
- Preserve existing edit permissions, workflow and stored ticket data.

The regression from [CA-261223-GS4YTA](https://tubalabs.servegame.com/r/canai/tickets/CA-261223-GS4YTA) went undetected because [`TicketRegistrationControllerTest.sequentialRegistrationAndRecovery`](repo:src/test/java/org/tubalabs/canai/http/ticket/TicketRegistrationControllerTest.java#L605-L627) opens the detail page only after switching the ticket to Running. Extend the test to open the page and assert HTTP 200 immediately after registration, while the ticket is still in To do. Retain the Running and recovery checks.

Run the focused controller test and check both the editable and write-protected views in a browser.