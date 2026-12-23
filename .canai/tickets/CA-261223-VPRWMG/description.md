## Background

Canai retains ticket implementation and merge workspaces after tickets reach Test and Done. The investigation found approximately 23.6 GiB of accumulated workspace data on one board, with generated build output accounting for most of the space.

GitTicketCli already supports recreating a missing implementation checkout from the saved ticket branch and original base. Reverts use recorded merge commits and a separate checkout.

## Required behaviour

Automatically reclaim clean, recoverable ticket workspaces after a successful handoff to Test. Publication must be confirmed, the tested revision recorded and all workers and hooks using the workspace finished. TicketPublication invokes the manual testing hook after persisting Test, so the status transition alone is insufficient to trigger deletion.

Apply the same eligibility and safety checks to existing workspaces, including those belonging to archived tickets with a confirmed Test handoff. Provide recurring cleanup so existing workspaces and interrupted cleanup attempts are handled automatically.

Remove eligible implementation checkouts, completed merge checkouts and their associated temporary testing mirrors, including disposable build output. Cover both integrated implementation publication and separate merge workflows.

## Safety and recovery

- Verify that the saved ticket branch, original base and relevant published commits remain available independently of the workspace.
- Preserve workspaces containing unpublished commits, uncommitted work, unresolved merges or pending recovery operations. Skip cleanup whenever eligibility or recoverability cannot be established.
- Coordinate cleanup with ticket execution and state changes so a newly claimed worker or requested fix cannot race with deletion.
- Restrict deletion to positively identified, Canai-managed workspace directories. Protect unrelated files and prevent traversal outside the intended directories.
- Make cleanup repeatable and tolerant of missing directories, interrupted attempts and temporary filesystem failures. Cleanup failures must leave the successful Test handoff intact and allow later retry.

## Preserve existing behaviour

Keep ticket branches, Git references, ticket history, tested revision records, verification evidence, reports, screenshots and execution and hook logs. Preserve the ability to request fixes, revert tested changes and complete releases after cleanup.

Investigation history, Codex session retention, general run-log retention and unrelated workspace types are outside this ticket.