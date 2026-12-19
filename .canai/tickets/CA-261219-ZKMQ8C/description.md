## Purpose

Notify users when Canai needs their attention or completes important work, including while the browser is closed. Allow operational destinations to be configured independently of public development blog announcements.

## Events

Provide individually selectable notifications for:

- Ticket needs human input
- Ticket enters manual testing
- Ticket execution fails or returns an invalid reply
- Ticket completes
- Investigation answer becomes available
- A new board problem is detected

The existing browser notification logic already identifies investigation answers, ticket blockers and manual testing iterations. Use the corresponding persisted workflow evidence on the server. Preserve existing browser notification and sound behavior.

Distinguish interview questions from execution failures so one blocker does not produce duplicate alerts under different event types. Identify manual testing iterations by their response version and investigation answers by their completed chat turn. Distinguish actual completion from cancellation, withdrawal and other terminal outcomes in the displayed wording.

## Delivery

Send concise standalone messages containing the board name, relevant ticket or investigation reference, event description and a usable Canai link when configured. Keep sensitive details out of alerts by default. Do not include raw prompts, agent responses, private feedback, authentication information or diagnostic logs.

Generate notifications after successful workflow changes. Deduplicate by stable event identity across polling, retries and restarts. Establish a baseline for existing records when notifications are enabled so historic activity does not cause a flood of alerts.

Board problem notifications should identify newly occurring problems and allow a resolved problem to be announced if it genuinely recurs. Prevent notification delivery failures from recursively generating further delivery alerts.

## Scope

Operational alerts remain independent messages. Exclude inbound responses, ticket actions through messaging platforms and public blog publication.