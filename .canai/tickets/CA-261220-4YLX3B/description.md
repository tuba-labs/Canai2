When another change reaches the testing branch while a ticket is being merged, Canai currently moves the ticket to Needs input with TARGET_CHANGED. The user must manually select Retry, even though no decision is required.

Automatically retry these merges using the existing retry mechanism.

Preserve the completed implementation and ticket branch.
Prepare a fresh merge against the latest testing revision.
Apply the normal merge verification requirements, accounting for intervening changes.
Allow up to three automatic retries per merge operation. If exhausted, move the ticket to Needs input with an explanation.
Record each retry and its reason in ticket history, including the previous and new testing revisions.
Show that the merge is being retried in the ticket's progress.
Preserve all existing publication safeguards. Never overwrite newer testing changes.
Limit this behavior to testing merges where Canai confirms the target changed before any push was attempted. Leave deployment, uncertain publication outcomes and unrelated failures unchanged.
Acceptance criteria

A competing update during a merge results in an automatic retry without human intervention.
Both changes are preserved when the retry succeeds.
Repeated competing updates eventually result in Needs input.
Genuine merge conflicts and verification failures follow their existing handling.
Automated integration tests cover successful recovery and retry exhaustion.