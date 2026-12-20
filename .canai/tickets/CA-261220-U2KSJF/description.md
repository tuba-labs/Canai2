## Background

Canai currently stops accepting new ticket work when restart preparation begins and waits for active workers to finish. A deployment can therefore interrupt a sequence of queued tickets between workflow steps.

Allow each board to choose how much work should finish before a managed restart proceeds.

## Board settings

Add a **Restart behaviour** selector under **Board settings → Scheduling** with two options and concise explanatory text. Follow the ui-design skill and the existing settings layout.

- **Drain current work** — Finish already admitted ticket workers. Leave remaining queued work for the replacement instance. Preserve this as the default for existing and new boards.
- **Drain all work** — Continue processing the board’s existing runnable queue during restart preparation, including automatic workflow continuations, until the selected work finishes or requires intervention.

Persist the choice independently for each board using the existing board settings mechanism. Keep the application-wide pause and resume controls independent.

## Scheduling and restart

Apply each board’s policy during managed restart preparation. Preserve normal scheduling priorities, concurrency limits, dependency checks, maintenance exclusivity and worker lease renewal. A board configured to drain all work must be able to start eligible workers while another board drains only its current workers.

Keep restart status and notices accurate while queued work is draining. Wait for all participating boards before the final handover.

Under either policy, continue publishing eligible blog reports and dispatching notifications, including manually requested test messages, throughout preparation. At final handover, stop admitting new operations and wait for ongoing publishing and delivery attempts to persist their outcomes. Preserve durable retries and exclusive runtime ownership.

Keep unrelated background restrictions, standalone shutdown and failed-deployment recovery intact. Do not globally reopen background admission during preparation.

## Scope for review

The proposed interpretation of **Drain all work** uses a finite cutoff at the beginning of restart preparation. Newly submitted work waits for the replacement instance, preventing continuous arrivals from postponing deployment indefinitely. Confirm whether tickets that become eligible through dependency completion during the drain should also be included. Tickets awaiting human input, manual testing or external recovery must never indefinitely block a restart.

Cover both policies with deterministic automated integration tests and verify the settings and restart notices in a browser.