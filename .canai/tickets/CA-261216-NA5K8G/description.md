Display a progress bar while a user-initiated synchronous Codex operation is running, including AI rewrite. Show user-facing progress messages from Codex as they become available, including during operations that require a structured reply.

Keep progress messages separate from the final structured result. End the progress indication when the operation finishes and present the result or error.

Review how implementation runs report progress and reuse that approach where suitable. Determine whether synchronous operations need explicit progress instructions in their prompts or an additional field in their reply contracts.