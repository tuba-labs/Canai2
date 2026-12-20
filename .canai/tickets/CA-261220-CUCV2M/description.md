## Background

Canai can successfully connect to an encrypted Matrix room while refusing to deliver notifications because recipient devices have unverified fingerprints. A single unverified device blocks delivery to the entire room. Every new device or member can require another round of manual verification.

For routine notification rooms, provide an explicit alternative that avoids this recurring maintenance.

## Settings

Add a persistent checkbox in the Matrix destination editor, alongside the room settings. It is by default enabled.

**Trust all devices in this room**

Send encrypted notifications to all current and future room members and their devices without requiring manual fingerprint verification.

Explain that an unauthorized device added to a member’s account could also receive notifications. Recommend leaving the option disabled for sensitive alerts.

Follow the existing settings design and use the ui-design skill. Keep the checkbox separate from the permission for unencrypted delivery.

## Behaviour

- Default to disabled for new and existing destinations, including previously saved configurations without this setting.
- Store the choice on the individual destination. Other destinations sharing the same Matrix sender must retain their own policies.
- Allow the setting to be changed on a saved destination without reconnecting or re-entering credentials or room details.
- When enabled, automatically include valid devices belonging to current and future joined members, including newly registered devices.
- Preserve end-to-end encryption, device key validation, sender identity checks and existing protections against missing keys, invalid keys and changed previously verified fingerprints.
- Keep manual fingerprint verification available. Enabling the option must leave the sender’s saved fingerprint trust records unchanged. Disabling it restores strict verification immediately for subsequent sends.
- Apply the same policy to test messages, subscribed notifications and replies through both the JVM Matrix client and the legacy Node helper.

## Feedback

Update the connection guidance, destination editor and Review devices page to reflect the selected policy. Devices accepted through this option should remain distinguishable from manually verified devices. Unverified status alone must no longer produce a delivery blocker when the option is enabled.

Continue reporting genuine encryption and key failures. Keep Send test available when all applicable delivery requirements are satisfied.

Update the Matrix documentation to explain the option, its scope and its security implications.

## Exclusions

Do not introduce plaintext fallback, change the existing permission for unencrypted rooms, implement Matrix cross-signing or change the verification policy globally.