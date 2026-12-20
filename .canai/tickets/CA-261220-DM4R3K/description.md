## Purpose

Complete the private Matrix setup experience by moving encrypted-room verification into the board UI. The existing integration requires manually prepared trusted device fingerprints and encryption configuration. Preserve its security guarantees while removing the need to edit configuration files.

## Device verification

Show the sender device identity and fingerprint, detected room encryption state and joined recipient devices. Group devices by Matrix account and distinguish trusted, unverified, changed and missing devices.

Provide explicit actions to verify a fingerprint, remove trust and refresh device information. Explain how to compare fingerprints through an independent trusted channel. Never automatically trust newly discovered devices or silently accept a changed fingerprint.

Keep trust and encryption state in the board's private runtime storage. Preserve the existing Matrix SDK, persistent encrypted store and device identity across restarts. Do not implement custom cryptography or silently replace a lost encryption identity.

## Delivery and recovery

Explain which devices prevent encrypted delivery and provide corrective actions in the editor and Problems. Allow a test message after verification. Preserve encrypted article announcements, replies, standalone alerts, transaction identifiers and recovery from uncertain delivery outcomes.

Never downgrade an encrypted room to plaintext. Keep explicit permission for unencrypted rooms separate from device trust.

Update the Matrix setup and recovery guidance to cover browser-based configuration, private homeservers, required runtime components and device replacement. Interactive chat and general Matrix account administration remain excluded.