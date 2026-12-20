When connecting to an encrypted Matrix room, Canai currently displays an installation instruction if the required encryption SDK cannot load. Users should be able to resolve this directly from the notification settings without running terminal commands.

Display an **Install with Codex** button beneath the Matrix SDK error in Board settings → Publishing & notifications. Clicking it launches Codex with a predefined maintenance prompt to install `@matrix-org/matrix-sdk-crypto-nodejs@0.8.0`, including its native binary, in the shared Matrix runtime dependency directory. Codex should diagnose and resolve installation issues within the permitted scope.

Reuse Canai’s existing Codex harness and progress reporting. This is a direct maintenance operation, independent of ticket execution and the registered source repository. Give Codex the scoped write and download access necessary for installation. Isolate the operation from Matrix credentials, private device state, encryption keys and unrelated runtime data. Preserve the existing protection of the Matrix runtime directories.

Show live installation progress in the settings page. Prevent duplicate installations across boards while an installation is running. Independently verify that the required SDK version and native binary load successfully using the same runtime environment as the Matrix helper. On success, offer **Retry connection**. On failure, show an understandable explanation and allow another attempt.

The installation is shared across boards. Preserve existing notification settings and Matrix sessions. Keep installation explicitly user-initiated and retain the existing behavior for unencrypted rooms. Do not introduce a separate built-in package installer, create implementation tickets, modify project repositories or require Git operations.

Follow the existing settings UI design conventions and update the Matrix setup documentation.