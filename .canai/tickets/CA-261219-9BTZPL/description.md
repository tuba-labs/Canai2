When Codex reports a `build_conflict` during a merge, Canai currently parks the ticket and requires a human to request rework, even when Codex has already diagnosed the necessary correction.

Automatically initiate the existing Rework on latest testing branch workflow once for an eligible build conflict before the ticket's first publication to testing. Preserve the original implementation, incorporate the latest testing revision and provide Codex with the failed merge's explanation and progress.

Allow Codex to correct affected production code and tests during rework. Explicitly instruct it to preserve the intent and coverage of existing tests and never weaken assertions merely to achieve a passing build. Verify the correction and proceed through the normal merge workflow.

Keep the existing merge restrictions and independent Git verification intact. Changes outside Git's conflicted files belong in the implementation rework step.

Persist the automatic rework decision so worker restarts, repeated scheduling and concurrent activity cannot cause duplicate attempts or an unlimited recovery loop. Respect existing ticket locks, execution leases and rework eligibility rules.

If the subsequent merge reports another build conflict, park the ticket for human intervention with the existing manual recovery options. Preserve the failure history for inspection.

Other failure types, requests for input, reverts, release operations and corrections following manual testing retain their existing behaviour.