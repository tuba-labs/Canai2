Investigation chat repeatedly displays “Connection lost. Check the latest message before retrying.” This warning can appear even when Canai has never attempted to submit the message.

The current submission handler in investigation.js catches all exceptions from mutate() and displays the same warning. The shared restart.js logic performs a session check with a 4.5-second timeout before submitting changes. A failed check or restart restriction can therefore produce the same warning as a connection failure after submission. Live investigation updates have a separate reconnection mechanism.

Local investigation found repeated event-stream cancellations outside deployment windows and evidence of both legacy per-tab streams and the newer shared stream. Browser connection contention is a possible contributor, but the underlying cause remains unconfirmed. Stream cancellations alone do not establish a network failure.

Improve investigation reliability and error reporting so users can understand what happened and safely continue their conversation. Distinguish failed availability checks before submission, planned restart restrictions, interrupted live updates, explicit server rejections and submissions whose outcome is genuinely unknown. Preserve the existing shared event stream, polling fallback, session renewal and automatic read reconnection.

Investigate recurring failures with multiple open investigation tabs, including tabs opened before a deployment. Correct reproducible connection-management defects discovered within this scope. Provide sufficient credential-free diagnostic information to distinguish failure stages without recording conversation content, attachments or authentication data.

Keep unsent text and attachments available through transient failures. Automatically clear obsolete connection warnings when connectivity returns. Never automatically replay an uncertain submission. Preserve existing revision checks and server-side validation.

Keep the change focused on investigation connectivity and submission recovery. Avoid speculative timeout increases or deployment infrastructure changes without evidence that they address the underlying problem. Verify the affected browser interactions and add focused regression coverage for the failure and recovery paths.