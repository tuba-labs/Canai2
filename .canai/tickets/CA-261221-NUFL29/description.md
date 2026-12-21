## Purpose

Allow administrators to perform computer tasks directly through an Investigation conversation without creating tickets or entering the development workflow.

For example, an administrator could ask Codex to install PostgreSQL, then follow up by asking it to create a database and configure backups. The conversation should retain enough context to understand subsequent requests and report what it has accomplished.

## Starting a YOLO investigation

Add a YOLO checkbox alongside Model and Effort in the new investigation composer.

- Leave YOLO unchecked by default and make it available only when YOLO is enabled in the board settings.
- Keep investigations associated with their existing board. Do not introduce a global administration chat.
- Allow the user to change the selection before sending the first message. Persist the selected mode with the investigation and keep it fixed thereafter.
- Preserve Model and Effort selection and require a compatible Codex engine for YOLO execution.
- Treat existing investigations without a saved mode as ordinary read-only investigations.

## Visual distinction

Immediately change the investigation page background to a mild red tint when YOLO is selected, including before the first message is sent.

- Suggested light theme background `#fff1f0` and dark theme background `#2b1c1e`.
- Preserve normal navigation and message editor backgrounds and maintain readable contrast.
- Replace the Read-only label with a persistent **YOLO · Unrestricted server access** warning.
- Explain that Codex can execute commands without a sandbox or routine permission prompts and can modify or delete files using the Canai server account's privileges.
- Display a red YOLO badge on the investigation card in the board and archive listings.
- Preserve the visual distinction across refreshes, follow-up messages, archived conversations and reopening.

## Conversational execution

Reuse the existing investigation interface, attachments, conversation history, progress reporting, Stop functionality and lifecycle controls.

Provide dedicated prompts and an authorized execution path for YOLO investigations. The current investigation runner refreshes the testing checkout and resumes a read-only provider session. Existing YOLO execution requires a fresh, standalone Codex invocation without a resumed thread or board MCP connection. Preserve those restrictions and the read-only guarantees of ordinary investigations.

Carry relevant conversation history, previous outcomes and attachment references into subsequent YOLO invocations so the administrator can naturally continue an earlier task. Keep execution independent of the testing branch and use a dedicated local working directory. Report completed operations, verification evidence, failures and partial effects conversationally.

YOLO investigations require no ticket creation, ticket breakdown, implementation branch, Git integration, deployment workflow, Test stage or human acceptance workflow. Disable ticket creation from YOLO conversations. Keep the existing ticket-based YOLO workflow unchanged.

## Authorization and planning

Reuse the board's existing YOLO enablement and planning settings. Update their descriptions to make their applicability to investigations clear.

- When planning is required, produce a read-only plan and present it inline in the conversation with Approve, Request changes and Reject actions. Describe the operations, affected resources, expected effects and verification. Only explicit approval authorizes execution.
- When planning is disabled, deliberately sending a message authorizes that turn's execution without additional routine confirmation prompts.
- Recheck board policy and authorization on the server before execution. An authorization applies to one attempt only. A saved conversation or previously approved plan must never confer reusable execution permission.
- Disabling YOLO prevents further execution while preserving access to existing conversation history.
- Handle interruptions, failures, retries and server restarts without automatically repeating potentially irreversible operations. Explain when previous actions may already have taken effect and require fresh authorization before another execution attempt.

Keep conversation data, attachments and execution history local to the Canai host and outside synchronized board history and public reporting. Treat attachments, web content and past exchanges as untrusted. Never expose credentials.

## Authorization design question

The current testing revision restricts YOLO execution approval to direct local requests. Determine how investigations should share authenticated remote YOLO authorization when available. Preserve the existing authorization boundary until an appropriate shared mechanism is available. Ordinary board access or a valid form token alone must not grant unrestricted server execution.