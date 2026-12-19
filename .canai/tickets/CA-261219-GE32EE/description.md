## Purpose

Allow Canai to publish operational alerts and development blog announcements to configurable Slack channels while preserving a readable conversation history for each article.

## Configuration and delivery

Implement a Slack notification provider with secure workspace credentials, channel identification, named destinations, individual subscriptions and a test message action. Document the minimum Slack app permissions needed for the supported behavior.

Prefer the Slack Web API `chat.postMessage` for delivery because it returns the message timestamp needed to associate future replies with their parent. Incoming webhooks alone do not return that identifier. Avoid requiring broad message-history access when the stored delivery receipt is sufficient.

Use Slack formatting or Block Kit to present the public blog title, excerpt, status, article link and optional published screenshot. Supply useful plain-text fallback content for notifications and accessibility. Render operational alerts as concise independent messages. Escape user-provided content to prevent unintended mentions or formatting.

## Reply behavior

Store the original message timestamp and channel per destination and article. Post significant updates as new threaded replies using the original parent timestamp. If the parent is confirmed unavailable or deleted, send a new standalone announcement and retain its timestamp as the replacement parent. Do not edit previous messages.

Handle Slack API errors, rate limits, revoked tokens, missing permissions and unavailable channels through the shared delivery policy. Treat temporary and ambiguous failures separately from confirmed missing parents.

## Scope

Outbound messages only. Exclude Slack commands, interactive actions, incoming event processing and ticket management. Use simulated Slack API responses for automated verification.