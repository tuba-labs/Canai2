Canai currently receives structured dependencies from investigation breakdowns, but InvestigationPromotion converts them into plain text in the ticket description. The background worker consequently has no way to enforce execution order.

## Ticket dependencies

Add a searchable, multi-select **Depends on** field to ticket creation and editing. Show ticket titles and IDs. Persist each relationship independently using stable TicketIds, following the existing ticket child repository pattern. Prevent self-dependencies, circular dependencies and deletion of prerequisites with active dependants.

## Investigation suggestions

Preselect AI-suggested dependencies and allow users to edit them. Registering a suggestion must automatically include its unregistered prerequisites recursively. Show which additional tickets will be created before registration. Reuse existing registrations and preserve individual ticket options, edits and registration receipts. Support both quick registration and the full ticket editor.

Stop appending generated dependency text to descriptions. Keep existing descriptions intact and avoid interpreting arbitrary prose as scheduling instructions.

## Background worker

A ticket may be marked Ready while waiting for dependencies. Keep it in To do and display clickable links to outstanding prerequisites on its board card.

A dependency is satisfied when its prerequisite enters **Manual test** following successful publication to the testing branch. Manual approval and release are unnecessary. Successfully completed tickets also satisfy dependencies.

Prerequisites that are still pending, running, awaiting input, failing manual testing, canceled, reverted, missing or archived after failure must block new dependent work.

Enforce eligibility during queue scanning and recheck before starting work. Priority, parallel workers and Skip design must respect dependencies. Preserve existing scheduling behaviour for independent tickets.

This allows an entire investigation breakdown to run unattended while ensuring each ticket starts with its prerequisites available on the testing branch.

## Scope

Apply dependency checks when starting tickets. Automatic cancellation or rollback of already-running dependants if a prerequisite subsequently fails manual testing remains outside this change.