## Purpose

Let users manage their backlog conversationally through Investigations. The AI should be able to inspect the board, recommend a course of action and carry out an explicitly approved plan without requiring the user to specify or approve every individual change.

## Initial scope

Extend the existing board MCP service to cover three areas.

- **Existing suggestions** — Support ticket drafting, breakdowns, registration and suggestions for Product knowledge and Lessons.
- **Board information** — Expose current board and ticket information, including priorities, readiness, dependencies, blockers, queues, worker activity and Problems. Reuse existing information sources and respect visibility restrictions.
- **Backlog management** — Support creating tickets and managing eligible To do tickets, including priorities, categories and dependencies. Apply the same workflow rules and validation as the corresponding board operations.

Keep broader board administration, application settings and unrelated operational capabilities outside this initial scope.

## Approval and execution

Investigations remain read-only until the user explicitly approves a bounded plan. Reading permitted information and preparing a plan require no additional approval.

Present the proposed objective, permitted operations, affected records or selection criteria, limits and expected consequences before approval. Allow the user to approve, reject or request changes.

Once approved, the AI determines the individual changes within those boundaries. For example, a user can authorize reprioritizing up to ten To do tickets to reduce dependency bottlenecks, leaving the AI to select the tickets and their new priorities.

Canai must enforce the approved boundaries on every operation, including cumulative limits across multiple tool calls. Bind authorization to the relevant board, investigation and approved plan. Require fresh approval for expanded scope. Preserve existing human-only decisions and independent approval requirements.

Show execution progress and a summary of successful, skipped and failed changes. Support stopping execution, retain the approval and outcome history, and prevent duplicate changes following interruptions or uncertain delivery.

## Replace hardcoded AI suggestions

Remove existing dedicated AI suggestion mechanisms wherever MCP provides equivalent functionality. This includes the investigation knowledge `saveRequest` mechanism and dedicated ticket suggestion handling once their replacements support the existing capabilities.

Keep user-initiated shortcuts such as **Create tickets** and route supported operations through the shared workflow. Preserve ticket interviews, draft review and editing, registration options, knowledge review decisions and previously saved investigation history.

Retain dedicated handling for actions MCP cannot perform, such as opening a browser window. Avoid presenting duplicate suggestions or maintaining parallel execution paths for supported actions.

## Engineering constraints

Extend the existing MCP tool registry, board authorization and scoped ticket creation mechanisms. Reuse domain services, transaction boundaries, conflict detection and validation. Keep ordinary investigation access and independent MCP clients from acquiring mutation privileges through this change. Preserve the read-only repository sandbox and existing restrictions on private conversations, knowledge access and YOLO investigations.