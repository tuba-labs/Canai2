## Problem

Canai suspends blog publishing and notification delivery as soon as restart preparation begins. A deployment waiting for long-running tickets can therefore prevent messages from reaching their destinations for many minutes.

This was observed with Matrix notifications. Previously working deliveries stopped, new blog reports accumulated and even manually requested test messages remained queued.

`RestartAdmission` currently rejects background work during `PREPARING`. Both `ReportSchedule` and `NotificationSchedule` require that permission. The Send test action uses the same durable notification queue.

## Required behaviour

Publish blog entries and dispatch eligible notifications as soon as they become available, including throughout restart preparation. Trigger asynchronous processing promptly when new work is recorded, retaining scheduled polling for recovery and retries.

Apply this to all notification providers, including automatic notifications, publication announcements, replies and manually requested test messages. Test messages must remain independent of blog publication and delivery subscriptions.

Keep the current application instance responsible for publishing and delivery until the final handover. Follow the existing restart admission pattern used for ticket reconciliation, which allows work during preparation and tracks it until completion.

At the final handover, stop admitting new publishing and delivery operations. Wait for admitted operations to finish and persist their results before transferring ownership. Ensure newly arriving work cannot indefinitely postpone the handover.

Preserve pending deliveries, publication records, retry schedules, transaction identifiers and conversation history across restarts. An unavailable external service must not prevent deployment indefinitely. The replacement instance must resume outstanding work automatically.

## Constraints

Keep existing restrictions on new ticket workers and unrelated background jobs. Preserve publication consent, subscription settings, article availability checks, provider-specific delivery guarantees and Matrix encryption protections. Maintain exclusive runtime ownership and existing standalone shutdown and deployment recovery behaviour.

Cover the restart interaction with deterministic automated integration tests using controlled workers and external service fixtures.