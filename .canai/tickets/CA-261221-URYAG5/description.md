## Objective

Allow customers to build and deploy their applications on a configurable schedule instead of deploying after every ticket merge. Simplify Canai's own restart behaviour by using the existing safe managed handover automatically.

On a busy board, tickets may finish every minute while a build and deployment takes ten minutes. Customers should be able to batch those changes into one deployment without accumulating deployment jobs or interrupting ticket processing.

## Per-board deployment scheduling

Make scheduled test deployments available independently to each board, including installations that do not use Canai's managed deployment launcher.

Allow customers to configure their deployment script and choose between two scheduling modes.

- An interval selected with a slider ranging from **1 minute to 24 hours**, inclusive. Display the selected duration clearly.
- A fixed daily time with minute precision, such as **02:02**.

Respect the customer's chosen schedule even when the interval is shorter than a typical deployment. Support long-running builds, including the ten-minute example.

Scheduled execution must provide an alternative to deploying through the immediate **Begin manual test** hook. Avoid duplicate deployment triggers and preserve unrelated stage hooks. Existing boards using immediate hooks must remain functional.

Follow the ui-design skill for settings changes. Clearly distinguish customer application deployments from Canai's own managed deployment controls.

## Detecting and deploying changes

- On the first scheduled check without a recorded successful deployment, deploy the current revision of the board's configured testing branch.
- On subsequent checks, detect any new merges into that testing branch since the last successful deployment, including merges made outside Canai.
- Build and deploy the latest applicable testing revision once, regardless of how many tickets or merges have accumulated.
- Skip the build and deployment when there are no new merges to deploy.
- Associate each deployment attempt with the exact revision selected for that build. Changes merged while it runs remain eligible for a later deployment.
- Persist the testing branch, successfully deployed commit and successful completion time independently for each board. Retain this information across Canai restarts.
- Advance the recorded deployment only after success. Failed attempts must leave the previous successful deployment intact.

Reuse the existing `ManualTestHookSuccesses` and `ManualTestHookCoverage` behaviour where appropriate. A single successful deployment can cover multiple tickets whose verified merges are included in the deployed revision. Preserve accurate Manual test indicators and distinguish successful hook execution from confirmed deployment where applicable.

## Scheduling and failure handling

- Allow only one scheduled deployment at a time for a board.
- Skip checks that occur while its deployment is running. Do not accumulate missed checks or start an immediate catch-up deployment when the running job finishes.
- Retry failed deployments automatically at the next scheduled check, even if no additional merge has occurred.
- If Canai is offline at a scheduled time, wait for the next scheduled occurrence after startup. Do not perform an immediate catch-up deployment.
- Keep deployment failures visible through the existing operational diagnostics and preserve useful execution logs.
- Ensure customer deployments operate independently of Canai's restart mechanism and do not trigger application replacement.

## Simplify Canai restarts

Remove **Restart behaviour** from Board settings and eliminate the `DRAIN_ALL` policy, its restart queue scheduling and obsolete explanatory text. Preserve compatibility with existing saved settings, including boards previously configured to drain all work.

Always use the existing **Restart as soon as safe** behaviour for managed Canai deployments.

- Allow eligible managed Codex executions to continue through application replacement without waiting for those executions to finish.
- Reconnect to outstanding runs before scheduling competing ticket work. Collect results completed during handover without repeating prompts, losing progress or duplicating workflow transitions.
- Preserve original response timing, token usage, reports and exchange identities.
- Resume queued tickets and subsequent workflow steps on the replacement instance, respecting application-wide pause and scheduling limits.
- Retain the existing managed handover safeguards for Git operations, local writes, non-transferable AI operations, draft preservation, notification delivery, publishing, exclusive runtime ownership and rollback.
- Update restart notices so they accurately explain the handover without implying that every running ticket must finish.

Preserve the existing managed Canai deployment launcher, manual deployment capability and confirmed running-revision evidence. Keep standalone shutdown, intentional agent-service upgrades and release candidate deployment separate from ordinary managed restarts.

## Verification

Update deployment documentation and affected settings, restart and scheduling tests. Use controlled clocks and offline process and Git fixtures for deterministic scheduling scenarios. Verify settings and restart notices in a browser. Preserve the existing integration coverage for uninterrupted agent execution, results arriving during handover and rollback.

## Open questions

- Should the existing application-wide **Automatic test deployments** and **Deployment interval** controls for Canai itself be hidden when no managed launcher is configured, or remain visible with clearer explanations?
- Should customer scheduling use a dedicated per-board deployment command or a scheduled execution mode for the existing **Begin manual test** hook? How should commands containing individual ticket placeholders behave when several tickets are deployed together?
- Should scheduling be disabled by default, and how should existing immediate deployment hooks be migrated when a customer enables scheduling?
- Should successful completion require the deployment script to exit with status zero after completing deployment, or should asynchronous external build systems also be supported? If asynchronous execution is supported, how should completion be confirmed?
- Should scheduled deployments have their own configurable timeout or share the existing stage-hook timeout, which currently defaults to 30 seconds?
- Should fixed daily deployment times use the Canai server's local time zone, consistent with the existing Dreaming schedule, or allow a separate time zone per board?