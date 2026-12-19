## Purpose

Support outbound notifications to rooms on a user-configured Matrix homeserver, including rooms with end-to-end encryption enabled. Allow Canai to post alerts and article updates without providing an interactive chat interface.

## Configuration

Provide a configurable homeserver URL, dedicated Matrix sender account, secure authentication, destination room identification, connection status and test message action. Support multiple destinations with independent subscriptions.

Recommend a dedicated Canai account because Matrix suppresses push notifications for messages sent by the receiving user's own account. Document how to invite the sender, grant posting permission and establish device trust.

## Encryption and delivery

Select a maintained Matrix client SDK or established integration that supports encrypted room delivery. Evaluate Java compatibility, packaging, persistent device state and unattended operation during design. Keep encryption implementation within the selected library.

Persist the device identity, encryption state and necessary synchronization state securely outside Git. Perform the synchronization and key management required for encrypted delivery without processing incoming chat commands. Detect encrypted rooms and never silently downgrade to plaintext. Provide actionable Problems when authentication, device trust or encryption state requires intervention.

Use ordinary text messages suitable for user notifications rather than relying on the normally suppressed Matrix notice type. Include the public blog title, excerpt, status, permanent URL and optional public screenshot where supported. Operational alerts remain standalone messages.

## Reply behavior

Store the original Matrix event identifier for each article and destination. Send significant updates as new replies to that event. Handle missing, redacted or inaccessible parent events securely. When the parent is confirmed unavailable, send a new standalone announcement and remember its event identifier. Do not edit older announcements.

Use stable Matrix transaction identifiers for retries where supported. Respect rate limits and distinguish transient transport failures from authentication, permission and encryption failures.

## Scope

Exclude hosting a Matrix server, interactive chat, incoming commands, ticket mutations and general-purpose message synchronization beyond what encrypted delivery requires. Use offline fixtures and simulated client behavior for automated tests. Verify interoperability with a dedicated non-production encrypted room through a manual integration scenario.