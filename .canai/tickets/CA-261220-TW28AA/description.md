## Purpose

Allow Canai to manage Matrix credentials and persistent device state for individual boards without requiring users to create configuration files manually. The existing Matrix integration reads device configuration from a shared runtime directory and identifies devices by their Matrix device ID.

## Implementation

Introduce board-scoped storage for managed Matrix sessions under the private Canai runtime, outside both Git checkouts. Give each managed session a stable identity and associate destinations with it. Allow multiple rooms on the same board to use the same session without duplicating encryption state.

Persist the access token, homeserver, sender identity, device identity, generated encryption store passphrase, trusted fingerprints and required synchronization state. Keep sensitive records separate from display settings and delivery receipts. Restrict filesystem access to the Canai service account and administrators. Reject unsafe storage locations and insecure permissions with actionable feedback.

Preserve existing manually configured Matrix destinations and app-level defaults. Keep board-managed credentials isolated from other boards and prevent accidental modification of inherited credentials.

Preserve the existing delivery guarantees for queued messages, transaction identifiers, encrypted sessions and article reply history. Credential replacement for the same device must preserve its identity. Changing the destination identity must prevent outstanding deliveries from reaching a different recipient.

Keep credentials out of Git, logs, prompts, command arguments, error messages and rendered responses.