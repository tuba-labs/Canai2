## Purpose

Allow Canai to send outbound operational alerts and development blog announcements to configurable Discord channels.

## Configuration and delivery

Implement a Discord notification provider with named destinations, secure credential handling, channel selection or identification, a connection test and actionable configuration errors. Support multiple destinations with separate event subscriptions.

Use Discord's bot API for native message replies and message identification. Incoming webhooks may be offered for simpler standalone delivery if useful, provided their reply limitations are explicit. Do not require a continuously connected Discord gateway or incoming command handling.

Render readable Discord messages using appropriate formatting and rich embeds. Blog announcements should include the published title, status, short excerpt, permanent article link and an optional public screenshot. Operational alerts should clearly identify the board, affected ticket or event and required action. Prevent ticket content from generating unintended user, role or everyone mentions.

## Reply behavior

Save the identifier of each original blog announcement. Send significant updates as new replies to that announcement. When the referenced message is confirmed missing, send a standalone replacement and retain its identifier for future updates. Do not edit the old message. Keep each reply meaningful without its parent.

Respect Discord rate limits and distinguish rejected credentials, missing channel permissions, deleted messages, deleted destinations, transient failures and uncertain delivery outcomes. Integrate with shared retry and Problems reporting.

## Scope

Outbound delivery only. Exclude Discord commands, interactive chat, ticket mutations and user account authentication through Discord. Use simulated Discord HTTP responses for automated tests.