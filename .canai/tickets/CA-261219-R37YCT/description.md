## Background

A deployment currently causes `WorkDrain` to reject HTTP writes immediately, before waiting for active ticket workers to finish. This can leave Canai effectively read-only for the entire duration of an implementation, preventing users from registering tickets, approving memories and conducting investigations.

The ticket engine already supports suspending new work while existing workers finish and their leases remain valid. Separate this scheduling restriction from the final write freeze.

## Restart pending

When the launcher requests a restart, immediately suspend scheduling of new ticket workers across all boards. Allow existing workers to finish normally, maintaining their leases and recording their results.

Keep ordinary application functionality available, including ticket registration and editing, memory approvals, interview answers and investigations. Persist newly submitted work normally so eligible tickets can start after restart.

Display a subtle application-wide notice in the shared navigation, for example:

> Restart pending · Waiting for 2 running tickets to finish. New tickets will start after restart.

## Finishing interactive AI operations

Investigations run independently of their initiating HTTP requests. The current shutdown procedure can interrupt them because they are outside the ticket worker drain.

Once the last active ticket worker finishes, stop accepting new long-running AI operations, including investigation messages, retries, ticket suggestions, ticket rewrites and model pricing suggestions. Allow already accepted operations to finish and persist their results. Keep ordinary writes available during this remaining wait and update the pending notice to explain which operations are finishing.

This remains part of the user-visible Restart pending stage. The cutoff prevents a continuous stream of new AI operations from postponing deployment indefinitely without extending the general write freeze.

## Restarting

Once active ticket workers and previously accepted interactive AI operations have finished, atomically close admission to new mutations. Allow already admitted writes and outstanding harness cancellations to finish before confirming shutdown readiness to the launcher.

Continue serving read-only content until shutdown. Retain server-side enforcement with HTTP 503 responses for rejected mutations.

Display a prominent application-wide notice, for example:

> Canai is restarting · Changes are temporarily disabled. We'll reconnect automatically.

Update already-open pages as the restart progresses. Preserve unsaved form input during the interruption, reconnect automatically when Canai becomes available and restore normal interactions with valid session state. Avoid automatically resubmitting mutations or promising a fixed restart duration.

## Constraints

- Preserve the existing launcher and JMX shutdown contract, worker lease renewal, result persistence and deployment handling when the testing branch advances during a restart.
- Coordinate admission and completion tracking safely so operations cannot start unnoticed during a phase transition.
- Handle configurations with no active ticket workers or with the ticket engine disabled.
- Use the ui-design skill for UI changes and keep restart notices consistent across board, ticket, investigation and settings pages.
- Update existing drain tests that currently expect immediate write rejection. Add deterministic concurrency and HTTP coverage using fixtures and test doubles. Run the targeted `PowerShellDeploymentIT#waitsForWorkAndDeploysTheRevisionPublishedDuringDrain` integration check.

Changes to deployment build strategy, forced cancellation of healthy operations and configurable restart scheduling are outside this ticket.