Stopping a requirements interview currently leaves the investigation marked **Interview in progress** indefinitely. The user must separately cancel the request before returning to normal chat.

Pressing **Stop** during an interview must permanently end that interview, including when checking initial requirements or processing submitted answers. Restore normal chat immediately after stopping, preserve the conversation history and allow a fresh interview to be started. The stopped interview must no longer offer Retry or resume automatically.

Remove the ongoing interview highlight and label from both active and archived investigation cards, along with the additional interview deletion warning. Apply the same behaviour to existing investigations whose latest interview attempt is stopped, without requiring manual cleanup.

Keep the interview state consistent across the conversation, board listings and server-side actions. Preserve existing behaviour for genuine failures, active interviews and unrelated operations. Update the existing regression coverage that currently expects stopped interview replies to be retryable.

**Open questions**

- Should the historical “Stopped.” message also use neutral styling instead of the current red error styling?