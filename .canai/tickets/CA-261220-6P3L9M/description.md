## Purpose

Show a compact indicator on Manual test cards when the configured Begin manual test hook has completed successfully against a testing branch revision containing the ticket's current changes.

This helps testers distinguish tickets covered by a hook execution from tickets still waiting for one, particularly when the hook has been temporarily disabled.

## Behaviour

- Display a visually distinct, accessible badge on covered Manual test cards. Use wording such as “Hook succeeded” and explain its meaning in a tooltip.
- A successful hook covers every Manual test ticket whose current verified merge commit is included in the revision passed to that hook, including tickets merged while the hook was disabled.
- When a ticket returns for another testing iteration, evaluate its new verified merge commit independently. Previous coverage must not automatically carry over.
- Disabled, missing, failed, interrupted or timed-out hooks must not establish coverage. Preserve coverage established by previous successful executions.
- Tickets without sufficient evidence remain unmarked.

## Implementation guidance

TicketIntegration already supplies the verified publication commit to TicketStageHooks. Extend the existing execution path to distinguish successful completion from skipped and failed execution. Record success only after the configured command exits with status zero. Existing log files alone are insufficient evidence because they are created before command execution.

Persist the latest successful hook commit independently for each board and testing branch, following the existing DBO and service conventions. Reuse the verified merge stored for the ticket's current responseVersion and the existing Git ancestry check to determine coverage. Avoid modifying every covered ticket or advancing ticket versions.

Integrate coverage with the existing board card cache and polling mechanism. Refresh affected cards when coverage changes, without performing Git operations for every unchanged board poll. Preserve existing Manual test card controls, selection and layout on desktop and narrow screens.

## Scope and exclusions

Canai guarantees only that the configured hook completed successfully. A hook may queue asynchronous work. Do not monitor that work, inspect deployment receipts, verify running builds or claim that deployment succeeded.

Keep existing hook invocation frequency, duplicate-execution protection, failure reporting and non-blocking workflow behaviour unchanged. Do not introduce new deployment settings or change manual testing, approval or release eligibility.

Existing installations without recorded success start with no coverage evidence. A subsequent successful execution can establish coverage for existing tickets.

Include focused automated tests for hook outcomes, persistence, commit membership, testing iterations and board refresh. Verify the rendered cards and interactions in a browser.