## Purpose

Simplify the release workflow by removing the individual **Ready for history** decision. Changes are already merged into the testing branch when tickets reach Manual test. Requiring readiness on every ticket adds a separate approval step that can block the entire release without changing which tickets it contains.

## Release workflow

- Remove the **Ready for history** control from Manual test and the corresponding per-ticket readiness requirement from release creation, preparation retries, acceptance and final tagging.
- Keep **Ready** in To do and preserve its existing scheduling behaviour.
- Rename the existing **Accept release** action to **Accept release candidate** and make it the sole release sign-off.
- Starting a release candidate continues to capture the testing revision and its included tickets and deploy that revision.
- Preserve the existing acceptance workflow that tags the captured revision and automatically moves its included tickets to history. Tickets merged afterwards remain in Manual test for a subsequent release.
- Abandoning a candidate leaves its included tickets in Manual test.
- Preserve all other release safeguards, including checks for unfinished corrections, changed testing iterations, revision mismatches and release recovery.

## Manual testing

Keep manual test results independent of release approval. Tickets without testable goals and tickets with all goals passed produce no warnings. Failed or incomplete manual tests produce non-blocking warnings when starting and accepting a candidate. Preserve recorded results and existing correction and revert actions.

## Kanban board

Keep the existing Manual test column. Show an **In release candidate** badge on cards belonging to the active candidate, using its captured membership. Tickets added to testing after the candidate was captured must remain distinguishable.

Add a three-state filter button at the top right of the Manual test column. The button cycles through **All → RC → Non-RC → All**, with **All** as the default.

- **All** shows all Manual test tickets.
- **RC** shows only tickets included in the active release candidate.
- **Non-RC** shows only tickets outside the active release candidate.

The filter affects only the Manual test column. Keep it compatible with existing board search, visible ticket counts, selection actions and automatic refresh. Membership badges and filtering must reflect changes to the active candidate even when unchanged ticket cards are reused.

Retain the active release panel, its included-ticket list and release progress display. Follow the existing board design and the ui-design skill.

## Scope

Do not introduce another Kanban column or a replacement per-ticket release approval status. Preserve the existing release membership snapshot and unrelated ticket workflows. Update affected instructions, user-facing explanations and tests to reflect the revised workflow.