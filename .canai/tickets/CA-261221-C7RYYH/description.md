## Purpose

Have the implementation agent verify each Testable goal and explain its findings so human testers can concentrate on uncertainties and failures. Keep human acceptance independent and mandatory for release.

## Configuration

Add an **AI tests** checkbox under Board settings → Ticket defaults, enabled by default. Follow the existing Skip design pattern. Allow individual overrides when registering or editing implementation tickets and when reviewing investigation-generated ticket suggestions. Persist the selection on the ticket so later board default changes leave existing tickets unchanged.

Disabling AI tests leaves ordinary repository verification requirements intact. Limit this feature to implementation tickets.

## AI verification

Add conditional shared instructions to the existing implementation and implementation-resume prompts. Reuse verification already performed and run additional checks where necessary. Avoid a separate testing agent, invocation or workflow stage.

Extend the structured implementation reply with exactly one result per active goal, identified by its stable ID. Support three outcomes.

- **Passed** requires evidence of the check performed and observed behaviour. Code inspection alone is insufficient for behavioural goals.
- **Failed** explains the expected and actual behaviour, attempted repairs, remaining problem and any information that could help resolve it.
- **Unable to test** explains the limitation, any partial verification and what the human should check.

Attempt to resolve confirmed failures during implementation and retest affected behaviour. Avoid automatic retry loops. Reassess all active goals during reimplementation.

Validate results against the goals supplied to the invocation. Preserve compatibility with existing prompt overrides and historical reply contracts. Store AI evidence separately from human responses, associated with the implementation exchange, revision and tested goal text. Preserve history across corrections and goal edits. Reassess evidence when merge changes affect its validity.

## Testable goals and board

Show separate AI and Human rows for each goal, each with its own status and comment. AI evidence is read-only. Retain human Yes/No controls, comments and attachments during Manual test. Show Not tested where evidence is absent and distinguish disabled AI testing from an attempted but unverifiable goal.

Show separate AI and human progress counts on Manual test cards. Warn during bulk approval when selected tickets contain failed or unverified AI results. AI results must never populate human acceptance or independently satisfy release readiness.

## Handling confirmed failures

When an AI goal remains failed after attempted repairs, preserve the implementation and pause before merging into testing. Use the existing Needs input lane with the reason **AI tests failed**. Show failed goals first, including evidence and attempted repairs. Unable to test alone does not cause this pause.

Offer three human decisions.

- **Revise and resend** allows changes to the description, Testable goals or additional implementation instructions. Require at least one meaningful change. Preserve existing work, provide the previous failures and attempted repairs to the resumed implementation, and reassess the design against revised requirements. Keep the ordinary ticket editor restricted to To do tickets.
- **Merge for manual testing** requires explicit confirmation. Preserve failed results and record the decision against the reviewed revision. Continue through normal merge, build and verification safeguards. A changed implementation requires a fresh decision.
- **Cancel ticket** uses existing cleanup and archival safeguards where cancellation is available.

Record human decisions and accompanying comments in ticket history. Reject stale decisions against superseded attempts. Avoid offering an unchanged resend that would consume another implementation run without new information.

## Ask AI

Establish and document a standing rule that every Needs input decision offers **Ask AI**, including AI test failures. Reuse the existing contextual advice conversation and make it available independently of the AI tests checkbox. Provide relevant evidence, attempted repairs and available recovery options. Advice must remain read-only and must never submit a decision, change requirements, approve tests or resume work automatically.

## Open decision for review

Cancellation is already restricted after a ticket has entered Manual test. Consider allowing the human to abandon only the unsuccessful correction and return to the previous failed Manual test iteration, retaining its history and existing revert option. Do not weaken the safeguards protecting changes already merged into testing.