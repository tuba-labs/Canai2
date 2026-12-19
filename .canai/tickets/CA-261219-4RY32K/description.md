Canai runs on a dedicated machine. Play notification sounds on the user's browser device when background operations complete, with one audible notification per event across all open Canai tabs in the same browser profile and origin.

## Notification events

Provide three distinct, short sounds.

- `investigation_answer` — a completed investigation chat answer. Use the investigation and turn IDs. Exclude previews, progress updates, failed attempts and ticket suggestions.
- `ticket_goes_need_input` — a new actionable blocker in the Needs input lane. Use the ticket ID and blocker reference, including the failed exchange for cancellation failures.
- `ticket_goes_manual_test` — a ticket enters Manual test. Use the ticket ID and responseVersion so subsequent testing iterations produce new notifications.

Include the board ID and event type in every event identity.

## Browser coordination

Reuse the existing board polling and investigation event streams. Expose any missing stable event identifiers through the existing views. Route both sources through a shared browser notification module.

Use Web Locks and a bounded shared history of successfully played event IDs in localStorage. Check the history and await playback under the lock. A delayed board refresh must recognize an answer already announced by the investigation stream. Keep sound history independent of investigation read receipts.

Establish a silent baseline on initial load. Prevent duplicate notifications after refreshes, reconnections and repeated snapshots. Support background tabs subject to browser playback restrictions.

The dedicated machine's HTTP/HTTPS configuration is unconfirmed. Account for environments where Web Locks are unavailable. Provide safe cross-tab coordination or clearly indicate that sounds are unavailable. Never fall back to unrestricted playback in every tab.

## User controls

Provide an Enable sounds control with a user-initiated preview to accommodate browser autoplay restrictions. Allow each notification type to be enabled independently. Remember preferences in the browser and synchronize changes across tabs. Default to sounds disabled.

Handle blocked or failed playback gracefully without marking the event as successfully played or disrupting normal board and investigation updates.

## Scope

Keep playback entirely browser-side. Use existing update mechanisms without introducing additional polling. Cross-device deduplication and notifications when all Canai tabs are closed are outside scope.