## Registration and persistence

Add **Skip design** immediately right of **Mark ready** in `register.html`. Group both controls in a wrapping row using existing toggle styles. Default unchecked, independently of readiness. Preserve the selection on validation errors and editable To do tickets. Reset on fresh registration.

Carry `skipDesign` through `TicketRegistrationForm`, `TicketDraft`, `TicketDbo`, `TicketMetadata` and `FileTickets.edit`. Persist it in `ticket.yml` through existing versioned transactions. In `TicketHeaders.load`, supply `false` for missing legacy fields before strict YAML binding. Preserve both engine selections and explicit AI Rewrite behavior.

## Workflow

Share initial-step selection between `BoardTicketQueue` and `BoardTicketWorkflow.begin` through `TicketWorkEligibility`.

- Ready tickets with `skipDesign` require only the implementation harness. Claim directly into `RUNNING/IMPLEMENTING`, consuming readiness in the same save.
- Other tickets retain the existing design availability check and `RUNNING/DESIGNING` transition.
- Preserve deployment checkout initialization, leases and version checks. Existing substate dispatch bypasses `TicketDesign`, both design hooks, design exchanges and `design.md` creation. Implementation hooks, interviews, retries, integration and testing continue normally.

## Prompts

Update bundled `implementation.md` and `implementation-resume.md`. Follow the supplied design when present. When `designDocument` is null, determine the implementation approach from ticket context, active goals and repository code, respecting saved progress and feedback. Existing `${fullTicket}` already supplies nullable design content. Preserve contracts and override inheritance.

## Integration and verification

Baseline `53139d2`. No blocking ticket dependencies identified. Coordinate shared stylesheet and controller-test changes with `CA-261216-22CTHE` and `CA-261216-ECEU5N`, and To do editor changes with `CA-261216-BWU5JK`.

- Verify checkbox placement, defaults, validation redisplay, editing, persistence and legacy reads.
- With design unavailable and implementation available, verify a skipped ticket waits until ready, starts implementation directly, runs implementation hooks only and reaches Test without design history or a design file. Verify unavailable implementation blocks startup.
- Verify ordinary and legacy tickets retain design-first behavior. Test rendered prompts with and without a design, including resume after an interview.

Run `.\mvnw.cmd test` and `.\mvnw.cmd checkstyle:check` after implementation. Tests unrun for this design-only step.