## Problem

Implementation tickets can become permanently blocked even though their checkout contains every required dependency. This happened to CA-261219-NNJYFG and CA-261219-ZKMQ8C after both started from the verified merge of CA-261219-GHE6VE.

GitMergeCli.retains replays the prerequisite's original changes against the current revision. Legitimate subsequent edits to files introduced by the prerequisite can cause replay conflicts. DependencyGate interprets these conflicts as missing changes. Refresh preserves the edits, so the same failure recurs.

GitTicketRefresh also records a workflow restart before completing the workspace replacement and updating its recorded base. An interrupted refresh can leave ticket state inconsistent with the actual checkout.

## Required behavior

Correct dependency verification across scheduling, execution, resume, merge and board reporting. Accept legitimate subsequent development while retaining protection against missing dependencies and genuine reversions, including external rollbacks where the original merge remains in Git history. Distinguish genuinely outdated checkouts, missing changes and inconclusive verification.

Automatically refresh a genuinely outdated checkout once when the ticket is idle, its workspace is clean and no unanswered interview or other blocking operation prevents recovery. Persist the attempt against the ticket and required dependency revision so repeated scans, concurrent workers and application restarts cannot produce retry loops. An unrelated advance of testing must not reset that allowance.

Preserve committed implementation work, interview history and the previous checkout. Make refresh recoverable across failures during workspace replacement, reference updates and ticket persistence. Publish a successful workflow restart only when the replacement is ready and consistent. Record the attempted recovery and outcome in ticket history.

When automatic recovery is unsafe, unsuccessful or exhausted, expose a clear reason and the appropriate manual recovery options. Preserve existing protections against uncommitted work, conflicting changes and active workers.

## Design consideration

Establish how Git evidence distinguishes genuine reversions from legitimate modifications. Commit ancestry alone cannot detect every rollback. Inconclusive evidence must be reported accurately without repeatedly refreshing the same checkout.