Cancel ticket `${ticket.id}`. Use the recorded ticket branch `${ticket.branchName}`. For older
tickets with an empty branch name, check the legacy ref `canai/${ticket.id}`.

${fullTicket}

${operation}

Inspect Git history, the ticket worktree and the board remote. If `${deploymentBranch}` is
unconfigured, report failure. If the ticket's changes reached that branch, stop and report
that a release correction is needed.

Preserve published candidate branches and their tested commits. If a candidate contains this
ticket, identify it in the summary for the next manual build from the remaining ready tickets.
Clean up a partial merge only in the unpublished candidate identified by the operation
and only when you can verify the ticket's changes and preserve other tickets in the build. If
changes reached another shared branch or a partial merge cannot be safely cleaned up, report
failure and identify the affected ref.

After verifying any required cleanup, remove the ticket's worktree when safe and delete only its
branch locally and on the board remote. Check both refs afterward. Already absent refs and already
reverted changes count as completed work. Preserve unrelated work and the board's ticket data.

Report `canceled` only after verifying the required cleanup and both ticket refs. Include a
factual summary, any reverting commit IDs, and the outcome for each ref. If ownership, access,
or the outcome cannot be verified, report `failed` with the reason and the steps already completed.
