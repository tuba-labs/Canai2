Make YouTube, Discord and Slack configurable entirely through Canai, following the existing Matrix connection experience. Manage connections independently per board under Board settings → Publishing & notifications.

### YouTube

Add an editor for the Google OAuth client ID and client secret. Display the exact callback URL that must be registered with Google. Remove the requirement to manually create a configuration file. Retain the existing channel authorization, upload preferences, privacy agreement, explicit upload consent and disconnect functionality.

### Discord and Slack

These providers already accept bot tokens and channel IDs in the destination editor. Introduce named, reusable bot connections similar to saved Matrix senders. Allow users to create a connection, select it for multiple destinations on the same board, update its token centrally and remove it when no destinations depend on it.

Keep channel IDs, subscriptions and delivery preferences specific to each destination. Provide setup guidance describing the external provider steps and required permissions. Retain the existing Send test functionality.

### Scope and compatibility

Keep all new connections private to their owning board. Preserve existing app notification defaults, board overrides and working configurations. Leave Matrix functionality unchanged.

Store credentials in private runtime storage outside Git. Never return saved secrets to the browser or expose them in logs, errors, prompts or ticket history. Preserve existing credentials when private fields are left blank during ordinary edits.

Follow the ui-design skill and existing settings conventions. Show connection status, actionable validation errors and clear instructions for external setup. Creating Google OAuth clients and installing Discord or Slack bots remain external provider responsibilities.