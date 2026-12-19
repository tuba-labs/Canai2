Preserve the specific cause of failures that send tickets to Needs input. Canai currently replaces several distinct failures with generic messages, losing information that both humans and AI advisers need.

Capture structured diagnostic information at the point where the failure is understood. Include a stable failure code, origin, workflow stage, failed operation, expected and observed results, relevant repository references, completed work, and any uncertainty about the resulting state. Cover checkout preparation, harness failures, agent-reported failures, invalid replies, build conflicts, Git verification and publication, and failed cancellation cleanup.

For example, distinguish a competing push that changed the testing branch before publication from a rejected merge result or an inability to confirm publication. Preserve enough evidence to explain exactly what happened.

Associate diagnostics with the originating exchange using the existing ticket persistence and locking conventions. Preserve existing failure classifications, recovery eligibility and workflow behaviour. Support existing tickets without structured diagnostics.

Use explicitly selected, sanitized evidence. Keep credentials, authentication information, raw execution logs, environment data and private filesystem paths out of persisted diagnostics.