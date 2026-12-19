## Purpose

Give Canai a shared service for delivering outbound notifications to multiple messaging platforms. Support public development blog announcements and private operational alerts as independently configurable categories.

## Configuration

Provide application-level notification settings with board-specific overrides. Users can configure multiple named destinations, enable or disable them independently, select individual event types and send a test notification. Keep credentials and destination secrets outside Git, ticket records, prompts, agent environments and logs. Follow the existing settings UI design conventions.

Discover notification providers through Spring using a shared contract. Keep provider-specific authentication, formatting and remote API behavior behind that contract.

## Blog announcements

Consume the typed `ReportPublished` event from the GitHub Pages publishing workflow. The event is present in the inspected pending implementation but absent from the current testing commit. Reconcile the integration with the merged contract during implementation.

Support initial publication, approval, rejection, resubmission and confirmed withdrawal as independently selectable events. Avoid announcing every individual test result or routine article update. Use the permanent article URL, public title, status and a short excerpt from the published report. Support an optional published screenshot where practical. Extend the public event projection if necessary. Do not generate additional AI summaries or expose private ticket information.

Account for the delay between updating the publishing branch and the article becoming available on GitHub Pages. An unsuccessful publication must never produce a success announcement.

## Delivery and conversation history

Deliver asynchronously through a durable queue with independent delivery records per destination. Preserve delivery state across restarts and deduplicate repeated events using stable identifiers, including the board, ticket, publication revision and destination.

Each significant blog update creates a new message. Reply to the original announcement whenever supported and available. If the original has been deleted, expired or is otherwise confirmed unavailable, publish a standalone message and remember it as the new parent. Every update must remain understandable independently and include the article URL. Never edit earlier announcements.

Distinguish missing parents, transient failures, ambiguous delivery outcomes and permanently unavailable destinations. Retry transient failures with backoff. Use provider-supported idempotency and reconciliation where available. Report persistent failures through Problems without blocking ticket processing or blog publication. Recover missed deliveries if publication was recorded before a listener could persist its notification.

## Scope

Use a simulated provider for automated verification. Exclude concrete messaging integrations, incoming commands, interactive chat, email delivery and ticket management through messaging platforms.