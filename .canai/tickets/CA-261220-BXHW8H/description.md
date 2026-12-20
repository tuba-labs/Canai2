Implement Matrix notification delivery through the JVM client while preserving Canai’s existing MatrixClient, MatrixProvider and notification delivery contracts.

Support encrypted rooms and explicitly authorized unencrypted rooms, managed senders, manual devices and inherited application destinations. Preserve notification subscriptions, test messages, operational alerts, publication announcements and replies to previously published events.

Use Canai’s existing transaction identifiers when sending Matrix events. Retain idempotent retry behavior across restarts and lost acknowledgements, shared rate-limit handling and the distinction between temporary failures and configuration or trust failures. Preserve the original event type and transaction scope during uncertain retries. Only confirmed missing or redacted parent events may trigger a standalone replacement.

Use Trixnity’s room event API and encryption services without introducing a second independent delivery queue that could duplicate Canai notifications. Keep existing credential-free feedback and Problems reporting. Preserve the rule that only the intended room receives notifications.

Provide verification against a disposable HTTPS Matrix homeserver with a separate recipient device. Exercise the packaged application on Windows and Linux without external Matrix installation steps. Retain offline fixture coverage for automated testing.